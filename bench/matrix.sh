#!/usr/bin/env bash
# Usage: bench/matrix.sh [--jvm | --device SERIAL --host ADDRESS [--port PORT]] [options]
#
# Plays every scenario of the test matrix against a receiver and prints one Markdown table:
# scenario, result, key figures. The scenarios are in bench/matrix/scenarios.sh, the
# thresholds in bench/matrix/thresholds.conf, the judge in bench/matrix/judge.py.
#
# The receiver is one of three:
#
#   (no option)       the application on the bench's emulator (adb device emulator-5700).
#                     The matrix builds the application and the test senders, starts the
#                     emulator if it is not running, installs and starts the application
#                     with the bench options, no code required of its senders (they do
#                     not pair, and no scenario is about the code), redirects the ports
#                     (see bench/emulator/), and at the end removes the redirections and
#                     stops the emulator if it started it (--keep leaves it running). An emulator that already
#                     runs is used as it is found and left as it was found: running, with
#                     the redirections it had. The application is installed and started
#                     again on it in either case.
#   --device SERIAL   the application already installed and running on the adb device
#                     SERIAL, a television for instance, reached at --host ADDRESS (the
#                     television's address on the network) and --port PORT (7000, where
#                     the application listens when no bench option moved it). ADDRESS
#                     must be one the device SERIAL says it has (an emulator is reached
#                     at 127.0.0.1, through its redirections): the senders never play
#                     against one device while the log is read from another. Same
#                     scenarios, same log, same thresholds. Nothing is installed, started
#                     or stopped there and nothing is written to it: adb is used to read
#                     the receiver's log from the instant each scenario starts, to read
#                     screenshots, the state of the mixer (the power of the sound it
#                     played) and the application's process number. The senders of the
#                     matrix do not pair by the code: an application that requires it
#                     (flags 0x204 in its GET /info, its rule) is refused before anything
#                     plays, with the command that starts a debug or trial build
#                     without it.
#   --jvm             the JVM receiver of the harness, started here on the loopback
#                     interface (--port PORT, 47720 by default) and stopped at the end:
#                     no emulator, no adb. It renders
#                     nothing, so the scenarios are judged on what it received, and those
#                     that only a player can answer (HLS, a sound, an odd width) are
#                     "non joué".
#
# Options:
#   --only A,B        play only these scenarios (--list prints their identifiers)
#   --out DIRECTORY   where the run leaves its files (default: a new directory under
#                     $BENCH_HOME/avd/run/matrix, outside the repository). A new or an
#                     empty directory, or that of an earlier run, whose scenarios played
#                     again are replaced; a directory that holds anything else is refused
#   --thresholds F    judge against the thresholds of file F instead of
#                     bench/matrix/thresholds.conf (a television may need its own)
#   --load-limit N    load of this Mac above which a failure is "non concluant (machine
#                     chargée)" (default: load_limit of the thresholds)
#   --media-host A    address the receiver fetches the media from: this Mac's address on
#                     the network (default: that of en0), port --media-port (8672)
#   --no-build        do not run Gradle: use the application and the senders already built
#   --keep            leave the emulator running at the end
#   --lock-held       the caller holds the bench's lock (see below): do not take it
#
# Exit status: 0 when every scenario played passed, 1 when one failed, 2 when none failed
# but one is "non concluant (machine chargée)", 3 when the matrix could not be set up.
#
# The bench's emulator is shared: whoever uses it holds its lock, the directory
# $BENCH_HOME/avd/run/bench.lock, made with mkdir and removed with rmdir. The matrix takes
# it before it touches the emulator (without an option, or with --device emulator-5700)
# and returns it at the end; when the lock is taken already it plays nothing and exits
# with status 3. A lock left by a run that was killed is removed by hand.
#
# The matrix reads the load of this Mac (sysctl -n vm.loadavg, 1 min average) before and
# after each scenario, and once more 20 s after one that failed with both readings under
# the limit, since the average lags. The table gives the highest reading. Gradle runs
# before the first scenario only.
set -uo pipefail
BENCH="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
MATRIX_DIR="$BENCH/matrix"
source "$BENCH/emulator/env.sh"
source "$MATRIX_DIR/lib.sh"
source "$MATRIX_DIR/scenarios.sh"

