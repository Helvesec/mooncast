#!/usr/bin/env bash
# Usage: bench/emulator/player-media.sh [--again]
#
# Makes, under $BENCH_HOME/avd/run/player-media, the videos the player of the app is tried
# with: the forms a sender hands over by their address that a player must read, and one
# that it must refuse. ffmpeg writes files only; nothing is shown or played. What exists is
# kept; --again makes everything anew. Serve the directory with media_server.py and hand
# an address over with play.sh, or run player-trial.sh, which does both.
#
#   fmp4/master.m3u8    a live-stream playlist whose pieces are fragmented MP4, sound
#                       apart: what the public stream "bipbop adv fMP4" of Apple is
#   ladder/master.m3u8  a playlist of three qualities in MPEG-TS pieces of 2 s, sound in
#                       each: 416x234, 854x480 and 1280x720. The last is announced at
#                       40 Mbit/s, far above what it weighs: a player that has measured
#                       nothing yet starts lower, and moves up once it has seen how fast
#                       this network is. That is a change of quality while the video plays.
#   upright/master.m3u8 a playlist of three qualities held upright, as a video of X is:
#                       540x960, 720x1280 and 1080x1920, all announced far below what
#                       they weigh, so that the network bounds none. On the screen of the
#                       bench, 1920x1080, which does not turn, they are shown in 608x1080,
#                       which the second fills and the first does not: a player told so
#                       takes the second at the most, one that takes the screen as one
#                       that may turn takes the last (see PictureSizes in the app)
#   split/master.m3u8   a playlist in MPEG-TS pieces whose sound is a list of its own
#   tail.mp4            an MP4 whose index is at its end, as a camera writes it
#   odd.mp4             an MP4 described as 853x480: an odd width (see bench/matrix/assets.sh,
#                       which writes the same in 8 s; this one is 20 s)
#   locked/sample.m3u8  a playlist that names a key of protected content the way a film
#                       sold by an application does (SAMPLE-AES, key delivery), over
#                       pieces that are in clear: a player that passed over the key would
#                       play them. It must be refused, and its sender told.
#   locked/master.m3u8  a playlist of qualities that names such a key for the session
#   locked/identity.m3u8  SAMPLE-AES with a key given as a file: not the plain encryption
#                       of a stream either
#   locked/enc.mp4      an MP4 file, not in fragments, whose pictures and sound are
#                       encrypted the way protected content is ("cenc") and described so
#                       in its index. It must be refused at once, and its sender told.
#   plain/aes128.m3u8   the plain encryption of a stream, AES-128 with its key given as a
#                       file: protects nothing from whoever has the playlist, and plays
#   sound/master.m3u8   a playlist whose sound is in two lists of their own, "English"
#                       (a tone of 440 Hz), the default, and "Français" (880 Hz), over the
#                       test card without sound: the language of the sound a sender may
#                       choose
#   captions/master.m3u8  a playlist with three lists of subtitles (WebVTT), which say what
#                       they are and the second they are shown at: "English", the default
#                       of the stream; "Français"; and "Français (SDH)", written for the
#                       deaf and hard of hearing. The French ones have lines in two, a
#                       line too long for the screen, two lines at once, and one placed at
#                       the top left of the picture. With the caption setting of Android
#                       off, none is shown.
#   captions/forced.m3u8  the same with a fourth list, marked "forced", which says
#                       something from 4 s to 9 s of every 20: shown with the setting off
#   captions/upright.m3u8  a video held upright, 720x1280, with one list of subtitles in
#                       French whose every caption is written in two lines, of 47 and of
#                       40 characters: as wide as a line of a film, and wider than such
#                       a picture is on a television
#   captions/text.mp4   an MP4 with two tracks of text in the file itself, French and
#                       English
#   captions/cc.m3u8    a playlist whose pictures carry closed captions (CEA-608, first
#                       field), announced by the playlist as English: one every two
#                       seconds, "CC608 SECOND n", on the last row but one, and on the
#                       second row, eight columns in, when n divides by 6. No encoder
#                       here writes them: the pairs are put into the coded pictures as
#                       ATSC A/53 says, one a picture
#   captions/cc-unsaid.m3u8  the same pictures under a playlist that says nothing of them
#
# Every video is ffmpeg's test card "testsrc2", which moves all the time and draws a
# running clock, with a tone of 440 Hz; a key frame every second.
set -euo pipefail
source "$(dirname "$0")/env.sh"

