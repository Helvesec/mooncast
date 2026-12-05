#!/usr/bin/env bash
# Usage: bench/matrix/test_matrix.sh
#
# Tests of bench/matrix.sh and of its helpers (lib.sh) that need no emulator, no device
# and no build: what the matrix does around the scenarios. Everything is written under a
# temporary directory, removed at the end. The matrix is run with a bench home of its own
# there and with stand-ins for adb and the emulator that write down how they were called:
# no real device, emulator or adb server is ever addressed. Exit status: 0 when every
# test passed.
set -uo pipefail
# The values of a bench given in the environment (eval "$(banc.sh env X)") would send the
# matrix under test to that bench's directory and ports: the tests suppose the defaults
# of env.sh, and give their own home where they need one.
for name in $(compgen -e); do
    case "$name" in BENCH_*) unset "$name" ;; esac
done
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
MATRIX="$HERE/../matrix.sh"
WORK="$(mktemp -d "${TMPDIR:-/tmp}/matrix-test.XXXXXX")"
trap 'rm -rf "$WORK"' EXIT
FAILED=0

check() { # what, expected, found
    if [ "$2" = "$3" ]; then
        echo "ok    $1"
    else
        echo "FAIL  $1: expected \"$2\", found \"$3\""
        FAILED=$((FAILED + 1))
    fi
}

# ---- The load of a scenario that failed is read once more --------------------------------

# Plays one scenario with the helpers as the matrix does, against no receiver at all: the
# "receiver's log" is a file the scenario writes to, and the load of this Mac is read
# from a list, one reading a line.
play() { # directory, readings, scenario function
    (
        source "$HERE/../emulator/env.sh"
        source "$HERE/lib.sh"
        MODE=jvm
        MATRIX_DIR="$HERE"
        OUT="$1"
        mkdir -p "$OUT"
        : > "$OUT/order.txt"
        HARNESS_LOG="$OUT/harness.log"
        : > "$HARNESS_LOG"
        THRESHOLDS="$HERE/thresholds.conf"
        LOAD_RECHECK=0
        printf '%s\n' $2 > "$OUT/loads"
        mac_load() {
            head -n 1 "$OUT/loads"
            sed -i '' 1d "$OUT/loads"
        }
        leaves_nothing() { :; }
        photo_received() {
            meta kind photo
            echo "Photo sent: 349295 bytes" > "$SC/sender-main.log"
            echo 0 > "$SC/sender-main.exit"
            echo "12:00:00.000 Playback sink: photo 1 written to photo.jpg" >> "$HARNESS_LOG"
            echo "12:00:06.000 Playback sink: photo cleared" >> "$HARNESS_LOG"
        }
        run_scenario one "a scenario" "$3" > /dev/null
    )
}
verdict() { cut -f3 "$1/one/row.tsv"; }
later() { sed -n 's/^load_later=//p' "$1/one/meta.txt"; }

play "$WORK/busy" "10.0 11.0 31.5" leaves_nothing
check "a failure on a machine that reads busy a while later is inconclusive" \
    "inconclusive 31.5" "$(verdict "$WORK/busy") $(later "$WORK/busy")"
play "$WORK/calm" "10.0 11.0 12.5" leaves_nothing
check "a failure on a machine that stays calm is a failure" \
    "fail 12.5" "$(verdict "$WORK/calm") $(later "$WORK/calm")"
play "$WORK/passed" "10.0 11.0 99.0" photo_received
check "a scenario that passes is not kept waiting for another reading" \
    "pass " "$(verdict "$WORK/passed") $(later "$WORK/passed")"

# ---- The matrix itself, against stand-ins --------------------------------------------------

# adb with one device, $STUB_SERIAL, which has the addresses $STUB_ADDRESSES and does not
# run the application unless $STUB_RUNS is given: a matrix that gets as far as asking for
# it stops there.
SDK="$WORK/sdk"
mkdir -p "$SDK/platform-tools" "$SDK/emulator"
cat > "$SDK/platform-tools/adb" <<'STUB'
#!/usr/bin/env bash
echo "adb $*" >> "$STUB_LOG"
[ "$1" = -s ] || exit 1
serial="$2"
shift 2
if [ "$serial" != "$STUB_SERIAL" ]; then
    echo "error: device '$serial' not found" >&2
    exit 1
fi
case "$*" in
    get-state) echo device ;;
    "shell getprop ro.build.version.sdk") echo 30 ;;
    "shell pidof tv.mooncast.receiver") [ -n "${STUB_RUNS:-}" ] && echo 4242 ;;
    "shell ip -o -4 addr show")
        echo "1: lo    inet 127.0.0.1/8 scope host lo\       valid_lft forever"
        for address in $STUB_ADDRESSES; do
            echo "3: wlan0    inet $address/24 brd 192.168.7.255 scope global wlan0"
        done ;;
