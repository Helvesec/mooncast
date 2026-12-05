# Settings of the remote bench. Sourced by the scripts of bench/remote on this Mac, never run.
#
# The remote bench is bench/emulator running on another machine, driven from here over ssh:
# the same scripts, in a worktree of the repository's clone on that machine, with that
# machine's values (a file made from bench/remote/example.env). Nothing of it listens on a
# network: the emulator, the receiver's ports, the test sender and the media server all
# stay on the loopback of that machine, and only ssh goes there.
#
# The machine is named by an ssh alias and nothing else (no address, no key here). Its
# alias and the project's directory there are given in the environment; the rest follows.
#
#   BENCH_REMOTE_ROUTE      the ssh alias of the machine (required)
#   BENCH_REMOTE_HOME       the project's directory there (required)
#   BENCH_REMOTE_CLONE      the clone of the repository there (this repository's "origin")
#   BENCH_REMOTE_WORKTREE   the worktree the bench builds and runs from, made by sync.sh
#   BENCH_REMOTE_ENV        the values of bench/emulator there: a file of the machine
#                           (default $BENCH_REMOTE_HOME/bench.env), or one of the worktree
#                           when the path is relative
#   BENCH_REMOTE_RUN        the run directory of the bench there (lock, logs, results):
#                           that of BENCH_AVD_HOME in those values (default
#                           $BENCH_REMOTE_HOME/avd/run, that of their defaults)
#   BENCH_REMOTE_RESULTS    where run.sh brings the results back, on this Mac (default:
#                           remote-bench/ROUTE in the directory that holds the repository)
#   BENCH_REMOTE_WHO        who uses the bench: the name written in the lock (see lock.sh)

REMOTE_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_DIR="$(cd "$REMOTE_DIR/../.." && pwd)"
# shellcheck source=../holder.sh
source "$REMOTE_DIR/../holder.sh"

# No apostrophe in these messages: bash 3.2 would read one as a quote.
: "${BENCH_REMOTE_ROUTE:?Set BENCH_REMOTE_ROUTE to the ssh alias of the machine of the bench}"
: "${BENCH_REMOTE_HOME:?Set BENCH_REMOTE_HOME to the directory of the project on that machine}"
: "${BENCH_REMOTE_CLONE:=$BENCH_REMOTE_HOME/receiver}"
: "${BENCH_REMOTE_WORKTREE:=$BENCH_REMOTE_HOME/bench-worktree}"
: "${BENCH_REMOTE_ENV:=$BENCH_REMOTE_HOME/bench.env}"
: "${BENCH_REMOTE_RUN:=$BENCH_REMOTE_HOME/avd/run}"
: "${BENCH_REMOTE_RESULTS:=$(bench_holder "$REPO_DIR")/remote-bench/$BENCH_REMOTE_ROUTE}"
REMOTE_LOCK="$BENCH_REMOTE_RUN/bench.lock"

# How every connection to the machine is made, whatever it carries. BatchMode: never a
# question asked on this Mac. A connection that died is given up after a minute without an
# answer instead of being waited on.
REMOTE_SSH_OPTIONS=(-o BatchMode=yes -o ConnectTimeout=20 -o ServerAliveInterval=15 -o ServerAliveCountMax=4)

# One command on the machine.
remote_ssh() {
    ssh "${REMOTE_SSH_OPTIONS[@]}" "$BENCH_REMOTE_ROUTE" "$1"
}

# A directory of the machine, copied whole into a directory of this Mac.
remote_fetch() { # directory there, directory here
    scp -r -q "${REMOTE_SSH_OPTIONS[@]}" "$BENCH_REMOTE_ROUTE:$1" "$2"
}

# Words quoted for the shell of the machine.
remote_quote() {
    local words
    words="$(printf '%q ' "$@")"
    printf '%s' "${words% }"
}

# The name of whoever uses the bench, or stop: a plain word, since it goes into a command.
remote_who() {
    case "${BENCH_REMOTE_WHO:-}" in
        "" | *[!A-Za-z0-9._-]*)
            echo "Set BENCH_REMOTE_WHO to your name (letters, digits, . _ -): the lock is held by name." >&2
            return 2 ;;
    esac
    echo "$BENCH_REMOTE_WHO"
}

# A piece of shell that stops (status 3) unless the lock is held under this name; put in
# front of what is run on the machine, so that the check and the work are one command.
remote_lock_check() { # who
    echo "if [ \"\$(cat $(remote_quote "$REMOTE_LOCK/owner") 2>/dev/null)\" != $(remote_quote "$1") ]; then" \
        "echo \"The lock of the remote bench is not held by $1: bench/remote/lock.sh take\" >&2; exit 3; fi;"
}

# The file of the machine's values, as the machine finds it.
remote_values() {
    case "$BENCH_REMOTE_ENV" in
        /*) echo "$BENCH_REMOTE_ENV" ;;
        *) echo "$BENCH_REMOTE_WORKTREE/$BENCH_REMOTE_ENV" ;;
    esac
}

# The command that runs a script of the worktree on the machine with the machine's values.
remote_script() { # script-in-worktree [arguments]
    echo "cd $(remote_quote "$BENCH_REMOTE_WORKTREE") &&" \
        "BENCH_ENV_FILE=$(remote_quote "$(remote_values)")" \
        "BENCH_REMOTE_WHO=$(remote_quote "${BENCH_REMOTE_WHO:-}") bash $(remote_quote "$@")"
}

# A script of the worktree on the machine, with the machine's values, under the lock.
remote_bench() { # script-in-worktree [arguments]
    local who
    who="$(remote_who)" || return 2
    remote_ssh "$(remote_lock_check "$who") $(remote_script "$@")"
}

# The same without the lock: for what only reads the bench (its state, the result of a
# scenario), which whoever does not hold the lock may ask as well.
remote_reading() { # script-in-worktree [arguments]
    remote_ssh "$(remote_script "$@")"
}
