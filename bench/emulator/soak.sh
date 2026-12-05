#!/usr/bin/env bash
# Usage: bench/emulator/soak.sh CLIP SECONDS FPS [FakeSenderMain options]
#
# Plays one long session (send.sh with the same arguments) and samples the app every 30 s:
# threads, memory (PSS, kB), open file descriptors ("fds=?" on the trial build, which
# refuses run-as: they are counted on the debug build only), and the load of this Mac (1 min
# average; "host_load" on a machine that is not a Mac). Prints the samples, then the result of the sender and every measurement line of
# the receiver. Leaks show as figures that keep growing; a freeze shows as "shown" that
# stops following "received". The emulator shares the Mac: when the load is far above the
# number of cores, pictures come out of its decoder late whatever the app does.
set -euo pipefail
source "$(dirname "$0")/env.sh"

sample() {
    local pid threads pss fds
    pid="$(bench_adb shell pidof "$PACKAGE" | tr -d '\r')"
    if [ -z "$pid" ]; then echo "$(date +%H:%M:%S) app not running"; return; fi
    threads="$(bench_adb shell ls /proc/"$pid"/task | wc -l | tr -d ' ')"
    pss="$(bench_adb shell dumpsys meminfo "$PACKAGE" | awk '/TOTAL PSS:/ {print $3; exit}')"
    fds="$(bench_app_fds "$pid")"
    echo "$(date +%H:%M:%S) pid=$pid threads=$threads pss_kB=$pss fds=$fds" \
        "$(bench_host_load)"
}

bench_adb logcat -c
echo "before:"; sample
"$BENCH_DIR/send.sh" "$@" > "$RUN_DIR/soak-sender.log" 2>&1 &
sender=$!
while kill -0 "$sender" 2>/dev/null; do
    for _ in $(seq 1 30); do
        kill -0 "$sender" 2>/dev/null || break
        sleep 1
    done
    sample
done
wait "$sender" && status=0 || status=$?
sleep 3
echo "after:"; sample
echo "sender (exit $status):"; cat "$RUN_DIR/soak-sender.log"
echo "receiver:"
bench_adb logcat -d -v time -s "$LOG_TAG":V | grep -vE "SETUP|Audio sync"
