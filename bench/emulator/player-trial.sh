#!/usr/bin/env bash
# Usage: bench/emulator/player-trial.sh --media-host ADDRESS [--seconds N] [--web-seconds N]
#                                       [--out DIRECTORY] [--only NAME,NAME] [NAME=URL ...]
#
# Hands the videos of player-media.sh over to the receiver in the bench's emulator, one
# after the other, with the test sender, and prints for each one line of figures read
# from the log of the receiver and from what the sender read:
#
#   name | verdict | loaded in (ms) | first picture (ms) | the position its sender read,
#   first and last while playing, and how much of a second it gained a second over the
#   second half of the trial | the sizes of the pictures in the order they came | what
#   its sender was told | the error
#
# The verdict is "plays" when the video was loaded, a picture was drawn, its sender was
# told "playing", no error was told and the position gained 0.9 to 1.1 s a second;
# "refused" when the video was given up and its sender told so (stopped, error) without
# ever being told "playing"; anything else is a "FAULT". The videos under locked/ must be
# refused, in words that say their content is protected; every other must play: the exit status is 0 when each did what it must.
#
# "ladder" is served by paced_server.py, at 900 kbit/s for its first 25 s and as fast as
# it goes afterwards, and played for 60 s at least: its player must take a lower quality,
# then a higher one, and the pictures must have had two sizes at least for it to "play".
#
# "upright" plays in 720x1280, the least of its qualities that fills its picture on the
# screen of the bench, 1920x1080, as it is, and never in 1080x1920. An app that takes the
# emulator for a telephone (install.sh --handheld) is told no screen and takes 1080x1920:
# read its sizes, not its verdict.
#
# "live" is a stream that is still being made while it plays: ffmpeg writes it at the
# speed of a clock, five pieces of 2 s in its playlist, the oldest leaving as a new one
# comes. Its sender must read no length and a position that gains like any other.
#
# The emulator must run, with the app installed and started (install.sh --no-require-code:
# the sender of this trial does not pair by the code) and its ports redirected
# (forward.sh): this script starts and stops nothing but its own media servers (ports 8673
# and 8674) and the ffmpeg of "live". It refuses to play to an app that requires the code,
# which would turn every video away before it is played. It empties the log of the
# emulator before each video. Whoever runs it holds the bench's lock (see bench/matrix.sh).
#
# ADDRESS is this Mac's address as the emulator reaches it, where the media servers
# listen. NAME=URL adds a video of the web to the list, a public stream for instance,
# played after the local ones for --web-seconds (60) and expected to play. --seconds is
# how long each local video is left to play (20).
set -euo pipefail
source "$(dirname "$0")/env.sh"

MEDIA_HOST=""
MEDIA_PORT=8673
SECONDS_EACH=20
WEB_SECONDS=60
OUT=""
ONLY=""
EXTRA=()
while [ $# -gt 0 ]; do
    case "$1" in
        --media-host) MEDIA_HOST="$2"; shift 2 ;;
        --seconds) SECONDS_EACH="$2"; shift 2 ;;
        --web-seconds) WEB_SECONDS="$2"; shift 2 ;;
        --out) OUT="$2"; shift 2 ;;
        --only) ONLY="$2"; shift 2 ;;
        *=*) EXTRA+=("$1"); shift ;;
        *) echo "Unknown option $1" >&2; exit 2 ;;
    esac
done
[ -n "$MEDIA_HOST" ] || { echo "--media-host ADDRESS is needed" >&2; exit 2; }
[ -n "$(bench_emulator_pid)" ] || { echo "The bench emulator is not running." >&2; exit 1; }
FLAGS="$(receiver_flags 127.0.0.1 "$CONTROL_PORT")"
[ -n "$FLAGS" ] || { echo "The receiver at 127.0.0.1:$CONTROL_PORT does not answer GET /info:" \
    "start the app (install.sh --no-require-code) and redirect its ports (forward.sh)." >&2; exit 1; }
