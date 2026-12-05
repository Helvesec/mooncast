#!/usr/bin/env bash
# Rebuilds the clips of the harness tests from ffmpeg's test card, byte for byte with ffmpeg 9.0
# and x264 core 165:
# - the clip the end-to-end tests send: three seconds at 640x360, one key frame each second;
# - the two clips the replay tests record a session from: one second of the test card upright,
#   one second lying down, as a phone that is turned sends them. Each holds one key frame, its
#   first picture, and no picture that refers to a later one.
# x264 writes the number of its threads into each clip, so each command gives it the number the
# clip holds, whatever the processors of the machine.
set -euo pipefail
cd "$(dirname "$0")"
ffmpeg=${FFMPEG:-/opt/homebrew/bin/ffmpeg}

"$ffmpeg" -hide_banner -loglevel error -nostdin -y \
    -f lavfi -i "testsrc2=size=640x360:rate=30" -frames:v 90 \
    -c:v libx264 -profile:v high -pix_fmt yuv420p -bf 0 -g 30 -crf 30 -threads 11 \
    -bsf:v h264_mp4toannexb -f h264 testsrc2-640x360-30fps-3s.h264

make_clip() { # name width height threads
    "$ffmpeg" -hide_banner -loglevel error -nostdin -y \
        -f lavfi -i "testsrc2=size=${2}x${3}:rate=30" -frames:v 30 \
        -c:v libx264 -profile:v high -pix_fmt yuv420p -bf 0 -refs 1 -threads "$4" \
        -x264-params "keyint=100000:min-keyint=100000:scenecut=0:sliced-threads=0" \
        -tune zerolatency -crf 30 -bsf:v h264_mp4toannexb -f h264 \
        "replay-${1}-${2}x${3}-30fps-1s.h264"
}
make_clip portrait 166 360 11
make_clip landscape 360 166 5