MODE=emulator
TARGET_HOST=""
TARGET_PORT=""
ONLY=""
OUT=""
LOAD_LIMIT=""
THRESHOLDS="$MATRIX_DIR/thresholds.conf"
MEDIA_HOST=""
MEDIA_PORT=8672
BUILD=1
KEEP=0
LIST=0
LOCK_HELD=0
while [ $# -gt 0 ]; do
    case "$1" in
        --jvm) MODE=jvm; shift ;;
        --device) MODE=device; SERIAL="${2:?--device needs a serial}"; shift 2 ;;
        --host) TARGET_HOST="${2:?--host needs an address}"; shift 2 ;;
        --port) TARGET_PORT="${2:?--port needs a number}"; shift 2 ;;
        --only) ONLY="${2:?--only needs identifiers}"; shift 2 ;;
        --out) OUT="${2:?--out needs a directory}"; shift 2 ;;
        --thresholds) THRESHOLDS="${2:?--thresholds needs a file}"; shift 2 ;;
        --load-limit) LOAD_LIMIT="${2:?--load-limit needs a number}"; shift 2 ;;
        --media-host) MEDIA_HOST="${2:?--media-host needs an address}"; shift 2 ;;
        --media-port) MEDIA_PORT="${2:?--media-port needs a number}"; shift 2 ;;
        --no-build) BUILD=0; shift ;;
        --keep) KEEP=1; shift ;;
        --lock-held) LOCK_HELD=1; shift ;;
        --list) LIST=1; shift ;;
        -h|--help) sed -n '2,/^set -uo/p' "$0" | sed '$d' | sed 's/^# \{0,1\}//'; exit 0 ;;
        *) echo "Unknown option $1 (see --help)" >&2; exit 3 ;;
    esac
done

if [ "$LIST" = 1 ]; then
    echo "$SCENARIOS" | awk -F'|' 'NF == 3 { printf "%-16s %s\n", $1, $3 }'
    exit 0
fi
for wanted in $(echo "$ONLY" | tr ',' ' '); do
    if ! echo "$SCENARIOS" | grep -q "^$wanted|"; then
        echo "No scenario named $wanted (see --list)" >&2
        exit 3
    fi
done
# Where the senders play is where the receiver is: the address is the matrix's to choose,
# except for a device, whose own addresses it is held to further down.
case "$MODE" in
    emulator)
        if [ -n "$TARGET_HOST$TARGET_PORT" ]; then
            echo "--host and --port go with --device (--port with --jvm too): the bench's" \
                "emulator is reached at 127.0.0.1:$CONTROL_PORT" >&2
            exit 3
        fi
        TARGET_HOST=127.0.0.1
        TARGET_PORT="$CONTROL_PORT" ;;
    device)
        : "${TARGET_PORT:=7000}"
        case "$SERIAL" in emulator-*) : "${TARGET_HOST:=127.0.0.1}" ;; esac
        if [ -z "$TARGET_HOST" ]; then
            echo "--device needs --host: the address the senders reach the device at" >&2
            exit 3
        fi ;;
    jvm)
        if [ -n "$TARGET_HOST" ]; then
            echo "--host goes with --device: the JVM receiver listens on 127.0.0.1" >&2
            exit 3
        fi
        TARGET_HOST=127.0.0.1
        : "${TARGET_PORT:=47720}" ;;
esac

: "${OUT:=$RUN_DIR/matrix/$(date +%Y%m%d-%H%M%S)-$MODE}"
# The run replaces what an earlier run left under the names of its scenarios. In a
# directory that is not a run's, those names are somebody else's files.
if [ -e "$OUT" ] && ! is_run_directory "$OUT"; then
    echo "--out $OUT holds files that are not a run of the matrix: give a new or an empty" \
        "directory, or that of an earlier run" >&2
    exit 3
fi
mkdir -p "$OUT" || exit 3
: > "$OUT/order.txt"
ASSETS="$RUN_DIR/matrix/assets"
CLIPS="$ASSETS/clips"
DIST="$REPO_DIR/harness/build/install/harness/lib"
"$PYTHON" -c 'import sys; sys.path.insert(0, sys.argv[1]); import judge
try:
    judge.read_thresholds(sys.argv[2])
except (judge.ThresholdError, OSError) as failure:
    sys.exit(str(failure))' "$MATRIX_DIR" "$THRESHOLDS" || exit 3
if [ -n "$LOAD_LIMIT" ]; then
    sed "s/^load_limit *=.*/load_limit = $LOAD_LIMIT/" "$THRESHOLDS" > "$OUT/thresholds.conf"
    THRESHOLDS="$OUT/thresholds.conf"
fi
LOAD_LIMIT="$(sed -n 's/^load_limit *= *\([0-9.]*\).*/\1/p' "$THRESHOLDS")"
LOAD_RECHECK="$(sed -n 's/^load_recheck_seconds *= *\([0-9.]*\).*/\1/p' "$THRESHOLDS")"

HARNESS_PID=""
HARNESS_LOG="$OUT/harness.log"
HARNESS_DIR=""
MEDIA_PID=""
STARTED_EMULATOR=0
REDIRECTED=0
LOG_PID=""
BENCH_LOCK="$RUN_DIR/bench.lock"
HOLDS_LOCK=0

say() { echo "[matrix $(date +%H:%M:%S)] $*" >&2; }

