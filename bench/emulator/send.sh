#!/usr/bin/env bash
# Usage: bench/emulator/send.sh CLIP SECONDS FPS [FakeSenderMain options]
#        bench/emulator/send.sh --host HOST CLIP SECONDS FPS [options]
#
# Plays a clip and a tone to the receiver in the emulator with the test sender of the
# harness (FakeSenderMain), from this Mac, through the redirections of forward.sh.
# CLIP is a file, or the name of one made by clips.sh ("wide", "ultra", "hd"). HOST defaults to
# 127.0.0.1; give the LAN address when the relay (relay.sh) is in between. Run without
# arguments to see the options of the sender.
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
SENDER=("$JAVA_HOME/bin/java" -cp "$DIST/*" tv.mooncast.receiver.harness.FakeSenderMain)
if [ $# -lt 3 ]; then
    "${SENDER[@]}" || true
    exit 2
fi
CLIP="$1"
shift
case "$CLIP" in
    wide) CLIP="$RUN_DIR/clips/wide-1920x1080-60.h264" ;;
    ultra) CLIP="$RUN_DIR/clips/ultra-1920x540-60.h264" ;;
    hd) CLIP="$RUN_DIR/clips/hd-1280x720-60.h264" ;;
esac
exec "${SENDER[@]}" "$HOST" "$CONTROL_PORT" "$CLIP" "$@"
