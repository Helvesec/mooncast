#!/usr/bin/env bash
# Usage: bench/emulator/clips.sh
#
# Makes the H.264 clips the test sender plays, under $BENCH_HOME/avd/run/clips (ffmpeg
# writes files only; nothing is shown or played):
#
#   wide-1920x1080-60.h264   16:9, 60 pictures per second, 10 s
#   ultra-1920x540-60.h264   32:9, 60 pictures per second, 10 s
#   hd-1280x720-60.h264      16:9, 60 pictures per second, 10 s (lighter to decode)
#
# Both show ffmpeg's test card "testsrc2": it moves all the time and draws a running clock
# and a picture counter, so that two screenshots taken at different instants differ. Each holds one key frame, the
# first picture, as a session of a Mac does; the sender starts the clip again when it ends.
set -euo pipefail
source "$(dirname "$0")/env.sh"

CLIPS="$RUN_DIR/clips"
mkdir -p "$CLIPS"

make_clip() { # name width height
    local out="$CLIPS/$1"
    [ -f "$out" ] && { echo "Already there: $out"; return; }
    "$FFMPEG" -hide_banner -loglevel error -nostdin -y \
        -f lavfi -i "testsrc2=size=$2x$3:rate=60" -t 10 \
        -c:v libx264 -profile:v high -pix_fmt yuv420p -bf 0 -refs 1 \
        -x264-params "keyint=100000:min-keyint=100000:scenecut=0:sliced-threads=0" \
        -tune zerolatency -crf 28 -bsf:v h264_mp4toannexb -f h264 "$out"
    echo "Made $out ($(wc -c < "$out" | tr -d ' ') bytes)"
}
make_clip wide-1920x1080-60.h264 1920 1080
make_clip ultra-1920x540-60.h264 1920 540
make_clip hd-1280x720-60.h264 1280 720
