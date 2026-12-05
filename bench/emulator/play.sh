#!/usr/bin/env bash
# Usage: bench/emulator/play.sh play URL [PlaybackSenderMain options]
#        bench/emulator/play.sh photo FILE [options]
#        bench/emulator/play.sh --host HOST play|photo ...
#
# Hands a video address or a photo to the receiver in the emulator with the test sender of
# the harness (PlaybackSenderMain), from this Mac, through the redirections of forward.sh.
# The address must be one the emulator can fetch: this Mac's LAN address, not its loopback
# (the receiver refuses an address of itself, and the emulator's loopback is not the Mac's).
# Run without arguments to see the options of the sender.
set -euo pipefail
source "$(dirname "$0")/env.sh"

HOST=127.0.0.1
if [ "${1:-}" = "--host" ]; then
    HOST="$2"
    shift 2
fi
DIST="$REPO_DIR/harness/build/install/harness/lib"
if [ ! -d "$DIST" ] || [ -n "$(find "$REPO_DIR/harness/src/main" "$REPO_DIR/core/src/main" \
        -newer "$DIST" -name '*.java' -print -quit)" ]; then
    bench_gradle :harness:installDist
    touch "$DIST"
fi
SENDER=("$JAVA_HOME/bin/java" -cp "$DIST/*" tv.mooncast.receiver.harness.PlaybackSenderMain)
if [ $# -lt 2 ]; then
    "${SENDER[@]}" || true
    exit 2
fi
exec "${SENDER[@]}" "$HOST" "$CONTROL_PORT" "$@"
