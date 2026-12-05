# The directory that holds a repository. Sourced by bench/emulator/env.sh and
# bench/remote/env.sh, never run.

# The directory that holds the repository of DIRECTORY: that of its main checkout when
# DIRECTORY is one of its worktrees, so that all of them find the same one; that of
# DIRECTORY itself when it is no checkout of git.
bench_holder() { # directory
    local common
    common="$(cd "$1" && git rev-parse --git-common-dir 2>/dev/null)" || common=""
    if [ -n "$common" ]; then
        common="$(cd "$1" && cd "$common" && pwd -P)"
        case "$common" in
            */.git) dirname "$(dirname "$common")"; return ;;
            ?*) dirname "$common"; return ;;
        esac
    fi
    dirname "$1"
}
