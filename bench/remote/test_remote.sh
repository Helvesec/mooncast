#!/usr/bin/env bash
# Usage: bench/remote/test_remote.sh
#
# Tests of the remote bench that need no other machine, no emulator, no device and no
# build. The scripts of bench/remote are run as they are, against a "machine" that is a
# directory under a temporary one, removed at the end: ssh and scp are stand-ins that run
# the command, or copy the files, on this machine; adb, the emulator and the test sender
# are stand-ins too (the sender writes the receiver's measurement lines as it "plays"),
# and the load of the machine is read from a file the tests write. No real ssh route,
# device, emulator or adb server is ever addressed.
#
# The scripts of bench/emulator that listen on the local network or drive the Safari of
# this Mac are stand-ins in that directory as well, and so is osascript: the tests ask
# for them to see them refused, and scripts that did not refuse them would otherwise run
# them here, on this Mac (it happened once, with the scripts as they were before the
# refusal: a Safari window was opened).
#
# Exit status: 0 when every test passed.
set -uo pipefail
# The values of a bench given in the environment (eval "$(banc.sh env X)") would send the
# scripts under test to that bench's directory and ports: the machine of these tests has
# its own, in test.env, and the defaults of env.sh for the rest.
for name in $(compgen -e); do
    case "$name" in BENCH_*) unset "$name" ;; esac
done
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
WORK="$(cd "$(mktemp -d "${TMPDIR:-/tmp}/remote-test.XXXXXX")" && pwd -P)"
FAILED=0

check() { # what, expected, found
    if [ "$2" = "$3" ]; then
        echo "ok    $1"
    else
        echo "FAIL  $1: expected \"$2\", found \"$3\""
        FAILED=$((FAILED + 1))
    fi
}
holds() { # what, text, words expected in it
    case "$2" in
        *"$3"*) echo "ok    $1" ;;
        *) echo "FAIL  $1: \"$3\" is not in \"$2\""; FAILED=$((FAILED + 1)) ;;
    esac
}

# ---- The machine ---------------------------------------------------------------------------

THERE="$WORK/there"
HOME_THERE="$THERE/home"
TREE="$THERE/worktree"
RUN="$HOME_THERE/avd/run"
mkdir -p "$TREE" "$RUN/clips" "$RUN/media/hls" "$WORK/bin" "$WORK/jdk/bin" \
    "$WORK/sdk/platform-tools" "$WORK/sdk/emulator" "$WORK/sdk/system-images/android-30/default/x86_64" \
    "$TREE/harness/build/install/harness/lib" "$WORK/here"
cp -R "$HERE/../../bench" "$TREE/bench"
for script in relay safari-trial safari-handoff; do
    printf '#!/usr/bin/env bash\necho "%s $*" >> "%s"\n' "$script" "$WORK/reached.log" \
        > "$TREE/bench/emulator/$script.sh"
done
rm -f "$TREE/bench/emulator/safari.applescript" "$TREE/bench/emulator/lan_relay.py"
# GET /info of the app: the flags written in "$WORK/flags", or no answer without that file.
cat > "$TREE/bench/emulator/announce-lines.py" <<STUB
import os
path = "$WORK/flags"
if os.path.exists(path):
    flags = open(path).read().strip()
    print("\\t".join(["ANNOUNCE", "_airplay._tcp", "TV", "7000", "flags=" + flags]))
STUB
printf '#!/usr/bin/env bash\necho "osascript $*" >> "%s"\n' "$WORK/reached.log" > "$WORK/bin/osascript"
chmod +x "$WORK/bin/osascript"
for clip in wide-1920x1080-60 ultra-1920x540-60 hd-1280x720-60; do : > "$RUN/clips/$clip.h264"; done
for media in clip.mp4 hls/clip.m3u8 photo.jpg turned.jpg; do echo media > "$RUN/media/$media"; done
PYTHON3="$(command -v python3)"
cat > "$TREE/bench/remote/test.env" <<ENV
BENCH_HOME=$HOME_THERE
ANDROID_SDK_ROOT=$WORK/sdk
JAVA_HOME=$WORK/jdk
BENCH_SYSTEM_IMAGE=system-images/android-30/default/x86_64
BENCH_CONSOLE_PORT=57430
BENCH_CONTROL_PORT=57440
BENCH_MEDIA_PORT=57450
BENCH_PYTHON=$PYTHON3
BENCH_LOAD_LIMIT=10
BENCH_LOAD_RECHECK_SECONDS=0
BENCH_LOADAVG_FILE=$WORK/loadavg
BENCH_GRADLE_OPTIONS=--offline
ENV
# Gradle: notes how it was asked, and leaves what the build script reads of a build.
cat > "$TREE/gradlew" <<GRADLE
#!/usr/bin/env bash
echo "\$*" >> "$WORK/gradle.log"
mkdir -p app/build/reports/api-level app/build/outputs/apk/debug
echo "nothing Android 11 lacks" > app/build/reports/api-level/debug.txt
echo apk > app/build/outputs/apk/debug/app-debug.apk
GRADLE
chmod +x "$TREE/gradlew"
git -C "$TREE" init -q 2>/dev/null
git -C "$TREE" -c user.name=tester -c user.email=tester@example.invalid \
    commit -q --allow-empty -m "the commit of the bench" 2>/dev/null
