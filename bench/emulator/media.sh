#!/usr/bin/env bash
# Usage: bench/emulator/media.sh [--formats]
#
# Makes, under $BENCH_HOME/avd/run/media, what a sender hands over to the receiver by its
# address or whole (ffmpeg writes files only; nothing is shown or played):
#
#   clip.mp4          45 s, 1280x720 at 30 pictures per second, H.264 and AAC
#   hls/clip.m3u8     the same as a live-stream playlist of 4 s segments
#   photo.jpg         3000x2250, the proportions of a photo of a phone held sideways; the
#                     test card is bright to its edges, so that the box screenshots.sh
#                     measures is the frame the photo was given
#   turned.jpg        the same picture stored turned a quarter to the left (2250x3000), with
#                     the note in the file that says to turn it back (Exif orientation 6), as
#                     a phone stores a photo: on screen it must look exactly like photo.jpg
#   mp4.html hls.html a page each with the video, for Safari: see media-page.html
#
# The video is ffmpeg's test card "testsrc2": it moves all the time and draws a running
# clock, so that screenshots taken at different instants differ and each tells the position
# it was taken at. The sound is a tone. A key frame every second lets a player move to any
# second. Serve the directory with media_server.py.
#
# With --formats it also makes, under formats/, one video or sound of each kind a sender
# may hand over (bench/matrix/formats.sh says which): what the "formats" family of the
# matrix plays, for a trial by hand with play.sh, here or on the remote bench
# (bench/remote/emulator.sh media --formats, then bench/remote/run.sh NAME play
# formats/main.mp4 --for 6 --wait-start 45).
set -euo pipefail
source "$(dirname "$0")/env.sh"

FORMATS=0
case "${1:-}" in
    "") ;;
    --formats) FORMATS=1 ;;
    *) echo "Unknown option $1" >&2; exit 2 ;;
esac
MEDIA="$RUN_DIR/media"
mkdir -p "$MEDIA/hls"

if [ ! -f "$MEDIA/clip.mp4" ]; then
    "$FFMPEG" -hide_banner -loglevel error -nostdin -y \
        -f lavfi -i "testsrc2=size=1280x720:rate=30" \
        -f lavfi -i "sine=frequency=440:sample_rate=44100" -t 45 \
        -c:v libx264 -profile:v main -pix_fmt yuv420p -g 30 -keyint_min 30 -sc_threshold 0 \
        -crf 26 -c:a aac -b:a 96k -ac 2 -movflags +faststart "$MEDIA/clip.mp4"
fi
if [ ! -f "$MEDIA/hls/clip.m3u8" ]; then
    "$FFMPEG" -hide_banner -loglevel error -nostdin -y -i "$MEDIA/clip.mp4" -c copy \
        -f hls -hls_time 4 -hls_playlist_type vod \
        -hls_segment_filename "$MEDIA/hls/clip-%03d.ts" "$MEDIA/hls/clip.m3u8"
fi
if [ ! -f "$MEDIA/photo.jpg" ]; then
    "$FFMPEG" -hide_banner -loglevel error -nostdin -y \
        -f lavfi -i "testsrc2=size=3000x2250:rate=1" -frames:v 1 -q:v 3 "$MEDIA/photo.jpg"
fi
if [ ! -f "$MEDIA/turned.jpg" ]; then
    # The pixels of photo.jpg turned a quarter to the left; the Exif note then says to turn
    # them a quarter to the right.
    "$FFMPEG" -hide_banner -loglevel error -nostdin -y -i "$MEDIA/photo.jpg" \
        -vf "transpose=2" -frames:v 1 -q:v 3 "$MEDIA/lying.jpg"
    "$PYTHON" - "$MEDIA/lying.jpg" "$MEDIA/turned.jpg" <<'PY'
import struct, sys
data = open(sys.argv[1], "rb").read()
assert data[:2] == b"\xff\xd8"
# One Exif directory with one entry: tag 0x0112 (orientation), a short, value 6.
tiff = b"MM\x00\x2a" + struct.pack(">I", 8) + struct.pack(">H", 1) \
    + struct.pack(">HHIHH", 0x0112, 3, 1, 6, 0) + struct.pack(">I", 0)
exif = b"Exif\x00\x00" + tiff
open(sys.argv[2], "wb").write(data[:2] + b"\xff\xe1" + struct.pack(">H", len(exif) + 2)
                              + exif + data[2:])
PY
    rm -f "$MEDIA/lying.jpg"
fi
sed -e 's|@SOURCE@|clip.mp4|' -e 's|@TITLE@|Bench MP4|' "$BENCH_DIR/media-page.html" > "$MEDIA/mp4.html"
sed -e 's|@SOURCE@|hls/clip.m3u8|' -e 's|@TITLE@|Bench HLS|' "$BENCH_DIR/media-page.html" > "$MEDIA/hls.html"
for file in clip.mp4 hls/clip.m3u8 photo.jpg turned.jpg mp4.html hls.html; do
    echo "$MEDIA/$file ($(wc -c < "$MEDIA/$file" | tr -d ' ') bytes)"
done
if [ "$FORMATS" = 1 ]; then
    bash "$BENCH_DIR/../matrix/formats.sh" "$MEDIA/formats"
fi
