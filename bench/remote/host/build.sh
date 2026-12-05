#!/usr/bin/env bash
# Usage, on the machine of the remote bench (run there by bench/remote/build.sh):
#   bench/remote/host/build.sh [--online]
#
# Builds, in the bench's worktree, the debug app and the test senders of the harness, with
# the machine's JDK, SDK and Gradle options (with --offline there: from the project's cache),
# and checks that the app calls nothing the Android of its minSdk lacks, which is the
# Android of this bench (:app:checkDebugApiLevel, bench/api-level.py): the build fails,
# with the list of the calls, rather than leave an app that dies on the emulator.
#
# --online builds this once without the option "--offline" of the machine's values, so
# that Gradle fetches the libraries its cache lacks and keeps them there.
set -euo pipefail
source "$(dirname "$0")/../../emulator/env.sh"

case "${1:-}" in
    "") ;;
    --online)
        BENCH_GRADLE_OPTIONS="$(echo " ${BENCH_GRADLE_OPTIONS:-} " | sed 's/ --offline / /g')"
        echo "Building with the network: Gradle fetches what its cache lacks." ;;
    *) echo "Unknown option $1" >&2; exit 2 ;;
esac
started=$SECONDS
bench_gradle :app:assembleDebug :app:checkDebugApiLevel :harness:installDist
echo "Android API check: $(cat "$REPO_DIR/app/build/reports/api-level/debug.txt")"
# send.sh and play.sh build the senders again only when a source is newer than this.
touch "$REPO_DIR/harness/build/install/harness/lib"
APK="$REPO_DIR/app/build/outputs/apk/debug/app-debug.apk"
echo "Built $(git -C "$REPO_DIR" log -1 --format=%h) in $((SECONDS - started)) s:" \
    "$APK ($(wc -c < "$APK" | tr -d ' ') bytes, md5 $(bench_md5 "$APK"))"
