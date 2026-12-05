#!/usr/bin/env bash
# Usage: BENCH_REMOTE_WHO=name bench/remote/sync.sh [COMMIT] [--branch NAME]
#
# Brings one commit of this repository (default HEAD) to the machine of the remote bench
# and checks it out in the bench's worktree there.
#
# The commit travels by git only: it is pushed to the clone on the machine (this
# repository's "origin") as branch NAME (default: the branch checked out here), without
# force, so that a branch there only ever moves forward. A commit the clone already has is
# not pushed again. The worktree there ($BENCH_REMOTE_WORKTREE) is made the first time and
# holds no branch: it is put on the commit itself, and only if none of its tracked files
# was changed. Nothing is reset, cleaned or overwritten.
set -euo pipefail
source "$(dirname "$0")/env.sh"

who="$(remote_who)"
commit_name=HEAD
branch=""
while [ $# -gt 0 ]; do
    case "$1" in
        --branch) branch="$2"; shift 2 ;;
        -*) echo "Unknown option $1" >&2; exit 2 ;;
        *) commit_name="$1"; shift ;;
    esac
done
commit="$(git -C "$REPO_DIR" rev-parse --verify "$commit_name^{commit}")"
[ -n "$branch" ] || branch="$(git -C "$REPO_DIR" symbolic-ref --short HEAD)"

check="$(remote_lock_check "$who")"
clone="$(remote_quote "$BENCH_REMOTE_CLONE")"
if remote_ssh "$check git -C $clone cat-file -e $commit^{commit} 2>/dev/null"; then
    echo "The clone on $BENCH_REMOTE_ROUTE already has $commit."
else
    status=$?
    # 1 or 128: the clone answered that it does not have the commit. Anything else (the
    # lock, ssh) is not an answer.
    case "$status" in
        1 | 128) git -C "$REPO_DIR" push origin "$commit:refs/heads/$branch" ;;
        *) exit "$status" ;;
    esac
fi
# The checkout is more than a line: the script goes there and is run there.
scp -q "${REMOTE_SSH_OPTIONS[@]}" "$REMOTE_DIR/host/sync.sh" "$BENCH_REMOTE_ROUTE:$BENCH_REMOTE_RUN/host-sync.sh"
remote_ssh "$check bash $(remote_quote "$BENCH_REMOTE_RUN/host-sync.sh" \
    "$BENCH_REMOTE_CLONE" "$BENCH_REMOTE_WORKTREE" "$commit")"