if flags_require_code "$FLAGS"; then
    echo "The app in the bench's emulator requires the code of every device it does not know" \
        "(flags $FLAGS), and the sender of this trial does not pair: every video would be" \
        "turned away. Start it again with no code required:" \
        "bench/emulator/install.sh --launch-only --no-require-code" >&2
    exit 1
fi
MEDIA="$RUN_DIR/player-media"
[ -s "$MEDIA/ladder/master.m3u8" ] && [ -s "$MEDIA/upright/master.m3u8" ] \
    && [ -s "$MEDIA/locked/enc.mp4" ] \
    || "$BENCH_DIR/player-media.sh" >/dev/null
OUT="${OUT:-$RUN_DIR/player-trial/$(date +%Y%m%d-%H%M%S)}"
mkdir -p "$OUT"

"$PYTHON" "$BENCH_DIR/media_server.py" "$MEDIA_HOST" "$MEDIA_PORT" "$MEDIA" \
    > "$OUT/media-server.log" 2>&1 &
SERVER=$!
PACED=""
LIVE=""
trap 'kill "$SERVER" $PACED $LIVE 2>/dev/null || true' EXIT
sleep 1
kill -0 "$SERVER" 2>/dev/null || { cat "$OUT/media-server.log" >&2; exit 1; }

BASE="http://$MEDIA_HOST:$MEDIA_PORT"
LIST=("fmp4=$BASE/fmp4/master.m3u8" "ladder=http://$MEDIA_HOST:$((MEDIA_PORT + 1))/ladder/master.m3u8"
    "upright=$BASE/upright/master.m3u8" "split=$BASE/split/master.m3u8" "tail=$BASE/tail.mp4" "odd=$BASE/odd.mp4"
    "live=$BASE/live/live.m3u8"
    "aes128=$BASE/plain/aes128.m3u8" "locked-sample=$BASE/locked/sample.m3u8"
    "locked-master=$BASE/locked/master.m3u8" "locked-identity=$BASE/locked/identity.m3u8"
    "locked-file=$BASE/locked/enc.mp4")
