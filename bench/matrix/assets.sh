#!/usr/bin/env bash
# Usage: bench/matrix/assets.sh [DIRECTORY]
#
# Makes everything the matrix sends, under DIRECTORY ($BENCH_HOME/avd/run/matrix/assets by
# default, outside the repository). ffmpeg and the AAC encoder of this Mac write files only:
# nothing is shown or played. What is already there is kept.
#
#   clips/wide-1920x1080-60.h264    16:9 at 60 pictures per second, 10 s
#   clips/ultra-1920x540-60.h264    32:9
#   clips/tall-608x1080-60.h264     a phone held upright
#   clips/hd-1280x720-60.h264       16:9, lighter to decode: for what measures the sound
#   clips/land-1920x884-30.h264     a phone lying down, 30 pictures per second, 6 s
#   clips/port-498x1080-30.h264     the same phone upright, 4 s
#   turn/                           a synthetic session of two sizes: lying down 6 s,
#                                   upright 4 s, lying down 4 s, with a tone (PCM)
#   eld/                            a synthetic session lying down, 10 s, with the tone in
#                                   AAC-ELD frames of 480 samples (only if this Mac's
#                                   encoder makes them; a note is printed otherwise)
#   media/clip.mp4                  20 s, 1280x720 at 30 pictures per second, H.264 and AAC
#   media/hls/clip.m3u8             the same as a playlist of 4 s segments
#   media/tone.mp3                  20 s of a tone: a sound without pictures
#   media/odd.mp4                   8 s, described as 853x480: an odd width, which a
#                                   decoder that wants pictures aligned on two refuses
#   media/photo.jpg                 3000x2250, bright to its edges
#   media/formats/                  the media of the "formats" family, made by formats.sh
#                                   when that family is played (MATRIX_FAMILY)
#
# Every clip is ffmpeg's test card "testsrc2": it moves all the time, so two screenshots
# taken at different instants differ. Each clip for the test sender holds one key frame,
# its first picture, as a session of a Mac does.
set -euo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
source "$HERE/../emulator/env.sh"

ASSETS="${1:-$RUN_DIR/matrix/assets}"
FFMPEG=/opt/homebrew/bin/ffmpeg
PYTHON=/opt/homebrew/bin/python3
mkdir -p "$ASSETS/clips" "$ASSETS/media/hls"

sender_clip() { # name width height fps seconds
    local out="$ASSETS/clips/$1"
    [ -s "$out" ] && return
    "$FFMPEG" -hide_banner -loglevel error -nostdin -y \
        -f lavfi -i "testsrc2=size=$2x$3:rate=$4" -t "$5" \
        -c:v libx264 -profile:v high -pix_fmt yuv420p -bf 0 -refs 1 \
        -x264-params "keyint=100000:min-keyint=100000:scenecut=0:sliced-threads=0" \
        -tune zerolatency -crf 28 -bsf:v h264_mp4toannexb -f h264 "$out.part"
    mv "$out.part" "$out"
    echo "Made $out ($(wc -c < "$out" | tr -d ' ') bytes)"
}
sender_clip wide-1920x1080-60.h264 1920 1080 60 10
sender_clip ultra-1920x540-60.h264 1920 540 60 10
sender_clip tall-608x1080-60.h264 608 1080 60 10
sender_clip hd-1280x720-60.h264 1280 720 60 10
sender_clip land-1920x884-30.h264 1920 884 30 6
sender_clip port-498x1080-30.h264 498 1080 30 4

if [ ! -s "$ASSETS/turn/video-frames.csv" ]; then
    "$PYTHON" "$HERE/make_recording.py" "$ASSETS/turn" --fps 30 --pcm-tone \
        "$ASSETS/clips/land-1920x884-30.h264:6" "$ASSETS/clips/port-498x1080-30.h264:4" \
        "$ASSETS/clips/land-1920x884-30.h264:4"
fi
if [ ! -s "$ASSETS/eld/audio-frames.csv" ]; then
    # Two seconds more than the pictures last: the encoder's first frames hold its run-in.
    if /usr/bin/swift "$HERE/aac_eld_frames.swift" 12 "$ASSETS/eld.frames" \
            > "$ASSETS/eld.log" 2>&1; then
        "$PYTHON" "$HERE/make_recording.py" "$ASSETS/eld" --fps 30 \
            --aac-eld "$ASSETS/eld.frames" "$ASSETS/clips/land-1920x884-30.h264:10"
    else
        echo "No AAC-ELD frames (see $ASSETS/eld.log): the AAC scenario will not run" >&2
        rm -rf "$ASSETS/eld"
    fi