echo "3.00 3.00 3.00 1/100 1" > "$WORK/loadavg"
echo 2 > "$WORK/sender-seconds"

# ssh: the command, on this machine. A file "$WORK/drop" makes the next wait for a scenario
# end as a connection that dropped does; from the instant "$WORK/down" is there, every
# connection fails, those that are open as well.
cat > "$WORK/bin/ssh" <<SSH
#!/usr/bin/env bash
while [ "\$1" = "-o" ]; do shift 2; done
shift
echo "\$1" >> "$WORK/ssh.log"
[ -f "$WORK/down" ] && exit 255
if [ -f "$WORK/drop" ]; then
    case "\$1" in *--follow*) rm -f "$WORK/drop"; sleep 1; exit 255 ;; esac
fi
# In a process group of its own, so that the whole command goes with the connection.
set -m
bash -c "\$1" <&0 &
command=\$!
while kill -0 "\$command" 2>/dev/null; do
    if [ -f "$WORK/down" ]; then
        kill -- "-\$command" 2>/dev/null
        exit 255
    fi
    sleep 0.1
done
wait "\$command"
SSH
# scp: the copy, on this machine. From the instant "$WORK/no-copy" is there, a copy starts
# and is cut short, as by a connection that closes: part of the files arrived, status 1.
cat > "$WORK/bin/scp" <<SCP
#!/usr/bin/env bash
echo "\$*" >> "$WORK/scp.log"
while [ \$# -gt 2 ]; do shift; done
[ -f "$WORK/down" ] && exit 255
if [ -f "$WORK/no-copy" ]; then
    mkdir -p "\${2#*:}/\$(basename "\${1#*:}")"
    cp "\${1#*:}/summary.txt" "\${2#*:}/\$(basename "\${1#*:}")/"
    echo "scp: Connection closed" >&2
    exit 1
fi
cp -R "\${1#*:}" "\${2#*:}"
SCP
# adb: what the scripts ask of the emulator and of the app in it.
cat > "$WORK/sdk/platform-tools/adb" <<ADB
#!/usr/bin/env bash
[ "\$1" = "-s" ] && shift 2
case "\$*" in
    "shell pidof "*) echo 4242 ;;
    "shell getprop sys.boot_completed") echo 1 ;;
    "shell getprop ro.build.version.release") echo 11 ;;
    "shell getprop ro.build.version.sdk") echo 30 ;;
    "shell cat /proc/loadavg") echo "0.50 0.50 0.50 1/100 1" ;;
    "shell date "*) date '+%m-%d %H:%M:%S' ;;
    "logcat -c") : > "$WORK/logcat" ;;
    "logcat -d "*) cat "$WORK/logcat" 2>/dev/null ;;
    "emu kill") kill "\$(cat "$RUN/emulator.pid")" ;;
esac
exit 0
ADB
cat > "$WORK/sdk/emulator/emulator" <<'EMULATOR'
#!/usr/bin/env bash
trap 'exit 0' TERM
while true; do sleep 0.2; done
EMULATOR
# The test sender: "plays" for the seconds written in sender-seconds, and the receiver
# logs a measurement line twice a second meanwhile.
cat > "$WORK/jdk/bin/java" <<JAVA
#!/usr/bin/env bash
trap 'exit 143' TERM
echo "sender: \$*"
end=\$((SECONDS + \$(cat "$WORK/sender-seconds")))
count=0
while [ \$SECONDS -lt \$end ]; do
    count=\$((count + 30))
    echo "\$(date '+%m-%d %H:%M:%S').000 I/MoonCast( 4242): video received=\$count decoded=\$count shown=\$count skipped=0 overdue=0 queue=0 | audio played=\$count lost=0 underruns=0 error_ms=0.1 | delay_ms=0" >> "$WORK/logcat"
    sleep 0.5