LOCAL=${#LIST[@]}
[ ${#EXTRA[@]} -gt 0 ] && LIST+=("${EXTRA[@]}")

status=0
echo "| vidéo | verdict | chargée (ms) | première image (ms) | position lue | tailles | dit à l'émetteur | erreur |"
echo "|---|---|---|---|---|---|---|---|"
at=0
for entry in "${LIST[@]}"; do
    name="${entry%%=*}"
    url="${entry#*=}"
    at=$((at + 1))
    if [ -n "$ONLY" ] && ! echo ",$ONLY," | grep -q ",$name,"; then continue; fi
    seconds="$SECONDS_EACH"
    [ "$at" -gt "$LOCAL" ] && seconds="$WEB_SECONDS"
    if [ "$name" = ladder ]; then
        [ "$seconds" -lt 60 ] && seconds=60
        "$PYTHON" "$BENCH_DIR/paced_server.py" "$MEDIA_HOST" "$((MEDIA_PORT + 1))" "$MEDIA" \
            0-25:900 > "$OUT/paced-server.log" 2>&1 &
        PACED=$!
        sleep 1
    fi
    if [ "$name" = live ]; then
        [ "$seconds" -lt 30 ] && seconds=30
        rm -rf "$MEDIA/live"
        mkdir -p "$MEDIA/live"
        (cd "$MEDIA/live" && exec "$FFMPEG" -hide_banner -loglevel error -nostdin -y -re \
            -f lavfi -i "testsrc2=size=640x360:rate=30" \
            -f lavfi -i "sine=frequency=440:sample_rate=44100" \
            -c:v libx264 -preset veryfast -profile:v main -pix_fmt yuv420p -g 30 \
            -keyint_min 30 -sc_threshold 0 -b:v 600k -c:a aac -b:a 96k -ac 2 \
            -f hls -hls_time 2 -hls_list_size 5 -hls_flags delete_segments \
            -hls_segment_filename "piece-%05d.ts" live.m3u8) > "$OUT/live-ffmpeg.log" 2>&1 &
        LIVE=$!
        # A player is given a stream that has three pieces at least, as a viewer would be.
        for _ in $(seq 1 40); do
            pieces="$(grep -c '^#EXTINF' "$MEDIA/live/live.m3u8" 2>/dev/null || true)"
            [ "${pieces:-0}" -ge 3 ] && break
            sleep 0.5
        done
    fi
    bench_adb logcat -c
    "$BENCH_DIR/play.sh" play "$url" --for "$seconds" > "$OUT/$name.sender.log" 2>&1 || true
    sleep 1
    if [ "$name" = ladder ]; then kill "$PACED" 2>/dev/null || true; PACED=""; fi
    if [ "$name" = live ]; then kill "$LIVE" 2>/dev/null || true; LIVE=""; fi
    bench_adb logcat -d -v time -s "$LOG_TAG:*" > "$OUT/$name.receiver.log" 2>/dev/null || true
    "$PYTHON" - "$name" "$OUT/$name.sender.log" "$OUT/$name.receiver.log" <<'PY' || status=1
import re, sys
name, sender, receiver = sys.argv[1], open(sys.argv[2]).read(), open(sys.argv[3]).read()
one = lambda pattern: (re.search(pattern, receiver) or [None, ""])[1]
loaded = one(r"Player: loaded in (\d+) ms")
first = one(r"Player: first picture drawn (\d+) ms")
error = one(r"Player: .* cannot be played: (.*)")
sizes = []
for size in re.findall(r"Player: (?:.*, )?state=\w+ .* video=(\d+x\d+) ", receiver):
    if size != "0x0" and (not sizes or sizes[-1] != size):
        sizes.append(size)
events = re.findall(r"event: \w+ (\w+(?: \(\w+\))?)", sender)
told = []
for event in events:
    if not told or told[-1] != event:
        told.append(event)
# The readings that found the video playing: position, and the second each was taken at.
read = re.findall(r"t\+(\d+) s: position ([\d.]+) of ([\d.]+|null), rate ([\d.]+)", sender)
moving = [(int(at), float(position)) for at, position, length, rate in read if float(rate) > 0]
# The lengths its sender read while it played; none is told as 0 or as nothing.
lengths = sorted({0.0 if length == "null" else float(length)
                  for at, position, length, rate in read if float(rate) > 0})
# Over the second half: a stream on a slow network starts with waits that are no fault.
late = moving[len(moving) // 2:]
gain = None
if len(late) >= 2 and late[-1][0] > late[0][0]:
    gain = (late[-1][1] - late[0][1]) / (late[-1][0] - late[0][0])
position = "aucune lecture en mouvement" if not moving else "%.1f à %.1f s%s" % (
    moving[0][1], moving[-1][1], "" if gain is None else ", %.2f s par seconde" % gain)
if name == "live" and moving:
    position += ", durée lue " + ("aucune" if lengths == [0.0] else
                                  " / ".join("%.1f s" % length for length in lengths))
plays = bool(loaded and first and "playing" in events and gain is not None
             and 0.9 <= gain <= 1.1 and not error
             and (name != "ladder" or len(set(sizes)) >= 2)
             and (name != "upright" or ("720x1280" in sizes
                                        and all(int(size.split("x")[1]) <= 1280 for size in sizes)))
             and (name != "live" or lengths == [0.0]))
refused = bool(error) and any(e.startswith("stopped (error") for e in events) \
    and "playing" not in events
# What is under locked/ must be refused for what it is, not for having taken too long.
if name.startswith("locked") and "protected" not in error:
    refused = False
verdict = "plays" if plays else "refused" if refused else "FAULT"
print("| %s | %s | %s | %s | %s | %s | %s | %s |" % (
    name, verdict, loaded or "-", first or "-", position, ", ".join(sizes) or "-",
    ", ".join(told) or "-", error or "-"))
must_refuse = name.startswith("locked")
sys.exit(0 if verdict == ("refused" if must_refuse else "plays") else 1)
PY
done
echo
echo "Journaux : $OUT"
exit $status
