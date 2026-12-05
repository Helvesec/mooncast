#!/usr/bin/env bash
# Usage, on the machine of the remote bench (run there by bench/remote/stop.sh):
#   bench/remote/host/stop.sh
#
# Stops what the bench runs on the machine: the scenario that plays (its sender is stopped
# and what it gave until then is kept), a media server a "play" scenario left behind, the
# emulator, the bench's adb server. Each by the PID the bench recorded, after checking
# what that PID runs; then says what is left.
set -uo pipefail
BENCH="$(cd "$(dirname "$0")/../../emulator" && pwd)"
source "$BENCH/env.sh"
source "$(dirname "$0")/media-server.sh"
source "$(dirname "$0")/scenario.sh"

playing="$(scenario_pid)"
if [ -n "$playing" ]; then
    kill "$playing"
    # It stops its sender, then reads the receiver's log and writes its summary.
    for _ in $(seq 1 30); do
        [ -z "$(scenario_pid)" ] && break
        sleep 1
    done
    if [ -n "$(scenario_pid)" ]; then
        echo "Still running: scenario PID $playing ($(scenario_last))" >&2
        exit 1
    fi
    echo "The scenario that played was stopped: $(scenario_last)"
fi
media_server_stop
"$BENCH/stop.sh"
status=$?
left="$(bench_emulator_pid)"
if [ -n "$left" ]; then
    echo "Still running: emulator PID $left" >&2
    exit 1
fi
for port in "$CONSOLE_PORT" "$((CONSOLE_PORT + 1))" "${BENCH_ADB_SERVER_PORT:-}" "$CONTROL_PORT" "${BENCH_MEDIA_PORT:-}"; do
    [ -n "$port" ] || continue
    if lsof -nP -iTCP:"$port" -sTCP:LISTEN >/dev/null 2>&1; then
        echo "Port $port still has a listener:" >&2
        lsof -nP -iTCP:"$port" -sTCP:LISTEN >&2
        status=1
    fi
done
[ "$status" = 0 ] && echo "Nothing of the bench runs on this machine."
exit "$status"