done
echo "sent \$count pictures"
[ -f "$WORK/sender-failure" ] && cat "$WORK/sender-failure"
exit "\$(cat "$WORK/sender-exit" 2>/dev/null || echo 0)"
JAVA
chmod +x "$WORK/bin/ssh" "$WORK/bin/scp" "$WORK/sdk/platform-tools/adb" "$WORK/sdk/emulator/emulator" \
    "$WORK/jdk/bin/java"

export PATH="$WORK/bin:$PATH"
export BENCH_REMOTE_ROUTE=there
export BENCH_REMOTE_HOME="$HOME_THERE"
export BENCH_REMOTE_WORKTREE="$TREE"
export BENCH_REMOTE_ENV=bench/remote/test.env
export BENCH_REMOTE_RUN="$RUN"
export BENCH_REMOTE_RESULTS="$WORK/here/results"
export BENCH_REMOTE_RETRY_SECONDS=1
export BENCH_REMOTE_WHO=tester

# Whatever a test leaves: the stand-in emulator and scenario are stopped by their PID.
cleanup() {
    local pid
    for file in "$RUN/scenario.pid" "$RUN/emulator.pid"; do
        pid="$(cat "$file" 2>/dev/null)"
        if [ -n "$pid" ] && ps -p "$pid" -o command= 2>/dev/null | grep -q -- "$WORK"; then
            kill "$pid" 2>/dev/null
        fi
    done
    sleep 1
    rm -rf "$WORK"
}
trap cleanup EXIT

run() { "$HERE/$1.sh" "${@:2}" 2>&1; }
last_results() { ls -d "$BENCH_REMOTE_RESULTS"/"$1"-* 2>/dev/null | tail -n 1; }
# Waits until the sender of the scenario NAME has started on the machine, 30 s at most.
playing() { # name
    local there
    for _ in $(seq 1 150); do
        there="$(cat "$RUN/scenario.last" 2>/dev/null)"
        case "$there" in
            */"$1"-*) grep -q "^sender_started" "$there/meta.txt" 2>/dev/null && return 0 ;;
        esac
        sleep 0.2
    done
    return 1
}

# ---- The settings --------------------------------------------------------------------------

# The machine and the project's directory there are named by whoever runs the bench, and
# nothing goes out without them.
: > "$WORK/ssh.log"
out="$(BENCH_REMOTE_ROUTE= run status)"
check "without the machine's alias, a script stops" "yes" "$([ $? -ne 0 ] && echo yes)"
holds "and says what to set" "$out" "Set BENCH_REMOTE_ROUTE to the ssh alias"
out="$(BENCH_REMOTE_HOME= run status)"
check "without the project's directory there, a script stops" "yes" "$([ $? -ne 0 ] && echo yes)"
holds "and says what to set" "$out" "Set BENCH_REMOTE_HOME to the directory of the project"
check "and no command went to any machine" "" "$(cat "$WORK/ssh.log")"
settings() { # the shell code to run once the settings of the copy are read
    (source "$TREE/bench/remote/env.sh" && eval "$1")
}
holds "a relative file of values is one of the worktree" "$(settings remote_script)" \
    "BENCH_ENV_FILE=$TREE/bench/remote/test.env "
holds "a file of values named whole is the machine's own" \
    "$(BENCH_REMOTE_ENV="$THERE/values.env" settings remote_script)" \
    "BENCH_ENV_FILE=$THERE/values.env "
check "by default the values are a file of the machine, in the project's directory" \
    "$HOME_THERE/bench.env" "$(unset BENCH_REMOTE_ENV; settings 'echo "$BENCH_REMOTE_ENV"')"
check "by default the results come back beside the repository" "$THERE/remote-bench/there" \
    "$(unset BENCH_REMOTE_RESULTS; settings 'echo "$BENCH_REMOTE_RESULTS"')"

# ---- The lock and the emulator -------------------------------------------------------------

out="$(run lock take)"; check "the lock is taken" 0 $?
out="$(run start)"; check "the emulator starts" 0 $?
holds "start says the bench is ready" "$out" "Ready: emulator-57430"
first="$(cat "$RUN/emulator.pid")"

