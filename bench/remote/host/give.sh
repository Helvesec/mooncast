#!/usr/bin/env bash
# Usage, on the machine of the remote bench (sent there by bench/remote/lock.sh give):
#   give.sh RUN_DIRECTORY NAME
#
# Gives the lock of the bench back, if it is held under NAME and nothing of the bench runs
# any more. What runs is read from the PIDs the bench recorded in its run directory, after
# checking what each PID runs: the emulator, a scenario, a media server. Whoever takes the
# lock next starts from a bench that is stopped, as the directions for use have it.
#
# It reads nothing of the worktree, so that it says the same whatever commit is there.
#
# Exit status: 0 the lock was given back; 1 something of the bench still runs (said on the
# error output), the lock is kept; 3 the lock is not held under NAME.
set -uo pipefail
RUN_DIR="$1"
WHO="$2"
LOCK="$RUN_DIR/bench.lock"

if [ "$(cat "$LOCK/owner" 2>/dev/null)" != "$WHO" ]; then
    echo "The lock of the remote bench is not held by $WHO: bench/remote/lock.sh take" >&2
    exit 3
fi

# Says what the PID recorded in FILE runs, if it still runs a command that holds WORD.
runs() { # file word what
    local pid
    pid="$(cat "$RUN_DIR/$1" 2>/dev/null)"
    [ -n "$pid" ] || return 1
    ps -p "$pid" -o command= 2>/dev/null | grep -q -- "$2" || return 1
    echo "$3 (PID $pid)"
}

running=""
for one in "emulator.pid|-avd |the emulator" "scenario.pid|host/run.sh --play|a scenario" \
        "media-server.pid|media_server.py|the media server"; do
    IFS='|' read -r file word what <<< "$one"
    found="$(runs "$file" "$word" "$what")" && running="${running:+$running, }$found"
done
if [ -n "$running" ]; then
    echo "The lock is kept: $running still runs on the bench. Stop it first" \
        "(bench/remote/stop.sh), then give the lock back." >&2
    exit 1
fi
rm -f "$LOCK/owner" "$LOCK/since" && rmdir "$LOCK"