esac
STUB
cat > "$SDK/emulator/emulator" <<'STUB'
#!/usr/bin/env bash
echo "emulator $*" >> "$STUB_LOG"
exit 1
STUB
chmod +x "$SDK/platform-tools/adb" "$SDK/emulator/emulator"

# Runs the matrix with ARGUMENTS; leaves its status in STATUS, what it printed in SAID
# and how adb and the emulator were called in CALLS.
matrix() {
    rm -f "$WORK/calls.log"
    SAID="$(BENCH_HOME="$WORK/home" ANDROID_SDK_ROOT="$SDK" STUB_LOG="$WORK/calls.log" \
        STUB_SERIAL="${STUB_SERIAL:-TV1}" STUB_ADDRESSES="${STUB_ADDRESSES:-192.168.7.237}" \
        STUB_RUNS="${STUB_RUNS:-}" STUB_FLAGS="${STUB_FLAGS:-}" \
        "${MATRIX_COPY:-$MATRIX}" --no-build "$@" 2>&1)"
    STATUS=$?
    CALLS="$(cat "$WORK/calls.log" 2>/dev/null)"
}
said() { case "$SAID" in *"$1"*) echo yes ;; *) echo "no: $SAID" ;; esac; }

# ---- The senders play against the receiver whose log is read -----------------------------

matrix --host 192.168.7.237 --port 7000
check "--host without --device is refused before anything is called" \
    "3 yes " "$STATUS $(said "--host and --port go with --device") $CALLS"
matrix --jvm --port 47731 --host 127.0.0.9
check "--host with --jvm is refused" "3 yes " "$STATUS $(said "--host goes with --device") $CALLS"
matrix --device TV1
check "a device needs the address it is reached at" "3 yes" "$STATUS $(said "--device needs --host")"
matrix --device TV1 --host 192.168.7.99
check "an address the device does not have is refused" "3 yes" \
    "$STATUS $(said "--host 192.168.7.99 is not an address of TV1 (it has: 192.168.7.237)")"
matrix --device TV1 --host 192.168.7.237
check "the device's own address is accepted" "3 yes" \
    "$STATUS $(said "The application does not run on TV1")"
STUB_SERIAL=emulator-5700 matrix --device emulator-5700 --host 192.168.7.237
check "an emulator is not reached at an address of the network" "3 yes" \
    "$STATUS $(said "--host 192.168.7.237 is not an address of emulator-5700")"
STUB_SERIAL=emulator-5700 matrix --device emulator-5700
check "an emulator is reached at 127.0.0.1" "3 yes" \
    "$STATUS $(said "The application does not run on emulator-5700")"
matrix --device no-such-serial --host 192.168.7.237
check "a serial adb does not know is refused" "3 yes" "$STATUS $(said "No adb device no-such-serial")"

# ---- Nothing under --out is removed but what a run of the matrix left there ---------------

mkdir -p "$WORK/mine/harness/src"
echo precious > "$WORK/mine/harness/src/precious.txt"
matrix --device TV1 --host 192.168.7.237 --out "$WORK/mine"
check "a directory that is not a run's is refused and left as it was" \
    "3 yes harness " "$STATUS $(said "holds files that are not a run of the matrix") $(ls "$WORK/mine") $CALLS"
echo "not a scenario" > "$WORK/mine/order.txt"
matrix --device TV1 --host 192.168.7.237 --out "$WORK/mine"
check "a file named order.txt does not make a directory a run's" \
    "3 yes precious" "$STATUS $(said "holds files that are not a run of the matrix") $(cat "$WORK/mine/harness/src/precious.txt")"
# The directory of an earlier run that somebody put a file of theirs into: the matrix
# gets as far as its clean-up, which removes what this run made and nothing else.
printf 'photo\n' > "$WORK/mine/order.txt"
matrix --device TV1 --host 192.168.7.237 --out "$WORK/mine"
check "the clean-up leaves a harness directory it did not make" \
    "3 yes precious" "$STATUS $(said "The application does not run on TV1") $(cat "$WORK/mine/harness/src/precious.txt" 2>&1)"
matrix --device TV1 --host 192.168.7.237 --out "$WORK/new/run"
check "a directory that does not exist yet is made" "3 yes order.txt" \
    "$STATUS $(said "The application does not run on TV1") $(ls "$WORK/new/run")"

# ---- The bench's emulator is shared: its lock, and what was there before -----------------