MEDIA="$RUN_DIR/player-media"
if [ "${1:-}" = "--again" ]; then rm -rf "$MEDIA"; fi
mkdir -p "$MEDIA"/{fmp4,ladder,upright,split,locked,plain,sound,captions}
ff() { "$FFMPEG" -hide_banner -loglevel error -nostdin -y "$@"; }
card() { echo "testsrc2=size=$1:rate=30"; }
TONE="sine=frequency=440:sample_rate=44100"
H264="-c:v libx264 -profile:v main -pix_fmt yuv420p -g 30 -keyint_min 30 -sc_threshold 0"
AAC="-c:a aac -b:a 96k -ac 2"

if [ ! -s "$MEDIA/fmp4/master.m3u8" ]; then
    # shellcheck disable=SC2086
    (cd "$MEDIA/fmp4" && ff -f lavfi -i "$(card 1280x720)" -f lavfi -i "$TONE" -t 60 \
        $H264 -crf 26 $AAC -map 0:v -map 1:a \
        -f hls -hls_time 4 -hls_playlist_type vod -hls_segment_type fmp4 \
        -hls_flags independent_segments -hls_fmp4_init_filename "init-%v.mp4" \
        -var_stream_map "a:0,agroup:sound,name:sound v:0,agroup:sound,name:pictures" \
        -master_pl_name master.m3u8 -hls_segment_filename "%v-%03d.m4s" "%v.m3u8")
fi
if [ ! -s "$MEDIA/ladder/master.m3u8" ]; then
    # shellcheck disable=SC2086
    (cd "$MEDIA/ladder" && ff -f lavfi -i "$(card 1280x720)" -f lavfi -i "$TONE" -t 90 \
        -filter_complex "[0:v]split=3[a][b][c];[a]scale=416:234[low];[b]scale=854:480[mid]" \
        -map "[low]" -map 1:a -map "[mid]" -map 1:a -map "[c]" -map 1:a \
        $H264 -b:v:0 300k -maxrate:v:0 330k -bufsize:v:0 600k \
        -b:v:1 1200k -maxrate:v:1 1320k -bufsize:v:1 2400k \
        -b:v:2 3000k -maxrate:v:2 3300k -bufsize:v:2 6000k $AAC \
        -f hls -hls_time 2 -hls_playlist_type vod -hls_flags independent_segments \
        -var_stream_map "v:0,a:0,name:low v:1,a:1,name:mid v:2,a:2,name:high" \
        -master_pl_name master.m3u8 -hls_segment_filename "%v-%03d.ts" "%v.m3u8")
    # The top quality announced far above its weight: see the head of this script.
    "$PYTHON" - "$MEDIA/ladder/master.m3u8" <<'PY'
import re, sys
lines = open(sys.argv[1]).read().split("\n")
for at, line in enumerate(lines):
    if line.startswith("#EXT-X-STREAM-INF") and at + 1 < len(lines) and lines[at + 1] == "high.m3u8":
        lines[at] = re.sub(r"BANDWIDTH=\d+", "BANDWIDTH=40000000", line)
        break
else:
    sys.exit("the top quality was not found in the list of qualities")
open(sys.argv[1], "w").write("\n".join(lines))
PY
fi
if [ ! -s "$MEDIA/upright/master.m3u8" ]; then
    # shellcheck disable=SC2086
    (cd "$MEDIA/upright" && ff -f lavfi -i "$(card 1080x1920)" -f lavfi -i "$TONE" -t 30 \
        -filter_complex "[0:v]split=3[a][b][c];[a]scale=540:960[low];[b]scale=720:1280[mid]" \
        -map "[low]" -map 1:a -map "[mid]" -map 1:a -map "[c]" -map 1:a \
        $H264 -b:v:0 400k -b:v:1 700k -b:v:2 1200k $AAC \
        -f hls -hls_time 2 -hls_playlist_type vod -hls_flags independent_segments \
        -var_stream_map "v:0,a:0,name:low v:1,a:1,name:mid v:2,a:2,name:high" \
        -master_pl_name master.m3u8 -hls_segment_filename "%v-%03d.ts" "%v.m3u8")
    # Every quality announced as light, the larger as the heavier: the network is no
    # reason to take a smaller one, and the largest a player may take is the one it takes.
    "$PYTHON" - "$MEDIA/upright/master.m3u8" <<'PY'
