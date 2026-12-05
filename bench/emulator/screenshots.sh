#!/usr/bin/env bash
# Usage: bench/emulator/screenshots.sh NAME [COUNT] [INTERVAL_SECONDS]
#
# Takes COUNT screenshots (default 3) of the bench's emulator, INTERVAL_SECONDS apart
# (default 2), into $BENCH_HOME/avd/run/shots/NAME-1.png, NAME-2.png... and prints, for each,
# its size, a digest, and the box that holds everything that is not black: with a picture
# on screen, that box is the picture, which shows how it was fitted to the screen. Two
# shots with different digests show that the picture moves.
set -euo pipefail
source "$(dirname "$0")/env.sh"

NAME="$1"
COUNT="${2:-3}"
INTERVAL="${3:-2}"
SHOTS="$RUN_DIR/shots"
mkdir -p "$SHOTS"
for i in $(seq 1 "$COUNT"); do
    out="$SHOTS/$NAME-$i.png"
    bench_adb exec-out screencap -p > "$out"
    # cropdetect reports the box of what is brighter than near-black, as w:h:x:y.
    box="$("$FFMPEG" -hide_banner -nostdin -loop 1 -i "$out" -frames:v 3 \
        -vf "cropdetect=limit=24:round=2:reset=0" -f null - 2>&1 \
        | sed -n 's/.*crop=\([0-9:]*\).*/\1/p' | tail -n 1)"
    size="$("$FFPROBE" -v error -select_streams v:0 \
        -show_entries stream=width,height -of csv=p=0:s=x "$out")"
    echo "$out $size md5=$(bench_md5 "$out") picture(w:h:x:y)=${box:-none}"
    if [ "$i" -lt "$COUNT" ]; then sleep "$INTERVAL"; fi
done