# Stops what this run started, and nothing else: each process by the PID recorded when it
# was started, after checking that the PID still runs it.
cleanup() {
    log_end
    [ -n "${SC:-}" ] && [ -d "${SC:-}" ] && stop_senders
    if [ -n "$MEDIA_PID" ] && runs "$MEDIA_PID" media_server.py; then kill "$MEDIA_PID"; fi
    if [ -n "$HARNESS_PID" ] && runs "$HARNESS_PID" HarnessMain; then kill "$HARNESS_PID"; fi
    # What the JVM receiver of this run recorded of the test clips is of no use once
    # judged. Nothing else under --out is removed.
    if [ -n "$HARNESS_DIR" ]; then rm -rf "$HARNESS_DIR"; fi
    if [ "$MODE" = emulator ]; then
        if [ "$REDIRECTED" = 1 ] && [ -n "$(bench_emulator_pid)" ]; then
            "$BENCH/emulator/forward.sh" --remove > /dev/null 2>&1
        fi
        if [ "$STARTED_EMULATOR" = 1 ] && [ "$KEEP" = 0 ]; then
            "$BENCH/emulator/stop.sh" >&2
        fi
    fi
    if [ "$HOLDS_LOCK" = 1 ]; then rmdir "$BENCH_LOCK"; fi
}
trap cleanup EXIT
trap 'exit 3' INT TERM

fail_setup() {
    say "$*"
    exit 3
}

# ---- The bench's lock ----------------------------------------------------------------------
if [ "$MODE" = emulator ] || [ "$SERIAL" = "emulator-$CONSOLE_PORT" -a "$MODE" = device ]; then
    if [ "$LOCK_HELD" = 0 ]; then
        mkdir -p "$RUN_DIR"
        mkdir "$BENCH_LOCK" 2>/dev/null || fail_setup \
            "The bench's emulator is in use: $BENCH_LOCK is there. Run again once it is" \
            "returned (or with --lock-held if it is yours)."
        HOLDS_LOCK=1
    fi
fi

# ---- The device, before anything slow ------------------------------------------------------
if [ "$MODE" = device ]; then
    [ "$(madb get-state 2>/dev/null)" = device ] || fail_setup "No adb device $SERIAL"
    addresses="$(device_addresses)"
    host_is_of_device "$SERIAL" "$TARGET_HOST" "$addresses" || fail_setup \
        "--host $TARGET_HOST is not an address of $SERIAL (it has: ${addresses:-none it tells})." \
        "The senders would play against another receiver than the one whose log is read."
    [ -n "$(madb shell pidof "$PACKAGE" | tr -d '\r')" ] \
        || fail_setup "The application does not run on $SERIAL: start it there first"
    flags="$(receiver_flags "$TARGET_HOST" "$TARGET_PORT")"
    [ -n "$flags" ] || fail_setup "The receiver at $TARGET_HOST:$TARGET_PORT does not answer GET /info"
    if flags_require_code "$flags"; then
        fail_setup "The application on $SERIAL requires the code of every device it does not" \
            "know (flags $flags), and the senders of the matrix do not pair. On a debug or trial" \
            "build, start it again with no code required: adb -s $SERIAL shell am start -n" \
            "$PACKAGE/.MainActivity --ez $PACKAGE.bench.REQUIRE_CODE false (or" \
            "bench/emulator/install.sh --launch-only --no-require-code on the bench's emulator)."
    fi
fi

# ---- What every mode needs ----------------------------------------------------------------
if [ "$BUILD" = 1 ]; then
    tasks=":harness:installDist"
    [ "$MODE" = emulator ] && tasks="$tasks :app:assembleDebug"
    say "Building ($tasks)"
    (cd "$REPO_DIR" && ./gradlew --no-daemon -q $tasks) >&2 || fail_setup "The build failed"
fi
[ -d "$DIST" ] || fail_setup "No test senders in $DIST: run without --no-build"
"$MATRIX_DIR/assets.sh" "$ASSETS" >&2 || fail_setup "The assets could not be made"

# ---- The receiver -------------------------------------------------------------------------
receiver_listens() { # device time the application was started at
    local deadline=$((SECONDS + 40))
    while [ $SECONDS -le $deadline ]; do
        if madb logcat -d -v time -T "$1" "$LOG_TAG:V" '*:S' 2>/dev/null \
                | grep -q "listening on port $CONTROL_PORT"; then
            return 0
        fi
        sleep 1
    done
    return 1
}