import re, sys
text = open(sys.argv[1]).read()
for name, bandwidth in (("low", 200000), ("mid", 250000), ("high", 300000)):
    text, found = re.subn(r"BANDWIDTH=\d+,AVERAGE-BANDWIDTH=\d+(,[^\n]*\n)%s\.m3u8" % name,
                          r"BANDWIDTH=%d,AVERAGE-BANDWIDTH=%d\g<1>%s.m3u8"
                          % (bandwidth, bandwidth, name), text)
    if found != 1:
        sys.exit("the quality %s was not found in the list of qualities" % name)
open(sys.argv[1], "w").write(text)
PY
fi
if [ ! -s "$MEDIA/split/master.m3u8" ]; then
    # shellcheck disable=SC2086
    (cd "$MEDIA/split" && ff -f lavfi -i "$(card 1280x720)" -f lavfi -i "$TONE" -t 60 \
        $H264 -crf 26 $AAC -map 0:v -map 1:a \
        -f hls -hls_time 4 -hls_playlist_type vod -hls_flags independent_segments \
        -var_stream_map "a:0,agroup:sound,name:sound v:0,agroup:sound,name:pictures" \
        -master_pl_name master.m3u8 -hls_segment_filename "%v-%03d.ts" "%v.m3u8")
fi
if [ ! -s "$MEDIA/tail.mp4" ]; then
    # shellcheck disable=SC2086
    ff -f lavfi -i "$(card 1280x720)" -f lavfi -i "$TONE" -t 45 $H264 -crf 26 $AAC \
        -f mp4 "$MEDIA/tail.mp4"
fi
if [ ! -s "$MEDIA/odd.mp4" ]; then
    # shellcheck disable=SC2086
    ff -f lavfi -i "$(card 854x480)" -f lavfi -i "$TONE" -t 20 $H264 -crf 26 $AAC \
        -movflags +faststart -f mp4 "$MEDIA/even.mp4"
    # No encoder here writes an odd width; the file describes its stream of 854 as 853 in
    # the two places an MP4 gives the width, as the video an iPhone handed over did.
    "$PYTHON" - "$MEDIA/even.mp4" "$MEDIA/odd.mp4" <<'PY'
import struct, sys
data = bytearray(open(sys.argv[1], "rb").read())
header = struct.pack(">II", 854 << 16, 480 << 16)
at = data.find(header, data.find(b"tkhd"))
assert data.count(header) == 1 and at > 0, "track header of 854x480 not found"
data[at:at + 4] = struct.pack(">I", 853 << 16)
entry = data.find(b"avc1", data.find(b"stsd"))
assert entry > 0 and data[entry + 28:entry + 32] == struct.pack(">HH", 854, 480), \
    "sample description of 854x480 not found"
data[entry + 28:entry + 30] = struct.pack(">H", 853)
open(sys.argv[2], "wb").write(data)
PY
    rm -f "$MEDIA/even.mp4"
fi
if [ ! -s "$MEDIA/locked/sample.m3u8" ]; then
    # Pieces in clear, so that a player which passes over the key plays them.
    # shellcheck disable=SC2086
    (cd "$MEDIA/locked" && ff -f lavfi -i "$(card 1280x720)" -f lavfi -i "$TONE" -t 20 \
        $H264 -crf 26 $AAC -f hls -hls_time 4 -hls_playlist_type vod \
        -hls_segment_filename "clear-%03d.ts" clear.m3u8)
    key() { # the list in clear with a key line in front of its first piece
        awk -v key="$1" '/^#EXTINF/ && !done { print key; done = 1 } { print }' \
            "$MEDIA/locked/clear.m3u8"
    }
    key '#EXT-X-KEY:METHOD=SAMPLE-AES,URI="skd://bench-key-1",KEYFORMAT="com.apple.streamingkeydelivery",KEYFORMATVERSIONS="1"' \
        > "$MEDIA/locked/sample.m3u8"
    key '#EXT-X-KEY:METHOD=SAMPLE-AES,URI="identity.key",IV=0x00000000000000000000000000000001' \
        > "$MEDIA/locked/identity.m3u8"
    head -c 16 /dev/zero > "$MEDIA/locked/identity.key"
    printf '%s\n' '#EXTM3U' '#EXT-X-VERSION:6' \
        '#EXT-X-SESSION-KEY:METHOD=SAMPLE-AES,URI="skd://bench-key-1",KEYFORMAT="com.apple.streamingkeydelivery",KEYFORMATVERSIONS="1"' \
        '#EXT-X-STREAM-INF:BANDWIDTH=1500000,RESOLUTION=1280x720,CODECS="avc1.4d401f,mp4a.40.2"' \
        'clear.m3u8' > "$MEDIA/locked/master.m3u8"
