#!/usr/bin/env bash
# Usage: bench/remote/status.sh
#
# Says where the remote bench stands, without the lock and without changing anything: who
# holds the lock, the commit of the worktree, the load of the machine now against the limit
# above which its measures are not read, the scenario that plays or the last that played,
# the emulator, the app and its last measurement line, with the load that line was written
# under.
set -uo pipefail
source "$(dirname "$0")/env.sh"
echo "lock:     $("$REMOTE_DIR/lock.sh" show)"
remote_ssh "[ -d $(remote_quote "$BENCH_REMOTE_WORKTREE") ] || { echo 'worktree: none yet (bench/remote/sync.sh)'; exit 0; };
$(remote_script bench/remote/host/status.sh)"