case "$MODE" in
    jvm)
        HARNESS_DIR="$(mktemp -d "$OUT/jvm-receiver.XXXXXX")" \
            || fail_setup "No directory for the JVM receiver under $OUT"
        nohup "$JAVA_HOME/bin/java" -cp "$DIST/*" tv.mooncast.receiver.harness.HarnessMain \
            --name "MoonCast Matrix" --bind 127.0.0.1 --port "$TARGET_PORT" --announce none \
            --playback --playback-duration 20 --state "$HARNESS_DIR/state" \
            --out "$HARNESS_DIR/out" > "$HARNESS_LOG" 2>&1 &
        HARNESS_PID=$!
        for _ in $(seq 1 50); do
            grep -q "listening on port $TARGET_PORT" "$HARNESS_LOG" 2>/dev/null && break
            sleep 0.2
        done
        grep -q "listening on port $TARGET_PORT" "$HARNESS_LOG" \
            || fail_setup "The JVM receiver did not start: $(tail -n 3 "$HARNESS_LOG")"
        TARGET_NAME="récepteur JVM du harnais (127.0.0.1:$TARGET_PORT)"
        # Never fetched: the JVM receiver has no player. An address of the documentation range.
        MEDIA_URL="http://192.0.2.10:$MEDIA_PORT"
        ;;
    emulator)
        if [ -z "$(bench_emulator_pid)" ]; then
            say "Starting the emulator"
            "$BENCH/emulator/start.sh" >&2 || fail_setup "The emulator did not start"
            STARTED_EMULATOR=1
        fi
        # A process started with other bench options keeps them: start a new one.
        madb shell am force-stop "$PACKAGE"
        since="$(madb shell "date '+%m-%d %H:%M:%S.000'" | tr -d '\r')"
        # The senders of the matrix never pair by the code, and no scenario is about it:
        # the application's rule, the code required, would turn every one of them away.
        "$BENCH/emulator/install.sh" --no-build --no-require-code >&2 \
            || fail_setup "The application was not installed"
        # Redirections that are there already are somebody's: they stay at the end.
        redirections_present || REDIRECTED=1
        "$BENCH/emulator/forward.sh" > /dev/null || fail_setup "The ports were not redirected"
        receiver_listens "$since" || fail_setup "The application does not listen on $CONTROL_PORT"
        ;;
    device) ;; # checked above
esac
if [ "$MODE" != jvm ]; then
    TARGET_NAME="appli sur $SERIAL ($(madb shell getprop ro.product.model | tr -d '\r'),"
    TARGET_NAME="$TARGET_NAME Android $(madb shell getprop ro.build.version.release | tr -d '\r'),"
    TARGET_NAME="$TARGET_NAME jointe à $TARGET_HOST:$TARGET_PORT)"
    : "${MEDIA_HOST:=$(ipconfig getifaddr en0 2>/dev/null)}"
    [ -n "$MEDIA_HOST" ] || fail_setup "No address on en0: give --media-host"
    "$PYTHON" "$BENCH/emulator/media_server.py" "$MEDIA_HOST" "$MEDIA_PORT" "$ASSETS/media" \
        > "$OUT/media-server.log" 2>&1 &
    MEDIA_PID=$!
    MEDIA_URL="http://$MEDIA_HOST:$MEDIA_PORT"
    served=""
    for _ in $(seq 1 25); do
        served="$(curl -s -o /dev/null -m 2 -w '%{http_code}' -I "$MEDIA_URL/clip.mp4")"
        [ "$served" = 200 ] && break
        sleep 0.2
    done
    { [ "$served" = 200 ] && runs "$MEDIA_PID" media_server.py; } \
        || fail_setup "The media server did not start on $MEDIA_HOST:$MEDIA_PORT: $(tail -n 2 "$OUT/media-server.log")"
fi

# ---- The scenarios ------------------------------------------------------------------------
say "Playing against: $TARGET_NAME; files in $OUT"
started_load="$(mac_load)"
while IFS='|' read -r id function title; do
    [ -n "$id" ] || continue
    if [ -n "$ONLY" ] && ! echo ",$ONLY," | grep -q ",$id,"; then continue; fi
    # The scenarios read nothing from the terminal; the list must not be eaten either.
    run_scenario "$id" "$title" "$function" < /dev/null >&2
done <<EOF
$SCENARIOS
EOF

{
    echo "# Matrice d'essais du récepteur — $(date '+%d.%m.%Y %H:%M')"
    echo
    echo "- cible : $TARGET_NAME"
    echo "- dépôt : $(git -C "$REPO_DIR" rev-parse --short HEAD) ($(git -C "$REPO_DIR" rev-parse --abbrev-ref HEAD))"
    echo "- seuils : ${THRESHOLDS#$REPO_DIR/} ; charge limite du Mac : $LOAD_LIMIT" \
        "(charge au départ $started_load, à la fin $(mac_load), $(sysctl -n hw.ncpu) coeurs)"
    echo "- fichiers de l'essai : $OUT"
    echo
    "$PYTHON" "$MATRIX_DIR/judge.py" table "$OUT"
    echo $? > "$OUT/status"
} > "$OUT/matrix.md"
cat "$OUT/matrix.md"
exit "$(cat "$OUT/status")"