fi
if [ ! -s "$MEDIA/locked/enc.mp4" ]; then
    # shellcheck disable=SC2086
    ff -f lavfi -i "$(card 1280x720)" -f lavfi -i "$TONE" -t 10 $H264 -crf 26 $AAC \
        -encryption_scheme cenc-aes-ctr -encryption_key 00112233445566778899aabbccddeeff \
        -encryption_kid a7e61c373e219033c21091fa607bf3b8 -f mp4 "$MEDIA/locked/enc.mp4"
fi
if [ ! -s "$MEDIA/plain/aes128.m3u8" ]; then
    printf '0123456789abcdef' > "$MEDIA/plain/stream.key"
    printf '%s\n' "stream.key" "$MEDIA/plain/stream.key" "00000000000000000000000000000001" \
        > "$MEDIA/plain/keyinfo.txt"
    # shellcheck disable=SC2086
    (cd "$MEDIA/plain" && ff -f lavfi -i "$(card 1280x720)" -f lavfi -i "$TONE" -t 20 \
        $H264 -crf 26 $AAC -f hls -hls_time 4 -hls_playlist_type vod \
        -hls_key_info_file keyinfo.txt -hls_segment_filename "aes-%03d.ts" aes128.m3u8)
    rm -f "$MEDIA/plain/keyinfo.txt"
fi
if [ ! -s "$MEDIA/sound/master.m3u8" ]; then
    # shellcheck disable=SC2086
    (cd "$MEDIA/sound" && ff -f lavfi -i "$(card 1280x720)" -t 60 $H264 -crf 26 -an \
        -f hls -hls_time 4 -hls_playlist_type vod -hls_segment_filename "video-%03d.ts" \
        video.m3u8)
    for language in en:440 fr:880; do
        # shellcheck disable=SC2086
        (cd "$MEDIA/sound" && ff -f lavfi \
            -i "sine=frequency=${language#*:}:sample_rate=44100" -t 60 -vn $AAC \
            -f hls -hls_time 4 -hls_playlist_type vod \
            -hls_segment_filename "${language%%:*}-%03d.ts" "${language%%:*}.m3u8")
    done
    printf '%s\n' '#EXTM3U' '#EXT-X-VERSION:4' \
        '#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="snd",NAME="English",LANGUAGE="en",DEFAULT=YES,AUTOSELECT=YES,URI="en.m3u8"' \
        '#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="snd",NAME="Français",LANGUAGE="fr",AUTOSELECT=YES,URI="fr.m3u8"' \
        '#EXT-X-STREAM-INF:BANDWIDTH=1500000,CODECS="avc1.4d401f,mp4a.40.2",RESOLUTION=1280x720,AUDIO="snd"' \
        'video.m3u8' > "$MEDIA/sound/master.m3u8"
fi
echo "$MEDIA/sound/master.m3u8 ($(wc -c < "$MEDIA/sound/master.m3u8" | tr -d ' ') bytes)"
if [ ! -s "$MEDIA/captions/forced.m3u8" ] || [ ! -s "$MEDIA/captions/text.mp4" ]; then
    # shellcheck disable=SC2086
    (cd "$MEDIA/captions" && ff -f lavfi -i "$(card 1280x720)" -f lavfi -i "$TONE" -t 60 \
        $H264 -crf 26 $AAC -f hls -hls_time 4 -hls_playlist_type vod \
        -hls_segment_filename "piece-%03d.ts" video.m3u8)
    # One file of subtitles for the whole video in each list. Its header ties its clock
    # to that of the pieces, whose first picture ffmpeg stamps 1.4 s (126000 ticks of
    # 1/90000 s); the copies for the MP4 file have no such header.
    "$PYTHON" - "$MEDIA/captions" <<'PY'