# A copy of the bench with no senders built beside it: a matrix that gets past the lock
# stops at once, on the senders it does not find, whatever is built in this repository.
mkdir -p "$WORK/repo"
cp -R "$HERE/.." "$WORK/repo/bench"
LOCK="$WORK/home/avd/run/bench.lock"
mkdir -p "$LOCK"
MATRIX_COPY="$WORK/repo/bench/matrix.sh" matrix
check "a bench that is in use is left alone" "3 yes yes " \
    "$STATUS $(said "The bench's emulator is in use") $([ -d "$LOCK" ] && echo yes) $CALLS"
STUB_SERIAL=emulator-5700 MATRIX_COPY="$WORK/repo/bench/matrix.sh" matrix --device emulator-5700
check "the bench's emulator named as a device is the bench too" "3 yes yes " \
    "$STATUS $(said "The bench's emulator is in use") $([ -d "$LOCK" ] && echo yes) $CALLS"
MATRIX_COPY="$WORK/repo/bench/matrix.sh" matrix --lock-held
check "a caller that holds the lock keeps it" "3 yes yes" \
    "$STATUS $(said "No test senders") $([ -d "$LOCK" ] && echo yes)"
rmdir "$LOCK"
MATRIX_COPY="$WORK/repo/bench/matrix.sh" matrix
check "a lock the matrix took is returned when it stops" "3 yes no" \
    "$STATUS $(said "No test senders") $([ -d "$LOCK" ] && echo yes || echo no)"
matrix --device TV1 --host 192.168.7.237
check "a television is not the bench: no lock is taken" "3 yes no" \
    "$STATUS $(said "The application does not run on TV1") $([ -d "$LOCK" ] && echo yes || echo no)"

# What the emulator's console answers to "redir list", with and without redirections.
present() { # the console's answer
    (
        source "$HERE/../emulator/env.sh"
        source "$HERE/lib.sh"
        madb() { printf '%s\r\n' "$ANSWER"; }
        ANSWER="$1"
        redirections_present && echo yes || echo no
    )
}
check "redirections that are there are seen" yes \
    "$(present "ipv4 tcp:7100  => 7100 "$'\n'"ipv4 udp:7103  => 7103 "$'\n'"OK")"
check "an emulator without redirections has none" no "$(present "no active redirections"$'\n'"OK")"
check "a redirection of another port is not the receiver's" no \
    "$(present "ipv4 tcp:17100  => 7100 "$'\n'"OK")"

# ---- A device that requires the code is not played against -------------------------------

requires() { # flags
    (
        source "$HERE/../emulator/env.sh"
        flags_require_code "$1" && echo yes || echo no
    )
}
check "flags 0x204 require the code" yes "$(requires 0x204)"
check "flags 0x4 do not" no "$(requires 0x4)"
check "no flags do not" no "$(requires "")"
check "flags 0x20C require the code" yes "$(requires 0x20C)"

# A copy of the bench, with no senders built, whose reading of GET /info gives the flags
# $STUB_FLAGS: a matrix that gets past them stops on the senders it does not find.
mkdir -p "$WORK/repo3"
cp -R "$HERE/.." "$WORK/repo3/bench"
cat > "$WORK/repo3/bench/emulator/announce-lines.py" <<'STUB'
import os
print("\t".join(["ANNOUNCE", "_airplay._tcp", "TV", "7000", "flags=" + os.environ["STUB_FLAGS"]]))
STUB
STUB_RUNS=1 STUB_FLAGS=0x204 MATRIX_COPY="$WORK/repo3/bench/matrix.sh" \
    matrix --device TV1 --host 192.168.7.237
check "a device whose application requires the code is not played against" "3 yes yes" \
    "$STATUS $(said "requires the code of every device it does not know (flags 0x204)") \
$(said "--ez tv.mooncast.receiver.bench.REQUIRE_CODE false")"
STUB_RUNS=1 STUB_FLAGS=0x4 MATRIX_COPY="$WORK/repo3/bench/matrix.sh" \
    matrix --device TV1 --host 192.168.7.237
check "a device whose application requires no code is played against" "3 yes" \
    "$STATUS $(said "No test senders")"

# ---- The application the matrix starts requires no code of its senders --------------------

