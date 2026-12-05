#!/usr/bin/env bash
# Usage, on the machine of the remote bench (run there by bench/remote/status.sh):
#   bench/remote/host/status.sh
#
# Says where the remote bench stands: the commit of its worktree, the load of the machine
# now against the limit above which its measures are not read, the scenario that plays or
# the last one that played, and what bench/emulator/status.sh says of the emulator and the
# app. The last measurement line is followed by the load it was written under, which is
# not the load of now (load.py, "stream").
set -uo pipefail
BENCH="$(cd "$(dirname "$0")/../../emulator" && pwd)"
source "$BENCH/env.sh"
source "$(dirname "$0")/scenario.sh"

echo "worktree: $(git -C "$REPO_DIR" log -1 --format='%h %s')"
load="$(host_load)"
limit="$(load_limit)"
if awk -v load="$load" -v limit="$limit" 'BEGIN { exit !(load > limit) }'; then
    echo "machine:  load $load now, above the limit of $limit: a scenario played now cannot be read" \
        "($(getconf _NPROCESSORS_ONLN) processors)"
else
    echo "machine:  load $load now, limit $limit ($(getconf _NPROCESSORS_ONLN) processors)"
fi
playing="$(scenario_pid)"
last="$(scenario_last)"
if [ -n "$playing" ]; then
    echo "scenario: plays, PID $playing, $last"
elif [ -z "$last" ]; then
    echo "scenario: none played yet"
elif [ -f "$last/status" ]; then
    echo "scenario: none plays; the last, $last, ended with status $(cat "$last/status")"
else
    echo "scenario: none plays; the last, $last, stopped without a result"
fi
clock=""
if [ -n "$(bench_emulator_pid)" ]; then
    # One instant, as the emulator's log writes it and as this machine counts it.
    clock="$(bench_adb shell "date '+%m-%d %H:%M:%S'" 2>/dev/null | tr -d '\r') $(date +%s)"
fi
# shellcheck disable=SC2086
"$BENCH/status.sh" | BENCH_LOADAVG_FILE="${BENCH_LOADAVG_FILE:-}" \
    "$PYTHON" "$LOAD_PY" stream "$RUN_DIR/results" "$limit" $clock || true