out="$(run start)"
check "start with the emulator running already succeeds" 0 $?
holds "and says it runs already" "$out" "Already running: PID $first"
check "the same emulator still runs" "$first" "$(cat "$RUN/emulator.pid")"
out="$(run start --wipe)"
check "start --wipe with the emulator running is refused" 1 $?
holds "and names the command of the remote bench" "$out" "bench/remote/stop.sh first"

out="$(run lock give)"
check "the lock is not given back while the emulator runs" 1 $?
holds "give says what runs" "$out" "the emulator (PID $first)"
check "the lock is still held" "held by tester" "$(run lock show | cut -d' ' -f1-3)"
out="$(BENCH_REMOTE_WHO=other run lock give)"
check "the lock is not given back by another name" 3 $?

# ---- Building --------------------------------------------------------------------------------

out="$(run build)"; check "the build is run there" 0 $?
holds "offline, as the values of the machine say" "$(tail -n 1 "$WORK/gradle.log")" "--offline"
out="$(run build --online)"; check "a build with the network is run there" 0 $?
holds "and says so" "$out" "Building with the network"
check "without the option that keeps Gradle from fetching" \
    "--no-daemon -q :app:assembleDebug :app:checkDebugApiLevel :harness:installDist" \
    "$(tail -n 1 "$WORK/gradle.log" | tr -s ' ')"
out="$(run build)"
holds "the build after it is offline again" "$(tail -n 1 "$WORK/gradle.log")" "--offline"
out="$(run build --fast)"; check "an option that is none is refused" 2 $?
check "and nothing was built for it" 3 "$(wc -l < "$WORK/gradle.log" | tr -d ' ')"

# ---- The load behind the measures ----------------------------------------------------------

out="$(run run calm mirror wide 2 60)"
check "a scenario on a calm machine ends with the sender's status" 0 $?
holds "its summary says the measures can be read" "$out" "reading:  the load stayed at or under the limit of 10"
holds "and gives the loads it was played under" "$out" "load:     before 3.00, while it played 3.00 to 3.00, after 3.00, later 3.00"
calm="$(last_results calm)"
check "its results came back" yes "$([ -f "$calm/summary.txt" ] && echo yes)"
check "every measure carries the load of the machine" "$(grep -c "video received=" "$calm/receiver.log")" \
    "$(grep -c "| host_load=3.00$" "$calm/measures.log")"
holds "the last measurement line of the summary too" "$(grep -A1 "measurement lines" "$calm/summary.txt" | tail -n 1)" "| host_load=3.00"

out="$(run run shot photo photo.jpg --for 2)"
check "a photo is a scenario of run.sh as well" 0 $?
holds "handed over whole from the media of the machine" "$(cat "$(last_results shot)/sender.log")" \
    "PlaybackSenderMain 127.0.0.1 57440 photo $RUN/media/photo.jpg --for 2"
holds "with the load it was shown under" "$out" "reading:  the load stayed at or under the limit of 10"
out="$(run run shot photo none.jpg)"
check "a photo the machine does not have is refused" 1 $?

echo 4 > "$WORK/sender-seconds"
( playing busy; sleep 2; echo "18.40 9.00 5.00 1/100 1" > "$WORK/loadavg" ) &
out="$(run run busy mirror wide 4 60)"
check "a scenario on a machine that got loaded exits 4" 4 $?
wait
holds "its summary says the measures cannot be read" "$out" "reading:  non concluant (machine chargée): the load reached 18.40, above the limit of 10"
busy="$(last_results busy)"
holds "its first measure was taken on a calm machine" "$(head -n 1 "$busy/measures.log")" "| host_load=3.00"
holds "its last measure on a loaded one" "$(tail -n 1 "$busy/measures.log")" "| host_load=18.40"
check "the load is not read once more when it is above the limit already" 0 \
    "$(grep -c "^load_later=" "$busy/meta.txt")"
holds "status says the machine is loaded" "$(run status)" "load 18.40 now, above the limit of 10"
echo "3.00 3.00 3.00 1/100 1" > "$WORK/loadavg"

# ---- Measures read outside a scenario ------------------------------------------------------

# The machine is calm again; the last measure was taken while it was not.
out="$(run status)"
holds "status gives the load of now" "$out" "machine:  load 3.00 now, limit 10"
holds "and the last measure with the load it was taken under" \
    "$(echo "$out" | grep -A1 "last measurement" | tail -n 1)" \
    "| host_load=18.40, above the limit of 10: non concluant (machine chargée)"