# A copy of the bench whose senders are "built", with stand-ins for what would make the
# assets and redirect the ports: the matrix gets as far as installing and starting the
# application (with the real install.sh, whose "am start" the stand-in of adb writes
# down) and stops at the redirections. The emulator is a process that bench_emulator_pid
# takes for it, killed at the end by its PID once it is seen to run that still.
mkdir -p "$WORK/repo2" "$WORK/repo2/harness/build/install/harness/lib" "$WORK/home/avd/run"
cp -R "$HERE/.." "$WORK/repo2/bench"
printf '#!/usr/bin/env bash\nexit 0\n' > "$WORK/repo2/bench/matrix/assets.sh"
printf '#!/usr/bin/env bash\nexit 1\n' > "$WORK/repo2/bench/emulator/forward.sh"
chmod +x "$WORK/repo2/bench/matrix/assets.sh" "$WORK/repo2/bench/emulator/forward.sh"
(exec -a "stand-in -avd mooncast-airplay" sleep 60) &
fake=$!
echo "$fake" > "$WORK/home/avd/run/emulator.pid"
STUB_SERIAL=emulator-5700 MATRIX_COPY="$WORK/repo2/bench/matrix.sh" matrix
case "$CALLS" in
    *"am start"*"bench.REQUIRE_CODE false"*) started="without the code" ;;
    *"am start"*) started="under the rule of the application" ;;
    *) started="not at all" ;;
esac
check "the matrix starts the application with no code required of its senders" \
    "3 yes without the code no" "$STATUS $(said "The ports were not redirected") $started \
$([ -d "$LOCK" ] && echo yes || echo no)"
if ps -p "$fake" -o command= 2>/dev/null | grep -q -- "-avd mooncast-airplay"; then
    kill "$fake"
    wait "$fake" 2>/dev/null
fi
rm -f "$WORK/home/avd/run/emulator.pid"

# ---- The trial of the player refuses an application that requires the code ---------------

# A copy of the bench whose GET /info gives the flags $STUB_FLAGS, whose play.sh writes
# down how it was called, and whose media server listens nowhere: the trial gets as far as
# handing a video over, or stops before. Its media are there, and so is an emulator.
mkdir -p "$WORK/repo4" "$WORK/home/avd/run/player-media/ladder" "$WORK/home/avd/run/player-media/upright" \
    "$WORK/home/avd/run/player-media/locked"
cp -R "$HERE/.." "$WORK/repo4/bench"
cp "$WORK/repo3/bench/emulator/announce-lines.py" "$WORK/repo4/bench/emulator/announce-lines.py"
printf '#!/usr/bin/env bash\necho "play.sh $*" >> "%s"\n' "$WORK/trial-calls.log" \
    > "$WORK/repo4/bench/emulator/play.sh"
printf 'import time\ntime.sleep(30)\n' > "$WORK/repo4/bench/emulator/media_server.py"
echo media > "$WORK/home/avd/run/player-media/ladder/master.m3u8"
echo media > "$WORK/home/avd/run/player-media/upright/master.m3u8"
echo media > "$WORK/home/avd/run/player-media/locked/enc.mp4"
(exec -a "stand-in -avd mooncast-airplay" sleep 60) &
fake=$!
echo "$fake" > "$WORK/home/avd/run/emulator.pid"
trial() { # flags; none when GET /info gets no answer (the stand-in fails without them)
    rm -f "$WORK/trial-calls.log"
    SAID="$(if [ -n "$1" ]; then export STUB_FLAGS="$1"; else unset STUB_FLAGS; fi
        BENCH_HOME="$WORK/home" ANDROID_SDK_ROOT="$SDK" STUB_LOG="$WORK/calls.log" \
        STUB_SERIAL=emulator-5700 "$WORK/repo4/bench/emulator/player-trial.sh" \
        --media-host 127.0.0.1 --only tail --seconds 1 --out "$WORK/trial" 2>&1)"
    STATUS=$?
    PLAYED="$(cat "$WORK/trial-calls.log" 2>/dev/null)"
}
trial 0x204
check "the trial of the player stops before a video when the code is required" \
    "1 yes yes " "$STATUS $(said "requires the code of every device it does not know (flags 0x204)") \
$(said "install.sh --launch-only --no-require-code") $PLAYED"
trial 0x4
check "the trial of the player hands its videos over when no code is required" \
    "played yes" "$([ "$(said "requires the code")" = yes ] && echo refused || echo played) \
$([ -n "$PLAYED" ] && echo yes)"
trial ""
check "the trial of the player says so when the receiver does not answer GET /info" \
    "1 yes " "$STATUS $(said "does not answer GET /info") $PLAYED"
if ps -p "$fake" -o command= 2>/dev/null | grep -q -- "-avd mooncast-airplay"; then
    kill "$fake"
    wait "$fake" 2>/dev/null
fi
rm -f "$WORK/home/avd/run/emulator.pid"

if [ "$FAILED" != 0 ]; then
    echo "$FAILED failed"
    exit 1
fi
echo "All passed"
