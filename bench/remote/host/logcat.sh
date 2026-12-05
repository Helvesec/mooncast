#!/usr/bin/env bash
# Usage, on the machine of the remote bench (run there by bench/remote/emulator.sh logcat):
#   bench/remote/host/logcat.sh [the options of bench/emulator/logcat.sh]
#
# Prints what bench/emulator/logcat.sh prints, each measurement line of the receiver
# followed by the load of the machine when the receiver wrote it:
#
#   ... | host_load=6.53
#   ... | host_load=12.95, above the limit of 10: non concluant (machine chargée)
#   ... | host_load=?, not read at that instant (no scenario of run.sh played): non concluant
#
# The figures of the emulator are the receiver's only on a calm machine (load.py). The load
# of a line is the reading a scenario made at that instant (bench/remote/run.sh reads it
# every second while it plays), or the load read now for a line written within the last
# seconds, as with --follow. A session played while nothing read the load has none: its
# lines are given, and said to be unreadable.
set -uo pipefail
HOST_DIR="$(cd "$(dirname "$0")" && pwd)"
BENCH="$(cd "$HOST_DIR/../../emulator" && pwd)"
source "$BENCH/env.sh"
source "$HOST_DIR/scenario.sh"
for option in "$@"; do
    [ "$option" = "--clear" ] && exec "$BENCH/logcat.sh" "$@"
done
# One instant, as the emulator's log writes it and as this machine counts it.
clock="$(bench_adb shell "date '+%m-%d %H:%M:%S'" | tr -d '\r') $(date +%s)"
# shellcheck disable=SC2086
"$BENCH/logcat.sh" "$@" | BENCH_LOADAVG_FILE="${BENCH_LOADAVG_FILE:-}" \
    "$PYTHON" "$LOAD_PY" stream "$RUN_DIR/results" "$(load_limit)" $clock
exit "${PIPESTATUS[0]}"
