# The scenario the remote bench plays, and the load of its machine. Sourced after
# bench/emulator/env.sh by the scripts of bench/remote/host, never run.
#
# One scenario plays at a time. It plays detached from whoever started it, so that a
# connection that drops takes nothing with it, and says where it stands in two files of
# the run directory:
#
#   scenario.pid    the PID of the process that plays it (bench/remote/host/run.sh --play)
#   scenario.last   the directory of the results of the last scenario started
#
# A scenario is over when its directory holds "status", the last file it writes.

SCENARIO_PID_FILE="$RUN_DIR/scenario.pid"
SCENARIO_LAST="$RUN_DIR/scenario.last"

# The PID of the scenario that plays if it is still that process, else nothing.
scenario_pid() {
    [ -f "$SCENARIO_PID_FILE" ] || return 0
    local pid
    pid="$(cat "$SCENARIO_PID_FILE")"
    [ -n "$pid" ] || return 0
    if ps -p "$pid" -o command= 2>/dev/null | grep -q -- "host/run.sh --play"; then
        echo "$pid"
    fi
}

# The directory of the last scenario started, or nothing.
scenario_last() {
    [ -f "$SCENARIO_LAST" ] && cat "$SCENARIO_LAST"
    return 0
}

# The load of this machine (1 min average), the number alone. BENCH_LOADAVG_FILE names a
# file to read it from instead of the system: the tests of the bench give theirs.
host_load() {
    if [ -n "${BENCH_LOADAVG_FILE:-}" ]; then
        cut -d' ' -f1 "$BENCH_LOADAVG_FILE"
    else
        bench_host_load | cut -d= -f2
    fi
}

# The load above which a measure of this bench is not to be read, and how long after a
# scenario the load is read once more: BENCH_LOAD_LIMIT and BENCH_LOAD_RECHECK_SECONDS of
# the machine's values, else those of the test matrix (bench/matrix/thresholds.conf).
LOAD_PY="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/load.py"
load_limit() {
    if [ -n "${BENCH_LOAD_LIMIT:-}" ]; then echo "$BENCH_LOAD_LIMIT"; else "$PYTHON" "$LOAD_PY" limit; fi
}
load_recheck_seconds() {
    if [ -n "${BENCH_LOAD_RECHECK_SECONDS:-}" ]; then
        echo "$BENCH_LOAD_RECHECK_SECONDS"
    else
        "$PYTHON" "$LOAD_PY" recheck
    fi
}
