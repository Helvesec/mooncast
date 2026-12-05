#!/usr/bin/env bash
# Usage: bench/emulator/start.sh [--wipe]
#
# Starts the bench's emulator without a window and without sound, on the console port of
# env.sh (5700, adb device "emulator-5700", unless BENCH_CONSOLE_PORT names another), and
# waits until Android has booted and calmed down (at most 90 s more). Its PID is written to
# $BENCH_AVD_HOME/run/emulator.pid; stop.sh stops that process and no other.
# --wipe starts from an empty user data partition.
set -euo pipefail
source "$(dirname "$0")/env.sh"

if [ -n "$(bench_emulator_pid)" ]; then
    echo "Already running: PID $(bench_emulator_pid) ($SERIAL)"
    exit 0
fi
if [ ! -f "$ANDROID_AVD_HOME/$AVD_NAME.ini" ]; then
    echo "No virtual device yet; run bench/emulator/create.sh first." >&2
    exit 1
fi
# The emulator takes two ports: its console, and the next one for adb.
for port in "$CONSOLE_PORT" "$((CONSOLE_PORT + 1))"; do
    if lsof -nP -iTCP:"$port" -sTCP:LISTEN >/dev/null 2>&1; then
        echo "Port $port (console $CONSOLE_PORT) is taken by another process." >&2
        exit 1
    fi
done

mkdir -p "$RUN_DIR"
[ -n "${BENCH_ANDROID_USER_HOME:-}" ] && mkdir -p "$BENCH_ANDROID_USER_HOME"
WIPE=""
[ "${1:-}" = "--wipe" ] && WIPE="-wipe-data"

# No window, no sound, nothing restored and nothing saved: every run boots the same way.
nohup "$EMULATOR" -avd "$AVD_NAME" -port "$CONSOLE_PORT" \
    -no-window -no-audio -no-boot-anim -no-snapshot \
    -memory 2048 -cores 4 -gpu "${BENCH_GPU:-host}" -no-metrics $WIPE \
    ${BENCH_EMULATOR_OPTIONS:-} \
    > "$EMULATOR_LOG" 2>&1 &
echo $! > "$PID_FILE"
echo "Emulator started: PID $(cat "$PID_FILE"), log $EMULATOR_LOG"

deadline=$((SECONDS + 300))
while [ $SECONDS -lt $deadline ]; do
    if [ -z "$(bench_emulator_pid)" ]; then
        echo "The emulator exited; see $EMULATOR_LOG" >&2
        tail -n 20 "$EMULATOR_LOG" >&2
        exit 1
    fi
    if [ "$(bench_adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ]; then
        echo "Booted after ${SECONDS}s: $SERIAL"
        # Android goes on working for a while after it reports the boot complete; a session
        # measured then is short of processor time. Wait until its load has come down.
        for _ in $(seq 1 30); do
            load="$(bench_adb shell cat /proc/loadavg 2>/dev/null | cut -d' ' -f1)"
            case "$load" in 0.*|1.*|2.*) break ;; esac
            sleep 3
        done
        echo "Load of the emulator: ${load:-unknown}"
        exit 0
    fi
    sleep 2
done
echo "Not booted after 300 s; see $EMULATOR_LOG" >&2
exit 1