out="$(run emulator logcat)"
check "emulator.sh logcat gives every measure of the log" \
    "$(grep -c "video received=" "$busy/receiver.log")" "$(echo "$out" | grep -c "video received=")"
check "each with the load the scenario read at that instant" "$(sed 's/ | host_load=.*//' "$busy/measures.log"; grep -o "host_load=[0-9.]*" "$busy/measures.log")" \
    "$(echo "$out" | sed 's/ | host_load=.*//'; echo "$out" | grep -o "host_load=[0-9.]*")"
holds "a measure taken on a calm machine is given as it is" "$(echo "$out" | head -n 1 | sed 's/.*| //')" "host_load=3.00"
check "a measure taken on a loaded one says it cannot be read" \
    "host_load=18.40, above the limit of 10: non concluant (machine chargée)" "$(echo "$out" | tail -n 1 | sed 's/.*| //')"
# A session nobody read the load of: an hour ago, and one written this instant, once the
# last reading of the scenario is too old to be the load of that instant.
sleep 4
# And a scenario of two hours ago, whose clock.txt says the emulator's clock was not then
# where it is now against the machine's: its lines are found through that clock.
"$PYTHON3" - "$WORK/logcat" "$RUN/results/drift-20000101-000000" <<'PY'
import datetime, os, sys
line = "%s.000 I/MoonCast( 4242): video received=%d decoded=1 shown=1 | delay_ms=0\n"
now = datetime.datetime.now()
def at(when):
    return when.strftime("%m-%d %H:%M:%S")
drift = now - datetime.timedelta(hours=2)
os.mkdir(sys.argv[2])
with open(os.path.join(sys.argv[2], "clock.txt"), "w") as clock:
    clock.write("%s 1000000\n" % at(drift))
with open(os.path.join(sys.argv[2], "load.log"), "w") as loads:
    for second in range(20):
        loads.write("%d %s\n" % (1000000 + second, "6.25" if second < 10 else "9.75"))
with open(sys.argv[1], "w") as log:
    log.write(line % (at(now - datetime.timedelta(hours=1)), 1))
    log.write("%s.000 I/MoonCast( 4242): Screen format 1920x1080\n" % at(now))
    log.write(line % (at(now), 2))
    log.write(line % (at(drift + datetime.timedelta(seconds=5)), 3))
    log.write(line % (at(drift + datetime.timedelta(seconds=10)), 4))
PY
echo "7.50 3.00 3.00 1/100 1" > "$WORK/loadavg"
out="$(run emulator logcat --all)"
holds "a measure no scenario read the load of says so" "$(echo "$out" | sed -n 1p)" \
    "received=1 decoded=1 shown=1 | delay_ms=0 | host_load=?, not read at that instant (no scenario of run.sh played): non concluant"
check "a line that is not a measure is left as it is" "Screen format 1920x1080" "$(echo "$out" | sed -n 's/.*: \(Screen.*\)/\1/p')"
holds "a measure just written carries the load of now" "$(echo "$out" | sed -n 3p)" "received=2 decoded=1 shown=1 | delay_ms=0 | host_load=7.50"
check "a measure of a scenario is found through the clock of that scenario" \
    "host_load=6.25 host_load=9.75" "$(echo "$out" | sed -n '4,5p' | sed 's/.*| //' | tr '\n' ' ' | sed 's/ $//')"
echo "3.00 3.00 3.00 1/100 1" > "$WORK/loadavg"

echo 1 > "$WORK/sender-exit"
out="$(run run failed mirror wide 4 60)"
check "a sender that fails gives its own status" 1 $?

# ---- Results that do not come back ---------------------------------------------------------

: > "$WORK/no-copy"
out="$(run run uncopied mirror wide 2 60)"
check "results that could not be brought back give 255, whatever the sender's status" 255 $?
holds "the status of the scenario is said" "$out" "The results were not brought back (the scenario ended there with status 1)"
holds "and how to get the results" "$out" "bench/remote/run.sh --resume uncopied-"
check "nothing that could be read as results is left here" "" "$(ls -A "$BENCH_REMOTE_RESULTS" | grep uncopied)"
holds "the copy is given up like any connection that died" "$(tail -n 1 "$WORK/scp.log")" \
    "-o BatchMode=yes -o ConnectTimeout=20 -o ServerAliveInterval=15 -o ServerAliveCountMax=4"
