#!/usr/bin/env bash
# Usage: BENCH_REMOTE_WHO=name bench/remote/build.sh [--online]
#
# Builds, on the machine of the remote bench, the debug app and the test senders from the
# commit sync.sh put in the worktree there (Gradle offline, from the cache kept there), and
# checks there that the app calls nothing Android 11 lacks (see bench/remote/host/build.sh).
#
# --online lets Gradle fetch, for this build alone, what the cache there does not hold:
# the libraries a commit brought to the app since the cache was last filled (media3 and
# what it needs, on 16 November 2026). Gradle fetches them from the repositories
# settings.gradle names and keeps them in the cache of the bench, where the builds that
# follow find them without the network. Nothing else of the bench fetches from a network.
set -euo pipefail
source "$(dirname "$0")/env.sh"
case "${1:-}" in
    "") remote_bench bench/remote/host/build.sh ;;
    --online) remote_bench bench/remote/host/build.sh --online ;;
    *) echo "Unknown option $1" >&2; exit 2 ;;
esac
