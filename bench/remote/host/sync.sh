#!/usr/bin/env bash
# Usage, on the machine of the remote bench (copied and run there by bench/remote/sync.sh):
#   host-sync.sh CLONE WORKTREE COMMIT
#
# Puts the bench's worktree on COMMIT, which the clone must already have. The worktree is
# made the first time, without a branch. An existing one is moved only if none of its
# tracked files was changed; files git does not track (build outputs) are left alone.
# No reset, no clean.
set -euo pipefail
CLONE="$1"
WORKTREE="$2"
COMMIT="$3"

git -C "$CLONE" cat-file -e "$COMMIT^{commit}"
if [ ! -e "$WORKTREE" ]; then
    git -C "$CLONE" worktree add --detach "$WORKTREE" "$COMMIT" >/dev/null
    echo "Worktree made: $WORKTREE"
else
    if [ "$(cd "$WORKTREE" && cd "$(git rev-parse --git-common-dir)" && pwd -P)" \
            != "$(cd "$CLONE" && cd "$(git rev-parse --git-common-dir)" && pwd -P)" ]; then
        echo "$WORKTREE is not a worktree of $CLONE: left alone." >&2
        exit 1
    fi
    if [ -n "$(git -C "$WORKTREE" status --porcelain --untracked-files=no)" ]; then
        echo "Tracked files were changed in $WORKTREE: left alone." >&2
        git -C "$WORKTREE" status --short --untracked-files=no >&2
        exit 1
    fi
    before="$(git -C "$WORKTREE" rev-parse HEAD)"
    if [ "$before" != "$COMMIT" ]; then
        if ! git -C "$WORKTREE" merge-base --is-ancestor "$before" "$COMMIT"; then
            echo "Note: $COMMIT does not descend from the commit the worktree was on ($before)."
        fi
        git -C "$WORKTREE" checkout -q --detach "$COMMIT"
    fi
fi
echo "Worktree on $(git -C "$WORKTREE" log -1 --format='%h %s')"