rm -f "$WORK/no-copy"
out="$(run run --resume)"
check "resume then gives the status of the scenario" 1 $?
check "and its results, whole" "$(ls "$(cat "$RUN/scenario.last")" | wc -l | tr -d ' ')" \
    "$(ls "$(last_results uncopied)" | wc -l | tr -d ' ')"
rm -f "$WORK/sender-exit"

# ---- A connection that drops ---------------------------------------------------------------

: > "$WORK/drop"
out="$(run run dropped mirror wide 4 60)"
check "a connection that drops while the scenario plays is made again" 0 $?
holds "the drop is said" "$out" "The connection to there dropped"
check "and the results come back" yes "$([ -f "$(last_results dropped)/summary.txt" ] && echo yes)"

# The machine cannot be reached any more once the scenario plays: nothing comes back.
echo 12 > "$WORK/sender-seconds"
( playing lost; : > "$WORK/down" ) &
out="$(BENCH_REMOTE_RETRIES=0 run run lost mirror wide 12 60)"
check "a machine that cannot be reached any more gives 255" 255 $?
wait
holds "and says how to get the results" "$out" "bench/remote/run.sh --resume brings its results back"
check "nothing came back" "" "$(last_results lost)"
rm -f "$WORK/down"
check "the scenario still plays there" yes "$([ -n "$(cat "$RUN/scenario.pid" 2>/dev/null)" ] && echo yes)"
out="$(run run second mirror wide 2 60)"
check "a second scenario is refused while one plays" 1 $?
holds "and says which one plays" "$out" "A scenario plays already"
out="$(run lock give)"
check "the lock is not given back while a scenario plays" 1 $?
holds "give names the scenario" "$out" "a scenario (PID "
holds "status says a scenario plays" "$(run status)" "scenario: plays, PID "
out="$(BENCH_REMOTE_WHO= run run --resume)"
check "resume waits for the scenario and gives its status, without a name or the lock" 0 $?
holds "resume prints its summary" "$out" "sender:   exit 0"
lost="$(last_results lost)"
check "and brings its results back" yes "$([ -f "$lost/summary.txt" ] && echo yes)"
check "with every measure of the scenario" "$(grep -c "video received=" "$lost/receiver.log")" \
    "$(wc -l < "$lost/measures.log" | tr -d ' ')"
out="$(run run --resume "$(basename "$calm")")"
check "resume of an earlier scenario by its name gives its status again" 0 $?
out="$(run run --resume nothing-20000101-000000)"
check "resume of a scenario that never was fails" 1 $?

# ---- Stopping ------------------------------------------------------------------------------

echo 30 > "$WORK/sender-seconds"
out="$(BENCH_REMOTE_RETRIES=0 run run long mirror wide 30 60)" &
playing long
sleep 1
out="$(run stop)"
check "stop succeeds while a scenario plays" 0 $?
holds "stop says the scenario was stopped" "$out" "The scenario that played was stopped"
holds "and that nothing is left" "$out" "Nothing of the bench runs on this machine."
wait
stopped="$(cat "$RUN/scenario.last")"
check "the scenario that was stopped has the status of a stopped sender" 143 "$(cat "$stopped/status")"
check "and kept the measures it had" yes "$([ -s "$stopped/measures.log" ] && echo yes)"
check "no sender is left" "" "$(ps -ax -o command= | grep "$WORK/jdk/bin/java" | grep -v grep)"
out="$(run lock give)"
check "the lock is given back once nothing runs" 0 $?
check "the lock is free" free "$(run lock show)"

# ---- Only what keeps to the loopback of the machine ----------------------------------------

run lock take > /dev/null
: > "$WORK/ssh.log"
for refused in relay "relay 192.0.2.7" "safari-trial up 192.0.2.7" "safari-handoff http://x" \
        "create --force" start stop "send --host 192.0.2.7 wide 5 60" "play --host 192.0.2.7 play http://x" \
        "soak --host 192.0.2.7 wide 5 60" "forward --host-base 7100" "../remote/host/stop" unknown \
        "send wide 5 60" "soak wide 5 60" "play play http://10.0.2.2:57450/clip.mp4" "play photo photo.jpg"; do
    # shellcheck disable=SC2086
    out="$(run emulator $refused)"
    check "emulator.sh $refused is refused" 2 $?