import sys
out = sys.argv[1]
stamp = lambda second: "00:%02d:%02d.000" % (second // 60, second % 60)
def cue(start, end, text, place=""):
    return "%s --> %s%s\n%s\n\n" % (stamp(start), stamp(end), place, text)
def english(second):
    return cue(second, second + 1, "English second %d" % second)
def french(second, sdh):
    said = "[musique] Malentendants seconde %d" % second if sdh else "Français seconde %d" % second
    if second % 10 == 3:
        said = "- Tu viens ? Seconde %d.\n- Non." % second
    if second % 10 == 6:
        said = ("Une réplique bien trop longue pour tenir sur une seule ligne de l'écran "
                "d'un téléviseur, même large, seconde %d, et qui est donc coupée entre "
                "deux mots" % second)
    cues = cue(second, second + 1, said)
    if second % 10 == 8:
        cues += cue(second, second + 1, "Une deuxième réplique en même temps")
    if second % 10 == 1:
        cues += cue(second, second + 1, "En haut à gauche",
                    " line:10% position:10% align:start")
    return cues
def forced(second):
    return cue(second, second + 1, "FORCÉ : panneau, seconde %d" % second) \
        if 4 <= second % 20 < 9 else ""
lists = {"en": english, "fr": lambda s: french(s, False), "fr-sdh": lambda s: french(s, True),
         "fr-forced": forced}
for name, write in lists.items():
    body = "".join(write(second) for second in range(60))
    open("%s/%s.vtt" % (out, name), "w", encoding="utf-8").write(
        "WEBVTT\nX-TIMESTAMP-MAP=MPEGTS:126000,LOCAL:00:00:00.000\n\n" + body)
    open("%s/%s-file.vtt" % (out, name), "w", encoding="utf-8").write("WEBVTT\n\n" + body)
    open("%s/%s.m3u8" % (out, name), "w").write(
        "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:60\n#EXT-X-MEDIA-SEQUENCE:0\n"
        "#EXT-X-PLAYLIST-TYPE:VOD\n#EXTINF:60.000,\n%s.vtt\n#EXT-X-ENDLIST\n" % name)
media = '#EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subs",AUTOSELECT=YES,'
sdh = ('CHARACTERISTICS="public.accessibility.transcribes-spoken-dialog,'
       'public.accessibility.describes-music-and-sound",')
lines = ["#EXTM3U", "#EXT-X-VERSION:4",
         media + 'NAME="English",LANGUAGE="en",DEFAULT=YES,URI="en.m3u8"',
         media + 'NAME="Français",LANGUAGE="fr",URI="fr.m3u8"',
         media + 'NAME="Français (SDH)",LANGUAGE="fr",' + sdh + 'URI="fr-sdh.m3u8"']
stream = ['#EXT-X-STREAM-INF:BANDWIDTH=1500000,CODECS="avc1.4d401f,mp4a.40.2",'
          'RESOLUTION=1280x720,SUBTITLES="subs",CLOSED-CAPTIONS=NONE', "video.m3u8", ""]
open(out + "/master.m3u8", "w", encoding="utf-8").write("\n".join(lines + stream))
lines.append(media + 'NAME="Français (forcés)",LANGUAGE="fr",FORCED=YES,URI="fr-forced.m3u8"')
open(out + "/forced.m3u8", "w", encoding="utf-8").write("\n".join(lines + stream))
PY
    # shellcheck disable=SC2086
    ff -f lavfi -i "$(card 1280x720)" -f lavfi -i "$TONE" -i "$MEDIA/captions/fr-file.vtt" \
        -i "$MEDIA/captions/en-file.vtt" -t 60 -map 0:v -map 1:a -map 2:s -map 3:s \
        $H264 -crf 26 $AAC -c:s mov_text -metadata:s:s:0 language=fra \
        -metadata:s:s:1 language=eng -movflags +faststart -f mp4 "$MEDIA/captions/text.mp4"
    rm -f "$MEDIA"/captions/*-file.vtt
fi
# Audio and captions together: exercise sender choices in both groups in one playback.
printf '%s\n' '#EXTM3U' '#EXT-X-VERSION:4' \
    '#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="snd",NAME="English",LANGUAGE="en",DEFAULT=YES,AUTOSELECT=YES,URI="en.m3u8"' \
    '#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="snd",NAME="Français",LANGUAGE="fr",AUTOSELECT=YES,URI="fr.m3u8"' \
    '#EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subs",NAME="English",LANGUAGE="en",AUTOSELECT=YES,URI="../captions/en.m3u8"' \
    '#EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subs",NAME="Français",LANGUAGE="fr",AUTOSELECT=YES,URI="../captions/fr.m3u8"' \
    '#EXT-X-STREAM-INF:BANDWIDTH=1500000,CODECS="avc1.4d401f,mp4a.40.2",RESOLUTION=1280x720,AUDIO="snd",SUBTITLES="subs"' \
    'video.m3u8' > "$MEDIA/sound/choices.m3u8"
# Align the three video qualities with the 60-second, four-second audio renditions.
"$PYTHON" "$BENCH_DIR/track_choices_media.py" "$MEDIA" "$FFMPEG"

if [ ! -s "$MEDIA/captions/upright.m3u8" ]; then
    # shellcheck disable=SC2086
    (cd "$MEDIA/captions" && ff -f lavfi -i "$(card 720x1280)" -f lavfi -i "$TONE" -t 30 \
        $H264 -crf 26 $AAC -f hls -hls_time 4 -hls_playlist_type vod \
        -hls_segment_filename "upright-%03d.ts" upright-video.m3u8)
    "$PYTHON" - "$MEDIA/captions" <<'PY'
import sys
out = sys.argv[1]
stamp = lambda second: "00:00:%02d.000" % second
body = "".join("%s --> %s\nElle a dit qu'elle viendrait à la seconde %02d et\n"
               "qu'il faudrait l'attendre devant la gare\n\n"
               % (stamp(second), stamp(second + 1), second) for second in range(30))
# The same clock as the other lists of subtitles: see above.
open(out + "/upright-fr.vtt", "w", encoding="utf-8").write(
    "WEBVTT\nX-TIMESTAMP-MAP=MPEGTS:126000,LOCAL:00:00:00.000\n\n" + body)
open(out + "/upright-fr.m3u8", "w").write(
    "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:30\n#EXT-X-MEDIA-SEQUENCE:0\n"
    "#EXT-X-PLAYLIST-TYPE:VOD\n#EXTINF:30.000,\nupright-fr.vtt\n#EXT-X-ENDLIST\n")
open(out + "/upright.m3u8", "w", encoding="utf-8").write("\n".join([
    "#EXTM3U", "#EXT-X-VERSION:4",
    '#EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subs",AUTOSELECT=YES,NAME="Français",'
    'LANGUAGE="fr",DEFAULT=YES,URI="upright-fr.m3u8"',
    '#EXT-X-STREAM-INF:BANDWIDTH=1500000,CODECS="avc1.4d401f,mp4a.40.2",'
    'RESOLUTION=720x1280,SUBTITLES="subs",CLOSED-CAPTIONS=NONE', "upright-video.m3u8", ""]))
PY
fi
if [ ! -s "$MEDIA/captions/cc.m3u8" ]; then
    # Pictures without any that is coded from a later one, so that they are stored in
    # the order they are shown, and a mark before each (an access unit delimiter).
    # shellcheck disable=SC2086
    ff -f lavfi -i "$(card 1280x720)" -t 60 $H264 -bf 0 -aud 1 -crf 26 -f h264 \
        "$MEDIA/captions/bare.h264"
    "$PYTHON" - "$MEDIA/captions/bare.h264" "$MEDIA/captions/cc.h264" <<'PY'
import sys
source, target = sys.argv[1], sys.argv[2]
FRAMES_A_SECOND = 30

def parity(byte):
    """The byte with its eighth bit set so that it has an odd number of ones."""
    return byte | (0 if bin(byte).count("1") % 2 else 0x80)

def caption(row_code, text):
    """The pairs that load a caption out of sight on one row and then show it."""
    pairs = [(0x14, 0x20)] * 2 + [(0x14, 0x2E)] * 2 + [row_code] * 2  # RCL, ENM, the row
    text += " " * (len(text) % 2)
    pairs += [(ord(text[at]), ord(text[at + 1])) for at in range(0, len(text), 2)]
    return pairs + [(0x14, 0x2F)] * 2  # EOC: what was loaded is shown

pairs = {}
for second in range(0, 60, 2):
    top = second % 6 == 0
    said = caption((0x11, 0x74) if top else (0x14, 0x40),
                   ("UP " if top else "") + "CC608 SECOND %d" % second)
    for at, pair in enumerate(said):
        pairs[second * FRAMES_A_SECOND + at] = pair

def sei(pair):
    """A unit of user data that carries one pair of the first field, as A/53 says."""
    data = bytes([0xB5, 0x00, 0x31]) + b"GA94" + bytes([0x03, 0xC2, 0xFF,
        0xFC, parity(pair[0]), parity(pair[1]), 0xFD, 0x80, 0x80, 0xFF])
    body = bytes([0x04, len(data)]) + data + b"\x80"
    out = bytearray([0, 0, 0, 1, 0x06])
    zeros = 0
    for byte in body:  # no three bytes of a unit may read as the start of the next
        if zeros >= 2 and byte <= 3:
            out.append(3)
            zeros = 0
        out.append(byte)
        zeros = zeros + 1 if byte == 0 else 0
    return bytes(out)

stream = open(source, "rb").read()
starts = []
at = stream.find(b"\x00\x00\x01")
while at >= 0:
    starts.append(at)
    at = stream.find(b"\x00\x00\x01", at + 3)
out = bytearray()
frame = -1
waits = False  # a picture has begun and its first slice has not come yet
for index, start in enumerate(starts):
    end = starts[index + 1] if index + 1 < len(starts) else len(stream)
    if index + 1 < len(starts) and stream[end - 1] == 0:
        end -= 1  # a start of four bytes owns the zero before it
    begin = start - 1 if start > 0 and stream[start - 1] == 0 else start
    kind = stream[start + 3] & 0x1F
    if kind == 9:
        frame += 1
        waits = True
    elif kind in (1, 5) and waits:
        out += sei(pairs.get(frame, (0x00, 0x00)))
        waits = False
    out += stream[begin:end]
assert frame + 1 == 60 * FRAMES_A_SECOND, "%d pictures found" % (frame + 1)
open(target, "wb").write(out)
PY
    (cd "$MEDIA/captions" && ff -framerate 30 -i cc.h264 -f lavfi -i "$TONE" -t 60 \
        -c:v copy $AAC -f hls -hls_time 4 -hls_playlist_type vod \
        -hls_segment_filename "cc-%03d.ts" cc-video.m3u8)
    rm -f "$MEDIA/captions/bare.h264" "$MEDIA/captions/cc.h264"
    CC_STREAM='#EXT-X-STREAM-INF:BANDWIDTH=1500000,CODECS="avc1.4d401f,mp4a.40.2",RESOLUTION=1280x720'
    printf '%s\n' '#EXTM3U' '#EXT-X-VERSION:4' \
        '#EXT-X-MEDIA:TYPE=CLOSED-CAPTIONS,GROUP-ID="cc",NAME="English",LANGUAGE="en",INSTREAM-ID="CC1"' \
        "$CC_STREAM"',CLOSED-CAPTIONS="cc"' 'cc-video.m3u8' > "$MEDIA/captions/cc.m3u8"
    printf '%s\n' '#EXTM3U' '#EXT-X-VERSION:4' "$CC_STREAM" 'cc-video.m3u8' \
        > "$MEDIA/captions/cc-unsaid.m3u8"
fi
for file in fmp4/master.m3u8 ladder/master.m3u8 upright/master.m3u8 split/master.m3u8 tail.mp4 odd.mp4 \
        locked/sample.m3u8 locked/master.m3u8 locked/identity.m3u8 plain/aes128.m3u8 \
        captions/master.m3u8 captions/forced.m3u8 captions/upright.m3u8 captions/text.mp4 \
        captions/cc.m3u8; do
    echo "$MEDIA/$file ($(wc -c < "$MEDIA/$file" | tr -d ' ') bytes)"
done
