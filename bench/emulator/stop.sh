#!/usr/bin/env bash
# Usage: bench/emulator/stop.sh
#
# Stops the bench's emulator: the process whose PID start.sh recorded, after checking that
# this PID still runs the bench's virtual device. No other process is touched. With an adb
# server of the bench's own (BENCH_ADB_SERVER_PORT), that server is stopped as well, by
# asking it on its port; the machine's shared server is never stopped.
set -euo pipefail
source "$(dirname "$0")/env.sh"

stop_own_adb_server() {
    [ -n "${BENCH_ADB_SERVER_PORT:-}" ] || return 0
    # Asked only if it is there: "adb kill-server" would start one to stop it.
    if lsof -nP -iTCP:"$BENCH_ADB_SERVER_PORT" -sTCP:LISTEN >/dev/null 2>&1; then
        "$ADB" kill-server >/dev/null 2>&1 || true
        echo "The bench's adb server (port $BENCH_ADB_SERVER_PORT) was asked to stop."
    fi
}

pid="$(bench_emulator_pid)"
if [ -z "$pid" ]; then
    echo "The bench emulator is not running."
    rm -f "$PID_FILE"
    stop_own_adb_server
    exit 0
fi
# Asked first through its console, which lets it close its disk images properly.
bench_adb emu kill >/dev/null 2>&1 || true
for _ in $(seq 1 20); do
    [ -z "$(bench_emulator_pid)" ] && break
    sleep 1
done
pid="$(bench_emulator_pid)"
if [ -n "$pid" ]; then
    kill "$pid"
    for _ in $(seq 1 10); do
        [ -z "$(bench_emulator_pid)" ] && break
        sleep 1
    done
fi
if [ -n "$(bench_emulator_pid)" ]; then
    echo "PID $pid did not stop." >&2
    exit 1
fi
rm -f "$PID_FILE"
stop_own_adb_server
echo "Stopped."
