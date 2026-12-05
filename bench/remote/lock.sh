#!/usr/bin/env bash
# Usage: BENCH_REMOTE_WHO=name bench/remote/lock.sh take [--wait SECONDS]
#        BENCH_REMOTE_WHO=name bench/remote/lock.sh give
#        bench/remote/lock.sh show
#
# The lock of the remote bench, on the machine itself: the directory
# $BENCH_REMOTE_RUN/bench.lock, made with mkdir (which succeeds for one caller only), the
# same way as avd/run/bench.lock for the Mac's emulator. It holds the name of whoever took
# it and since when. One emulator and one worktree are shared there: every other script of
# bench/remote refuses to work unless the lock is held under BENCH_REMOTE_WHO.
#
# take  takes the lock, or says who holds it (status 1); --wait tries again every 10 s
# give  gives it back, if it is held under this name and nothing of the bench runs there
#       any more: the emulator, a scenario or a media server that still runs keeps the
#       lock (status 1, with what runs), until bench/remote/stop.sh has stopped it
# show  says who holds it
#
# A lock left behind by an agent that is gone is never broken by a script: read "show",
# make sure nothing of that agent runs any more, then remove the directory by hand.
set -euo pipefail
source "$(dirname "$0")/env.sh"

LOCK="$(remote_quote "$REMOTE_LOCK")"
SHOW="if [ -d $LOCK ]; then echo \"held by \$(cat $LOCK/owner 2>/dev/null || echo unknown) since \$(cat $LOCK/since 2>/dev/null || echo unknown)\"; else echo free; fi"

case "${1:-}" in
    take)
        who="$(remote_who)"
        wait_seconds=0
        [ "${2:-}" = "--wait" ] && wait_seconds="$3"
        deadline=$((SECONDS + wait_seconds))
        while true; do
            if remote_ssh "mkdir -p $(remote_quote "$BENCH_REMOTE_RUN") && mkdir $LOCK 2>/dev/null \
&& echo $(remote_quote "$who") > $LOCK/owner && date '+%Y-%m-%d %H:%M:%S' > $LOCK/since"; then
                echo "Lock taken by $who."
                exit 0
            fi
            if [ $SECONDS -ge $deadline ]; then
                echo "Lock not taken: $(remote_ssh "$SHOW")" >&2
                exit 1
            fi
            sleep 10
        done
        ;;
    give)
        who="$(remote_who)"
        # More than a line: the script goes there on the connection and is run there.
        remote_ssh "bash -s -- $(remote_quote "$BENCH_REMOTE_RUN" "$who")" < "$REMOTE_DIR/host/give.sh"
        echo "Lock given back by $who."
        ;;
    show)
        remote_ssh "$SHOW"
        ;;
    *)
        sed -n '2,19p' "$0"
        exit 2
        ;;
esac