done
holds "a session that would be measured without the load is sent to run.sh" "$out" \
    "bench/remote/run.sh NAME mirror|play|photo"
# A file written outside the run directory of the bench, an address outside the machine.
for refused in "screenshots ../../../../x 1" "screenshots a/b" screenshots; do
    # shellcheck disable=SC2086
    out="$(run emulator $refused)"
    check "emulator.sh $refused is refused" 2 $?
done
for address in http://192.0.2.7/x.mp4 https://example.org/x.m3u8 http://10.0.2.2@192.0.2.7/x.mp4 \
        http://10.0.2.2.example.org/x.mp4 http://localhost.example.org:80/x; do
    out="$(run run away play "$address" --for 5)"
    check "run.sh play $address is refused" 2 $?
done
holds "and says why" "$out" "the remote bench fetches nothing from a network"
check "and nothing of them reached the machine" 0 "$(wc -l < "$WORK/ssh.log" | tr -d ' ')"
check "none of the scripts that leave the loopback was run" "" "$(cat "$WORK/reached.log" 2>/dev/null)"
out="$(run emulator status)"
holds "emulator.sh status is run there" "$out" "emulator: not running"
out="$(run emulator logcat --all)"
check "emulator.sh logcat is run there" 2 "$(wc -l < "$WORK/ssh.log" | tr -d ' ')"
: > "$WORK/ssh.log"
# The machine refuses them as well, whoever asks.
for target in http://192.0.2.7/x.mp4 "http://10.0.2.2:57450@192.0.2.7/x.mp4"; do
    out="$(cd "$TREE" && BENCH_ENV_FILE="$TREE/bench/remote/test.env" bash bench/remote/host/run.sh away play "$target" 2>&1)"
    check "the machine itself refuses to play $target" 2 $?
done
echo 2 > "$WORK/sender-seconds"
out="$(run start)"
for kind in play photo; do
    out="$(run run inside "$kind" ../clips/wide-1920x1080-60.h264 --for 2)"
    check "a $kind of a file outside the media of the machine is refused" 1 $?
done
check "no scenario was started for any of them" "" "$(ls "$RUN/results" | grep -E "^(away|inside)-")"
out="$(run run near play "http://10.0.2.2:57450/clip.mp4?x=1" --for 2)"
check "an address of the machine itself is played" 0 $?
holds "handed over as it is" "$(cat "$(last_results near)/sender.log")" "play http://10.0.2.2:57450/clip.mp4?x=1 --for 2"

# ---- An app that requires the code ---------------------------------------------------------

echo 0x204 > "$WORK/flags"
out="$(run run coded play "http://10.0.2.2:57450/clip.mp4" --for 2)"
check "a scenario is not played to an app that requires the code" 1 $?
holds "and says why" "$out" "requires the code of every device it does not know (flags 0x204)"
check "no scenario was started for it" "" "$(ls "$RUN/results" | grep -E "^coded-")"
out="$(run run paired play "http://10.0.2.2:57450/clip.mp4" --for 2 --identity key.bin)"
check "a sender that paired is played to it" 0 $?
echo 0x4 > "$WORK/flags"
out="$(run run uncoded play "http://10.0.2.2:57450/clip.mp4" --for 2)"
check "a scenario is played to an app that requires no code" 0 $?
rm -f "$WORK/flags"

# A sender that failed: its summary says why in the first line of its exception, which
# the lines of where it was would push out of its last lines.
{
    echo 'Exception in thread "main" tv.mooncast.receiver.harness.SenderException: GET /server-info answered 470: the receiver requires the code'
    for frame in 1 2 3 4 5 6 7 8; do echo "	at tv.mooncast.receiver.harness.Frame.at(Frame.java:$frame)"; done
} > "$WORK/sender-failure"
echo 1 > "$WORK/sender-exit"
out="$(run run failed play "http://10.0.2.2:57450/clip.mp4" --for 2)"
check "a sender that failed ends the scenario with its status" 1 $?
holds "and the summary gives the first line of its exception" "$out" \
    "sender's failure: Exception in thread \"main\" tv.mooncast.receiver.harness.SenderException: GET /server-info answered 470"
rm -f "$WORK/sender-failure" "$WORK/sender-exit"
out="$(run stop)"
run lock give > /dev/null

echo
if [ "$FAILED" = 0 ]; then echo "All passed."; else echo "$FAILED failed."; fi
[ "$FAILED" = 0 ]