fi

MEDIA="$ASSETS/media"
if [ ! -s "$MEDIA/clip.mp4" ]; then
    "$FFMPEG" -hide_banner -loglevel error -nostdin -y \
        -f lavfi -i "testsrc2=size=1280x720:rate=30" \
        -f lavfi -i "sine=frequency=440:sample_rate=44100" -t 20 \
        -c:v libx264 -profile:v main -pix_fmt yuv420p -g 30 -keyint_min 30 -sc_threshold 0 \
        -crf 26 -c:a aac -b:a 96k -ac 2 -movflags +faststart -f mp4 "$MEDIA/clip.mp4.part"
    mv "$MEDIA/clip.mp4.part" "$MEDIA/clip.mp4"
fi
if [ ! -s "$MEDIA/hls/clip.m3u8" ]; then
    "$FFMPEG" -hide_banner -loglevel error -nostdin -y -i "$MEDIA/clip.mp4" -c copy \
        -f hls -hls_time 4 -hls_playlist_type vod \
        -hls_segment_filename "$MEDIA/hls/clip-%03d.ts" "$MEDIA/hls/clip.m3u8"
fi
if [ ! -s "$MEDIA/tone.mp3" ]; then
    "$FFMPEG" -hide_banner -loglevel error -nostdin -y \
        -f lavfi -i "sine=frequency=440:sample_rate=44100" -t 20 -ac 2 -b:a 128k \
        -f mp3 "$MEDIA/tone.mp3.part"
    mv "$MEDIA/tone.mp3.part" "$MEDIA/tone.mp3"
fi
if [ ! -s "$MEDIA/odd.mp4" ]; then
    # No encoder here writes an odd width (colour is stored at half the width). The video
    # an iPhone handed over with one said so in its container only: the stream is 854 wide
    # and the file describes it as 853. This writes the same: the two places of the MP4
    # that give the width, the track header and the sample description, are set to 853.
    "$FFMPEG" -hide_banner -loglevel error -nostdin -y \
        -f lavfi -i "testsrc2=size=854x480:rate=25" \
        -f lavfi -i "sine=frequency=440:sample_rate=44100" -t 8 \
        -c:v libx264 -profile:v main -pix_fmt yuv420p -g 25 -crf 26 -c:a aac -b:a 96k -ac 2 \
        -movflags +faststart -f mp4 "$MEDIA/even.mp4"
    "$PYTHON" - "$MEDIA/even.mp4" "$MEDIA/odd.mp4" <<'PY'
import struct, sys
data = bytearray(open(sys.argv[1], "rb").read())
# Track header: width and height as 16.16 numbers, its last eight bytes.
header = struct.pack(">II", 854 << 16, 480 << 16)
at = data.find(header, data.find(b"tkhd"))
assert data.count(header) == 1 and at > 0, "track header of 854x480 not found"
data[at:at + 4] = struct.pack(">I", 853 << 16)
# Sample description: width and height on two bytes each, 28 bytes behind its name.
entry = data.find(b"avc1", data.find(b"stsd"))
assert entry > 0 and data[entry + 28:entry + 32] == struct.pack(">HH", 854, 480), \
    "sample description of 854x480 not found"
data[entry + 28:entry + 30] = struct.pack(">H", 853)
open(sys.argv[2], "wb").write(data)
PY
    rm -f "$MEDIA/even.mp4"
fi
if [ ! -s "$MEDIA/photo.jpg" ]; then
    "$FFMPEG" -hide_banner -loglevel error -nostdin -y \
        -f lavfi -i "testsrc2=size=3000x2250:rate=1" -frames:v 1 -q:v 3 \
        -f image2 "$MEDIA/photo.jpg.part"
    mv "$MEDIA/photo.jpg.part" "$MEDIA/photo.jpg"
fi
# The media of the "formats" family, when it is played: see formats.sh.
case "${MATRIX_FAMILY:-base}" in
    formats | all) "$HERE/formats.sh" "$MEDIA/formats" ;;
esac
echo "Assets in $ASSETS"
