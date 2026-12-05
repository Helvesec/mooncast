#!/usr/bin/env bash
# Usage: bench/matrix/formats.sh [--again] [DIRECTORY]
#
# Makes the media of the "formats" family of the matrix (bench/matrix/formats.conf lists
# them and says what is expected of each), under DIRECTORY
# ($BENCH_HOME/avd/run/matrix/assets/media/formats by default, outside the repository).
# ffmpeg writes files only: nothing is shown or played. What is already there is kept;
# --again removes DIRECTORY first and makes everything anew.
#
# Everything is synthetic. The pictures are ffmpeg's test card "testsrc2": it moves all
# the time and draws a running clock and a picture counter, so two screenshots taken at
# different instants differ. The sound is the tone every test sender of the bench plays, a
# 440 Hz sine of amplitude 6000 on both channels, so that the power the device's mixer
# gives out for it is the one sound_level.py knows. Each file lasts 12 s, with a key
# frame every second.
#
#   Containers, each with H.264 Main 1280x720 at 30 pictures a second and AAC-LC:
#     main.mp4 (index first), main.mov, main.m4v, moov-end.mp4 (index last),
#     frag.mp4 (fragmented: no index of the whole file)
#   Live-stream playlists of that video, 2 s segments:
#     hls-ts/index.m3u8          MPEG-TS segments
#     hls-fmp4/index.m3u8        fragmented MP4 segments and their header (EXT-X-MAP)
#     hls-audio/master.m3u8      the sound in a playlist of its own (EXT-X-MEDIA)
#     hls-aes/index.m3u8         AES-128, the key given as it is (key.bin)
#     hls-vtt/master.m3u8        with WebVTT subtitles (EXT-X-MEDIA TYPE=SUBTITLES)
#     hls-range/index.m3u8       one file, the segments as byte ranges (EXT-X-BYTERANGE)
#     hls-live/vod.m3u8          40 s at 640x360, which media_server.py gives out as a
#                                stream without an end under hls-live/live.m3u8
#     hls-plain/stream           the playlist of hls-ts under a name without ".m3u8"
#     hls-upper/INDEX.M3U8       the same under a name in capitals
#     hls-go/play, hls-go/index.m3u8
#                                two links that lead to the playlist of hls-ts: no
#                                files, but a note each (NAME.redirect) from which
#                                media_server.py answers "elsewhere" (302) for NAME
#   Pictures, each in an MP4 with AAC-LC:
#     baseline.mp4, high.mp4     H.264 Baseline and High, 1280x720
#     1080p60.mp4                H.264 High, 1920x1080 at 60 pictures a second
#     2160p30.mp4                H.264 High, 3840x2160
#     hevc.mp4                   HEVC Main (hvc1), 1920x1080
#     hevc10.mp4                 HEVC Main 10 (hvc1, 10 bits), 1920x1080
#     odd.mp4                    described as 853x480, an odd width (see below)
#     sar.mp4                    720x576 with pixels 64:45: shown as 1024x576
#     turned.mp4                 1280x720 with the note that turns it a quarter: 720x1280
#   Sounds alone:
#     aac.m4a, heaac.m4a, alac.m4a, tone.mp3, tone.aac (ADTS), tone.wav, tone.aiff,
#     tone.flac, ac3-only.mp4 (AC-3 in an MP4)
#   The main video with a sound that is not AAC:
#     ac3.mp4 (AC-3), eac3.mp4 (E-AC-3)
#   A MOV file with a track of a coding the readers of files do not know:
#     ima4.mov (the pictures of the main video, the tone coded "ima4", IMA ADPCM),
#     mjpeg.mov (the same pictures coded "jpeg", Motion JPEG, with the AAC-LC sound)
#   What is no medium, under the name of one:
#     garbage.mp4 (300 000 bytes drawn at random), page.mp4 (a page of HTML, as a
#     server gives in place of a video it no longer has)
#
# A file that cannot be made here (an encoder this ffmpeg lacks) is left out with a line
# that says so, and its scenario is "non joué".
set -uo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
source "$HERE/../emulator/env.sh"

AGAIN=0
if [ "${1:-}" = "--again" ]; then AGAIN=1; shift; fi
OUT="${1:-$RUN_DIR/matrix/assets/media/formats}"
if [ "$AGAIN" = 1 ]; then
    # Only a directory this script made: it holds the mark written below.
    if [ -e "$OUT" ] && [ ! -f "$OUT/.formats" ]; then
        echo "$OUT was not made by this script: not removed" >&2
        exit 2
    fi
    rm -rf "$OUT"
fi
mkdir -p "$OUT" || exit 2
: > "$OUT/.formats"
SECONDS_LONG=12
MISSING=0

ff() { "$FFMPEG" -hide_banner -loglevel error -nostdin -y "$@"; }

# The inputs: the test card at SIZE and RATE, and the tone at RATE hertz.
card() { echo "testsrc2=size=$1:rate=$2"; }
tone() { echo "aevalsrc=0.18311*sin(2*PI*440*t)|0.18311*sin(2*PI*440*t):s=$1:c=stereo"; }

X264=(-c:v libx264 -preset veryfast -pix_fmt yuv420p -sc_threshold 0 -crf 26)
AAC=(-c:a aac -b:a 128k)

# Runs the command that makes FILE unless it is there; the command writes FILE.part.EXT,
# which takes the name only when it is whole.
make() { # file command...
    local file="$OUT/$1"
    shift
    [ -s "$file" ] && return 0
    mkdir -p "$(dirname "$file")"
    local part
    part="$(dirname "$file")/part-$(basename "$file")"
    if "$@" "$part" && [ -s "$part" ]; then
        mv "$part" "$file"
        echo "Made $file ($(wc -c < "$file" | tr -d ' ') bytes)"
    else
        rm -f "$part"
        echo "Not made: $file (this ffmpeg cannot write it); its scenario will not run" >&2
        MISSING=$((MISSING + 1))
        return 1
    fi
}

# A video of the test card with the tone: name, size, rate, then the options of the
# pictures and of the sound, the muxer last.
video() { # file size rate options...
    local file="$1" size="$2" rate="$3"
    shift 3
    make "$file" ff -f lavfi -i "$(card "$size" "$rate")" -f lavfi -i "$(tone 44100)" \
        -t "$SECONDS_LONG" -g "$rate" -keyint_min "$rate" "$@"
}

sound() { # file options...
    local file="$1"
    shift
    make "$file" ff -f lavfi -i "$(tone 44100)" -t "$SECONDS_LONG" "$@"
}

# ---- Containers ---------------------------------------------------------------------------
video main.mp4 1280x720 30 "${X264[@]}" -profile:v main "${AAC[@]}" -movflags +faststart -f mp4
MAIN="$OUT/main.mp4"
copy() { # file options...
    local file="$1"
    shift
    make "$file" ff -i "$MAIN" -c copy "$@"
}
copy main.mov -f mov
copy main.m4v -f ipod
copy moov-end.mp4 -f mp4
copy frag.mp4 -movflags +frag_keyframe+empty_moov+default_base_moof -f mp4

# ---- Live-stream playlists ------------------------------------------------------------------
# ffmpeg names the segments in the playlist as it is told to write them: it works in the
# directory of the playlist, so that every name in it is relative.
hls() { # directory playlist input options...
    local directory="$OUT/$1" playlist="$2" input="$3"
    shift 3
    [ -s "$directory/$playlist" ] && return 0
    rm -rf "$directory"
    mkdir -p "$directory"
    if (cd "$directory" && ff -i "$input" -c copy -f hls -hls_time 2 \
            -hls_playlist_type vod "$@") && [ -s "$directory/$playlist" ]; then
        echo "Made $directory/$playlist ($(ls "$directory" | wc -l | tr -d ' ') files)"
    else
        rm -rf "$directory"
        echo "Not made: $directory/$playlist; its scenario will not run" >&2
        MISSING=$((MISSING + 1))
        return 1
    fi
}
hls hls-ts index.m3u8 "$MAIN" -hls_segment_filename "seg-%03d.ts" index.m3u8
hls hls-fmp4 index.m3u8 "$MAIN" -hls_segment_type fmp4 -hls_fmp4_init_filename init.mp4 \
    -hls_segment_filename "seg-%03d.m4s" index.m3u8
hls hls-audio master.m3u8 "$MAIN" -map 0:v -map 0:a \
    -var_stream_map "v:0,agroup:snd,name:video a:0,agroup:snd,name:sound,language:en,default:yes" \
    -master_pl_name master.m3u8 -hls_segment_filename "%v-%03d.ts" "%v.m3u8"
hls hls-range index.m3u8 "$MAIN" -hls_flags single_file index.m3u8
if [ ! -s "$OUT/hls-aes/index.m3u8" ]; then
    # The key is written out, as the playlist of such a stream gives it to whoever asks:
    # sixteen bytes that protect nothing. The first line of the note is the name the
    # playlist gives the key, the second where ffmpeg reads it, the third the IV.
    KEYS="$(mktemp -d "${TMPDIR:-/tmp}/formats-key.XXXXXX")"
    "$PYTHON" -c 'import sys; open(sys.argv[1], "wb").write(bytes(range(16, 32)))' "$KEYS/key.bin"
    printf 'key.bin\n%s\n%s\n' "$KEYS/key.bin" 000102030405060708090a0b0c0d0e0f > "$KEYS/key.info"
    if hls hls-aes index.m3u8 "$MAIN" -hls_key_info_file "$KEYS/key.info" \
            -hls_segment_filename "seg-%03d.ts" index.m3u8; then
        cp "$KEYS/key.bin" "$OUT/hls-aes/key.bin"
    fi
    rm -rf "$KEYS"
fi
if [ ! -s "$OUT/hls-vtt/master.m3u8" ]; then
    if hls hls-vtt video.m3u8 "$MAIN" -hls_segment_filename "seg-%03d.ts" video.m3u8; then
        # The subtitles: one file for the whole video, a line each second. Its header ties
        # its clock to that of the segments, whose first picture ffmpeg stamps 1.4 s
        # (126000 ticks of 1/90000 s).
        {
            printf 'WEBVTT\nX-TIMESTAMP-MAP=MPEGTS:126000,LOCAL:00:00:00.000\n\n'
            for second in $(seq 0 $((SECONDS_LONG - 1))); do
                printf '00:00:%02d.000 --> 00:00:%02d.000\nsecond %d\n\n' \
                    "$second" $((second + 1)) "$second"
            done
        } > "$OUT/hls-vtt/subs.vtt"
        printf '%s\n' '#EXTM3U' '#EXT-X-VERSION:3' "#EXT-X-TARGETDURATION:$SECONDS_LONG" \
            '#EXT-X-MEDIA-SEQUENCE:0' '#EXT-X-PLAYLIST-TYPE:VOD' \
            "#EXTINF:$SECONDS_LONG.000," 'subs.vtt' '#EXT-X-ENDLIST' > "$OUT/hls-vtt/subs.m3u8"
        printf '%s\n' '#EXTM3U' '#EXT-X-VERSION:3' \
            '#EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subs",NAME="English",LANGUAGE="en",DEFAULT=YES,AUTOSELECT=YES,URI="subs.m3u8"' \
            '#EXT-X-STREAM-INF:BANDWIDTH=1500000,CODECS="avc1.4d401f,mp4a.40.2",RESOLUTION=1280x720,SUBTITLES="subs"' \
            'video.m3u8' > "$OUT/hls-vtt/master.m3u8"
    fi
fi
if [ ! -s "$OUT/hls-plain/stream" ] && [ -s "$OUT/hls-ts/index.m3u8" ]; then
    # The playlist of hls-ts under an address that does not say what it is.
    mkdir -p "$OUT/hls-plain"
    sed 's|^seg-|../hls-ts/seg-|' "$OUT/hls-ts/index.m3u8" > "$OUT/hls-plain/stream"
fi
if [ ! -s "$OUT/hls-upper/INDEX.M3U8" ] && [ -s "$OUT/hls-ts/index.m3u8" ]; then
    # And under a name that says what it is in capitals, as some servers write it.
    mkdir -p "$OUT/hls-upper"
    sed 's|^seg-|../hls-ts/seg-|' "$OUT/hls-ts/index.m3u8" > "$OUT/hls-upper/INDEX.M3U8"
fi
if [ -s "$OUT/hls-ts/index.m3u8" ]; then
    # Two links that lead to the playlist of hls-ts, as the address of a video kept on
    # another server does: one that does not say it is a playlist, one that does.
    mkdir -p "$OUT/hls-go"
    for link in play index.m3u8; do
        [ -s "$OUT/hls-go/$link.redirect" ] \
            || echo '../hls-ts/index.m3u8' > "$OUT/hls-go/$link.redirect"
    done
fi
if [ ! -s "$OUT/hls-live/vod.m3u8" ]; then
    SECONDS_LONG=40 video live-source.mp4 640x360 30 "${X264[@]}" -profile:v main "${AAC[@]}" \
        -movflags +faststart -f mp4 \
        && hls hls-live vod.m3u8 "$OUT/live-source.mp4" -hls_segment_filename "seg-%03d.ts" vod.m3u8
    rm -f "$OUT/live-source.mp4"
fi

# ---- Pictures -----------------------------------------------------------------------------
video baseline.mp4 1280x720 30 "${X264[@]}" -profile:v baseline "${AAC[@]}" -movflags +faststart -f mp4
video high.mp4 1280x720 30 "${X264[@]}" -profile:v high "${AAC[@]}" -movflags +faststart -f mp4
video 1080p60.mp4 1920x1080 60 "${X264[@]}" -profile:v high "${AAC[@]}" -movflags +faststart -f mp4
video 2160p30.mp4 3840x2160 30 "${X264[@]}" -profile:v high "${AAC[@]}" -movflags +faststart -f mp4
video hevc.mp4 1920x1080 30 -c:v libx265 -preset veryfast -pix_fmt yuv420p -tag:v hvc1 \
    -x265-params "log-level=error:keyint=30:min-keyint=30:scenecut=0" -crf 28 \
    "${AAC[@]}" -movflags +faststart -f mp4
video hevc10.mp4 1920x1080 30 -c:v libx265 -preset veryfast -pix_fmt yuv420p10le -tag:v hvc1 \
    -x265-params "log-level=error:keyint=30:min-keyint=30:scenecut=0" -crf 28 \
    "${AAC[@]}" -movflags +faststart -f mp4
video sar.mp4 720x576 25 -vf setsar=64/45 "${X264[@]}" -profile:v main "${AAC[@]}" \
    -movflags +faststart -f mp4
if [ ! -s "$OUT/turned.mp4" ] && [ -s "$MAIN" ]; then
    # The pictures of main.mp4 as they are, with the note a phone held upright writes:
    # the player is to turn them a quarter. -display_rotation is read with the input.
    make turned.mp4 ff -display_rotation:v:0 -90 -i "$MAIN" -c copy -movflags +faststart -f mp4
fi
if [ ! -s "$OUT/odd.mp4" ]; then
    # No encoder writes an odd width (colour is stored at half the width). The video an
    # iPhone handed over with one said so in its container only: the stream is 854 wide
    # and the file describes it as 853. This writes the same: the two places of the MP4
    # that give the width, the track header and the sample description, are set to 853.
    if video even.mp4 854x480 25 "${X264[@]}" -profile:v main "${AAC[@]}" -movflags +faststart -f mp4; then
        "$PYTHON" - "$OUT/even.mp4" "$OUT/odd.mp4" <<'PY'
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
        echo "Made $OUT/odd.mp4"
    fi
    rm -f "$OUT/even.mp4"
fi

# ---- Sounds -------------------------------------------------------------------------------
sound aac.m4a "${AAC[@]}" -f ipod
# High-efficiency AAC: the encoder of a Mac (AudioToolbox) through ffmpeg; no other
# encoder of it is on the machines of the bench.
sound heaac.m4a -c:a aac_at -profile:a 4 -b:a 64k -f ipod
sound alac.m4a -c:a alac -f ipod
# The MP3 encoder writes what it is given at 0.95 of its amplitude at this rate (0.45 dB
# under; it does not at 320k): the tone is given to it that much louder, so that the file
# holds it at the power of every other.
sound tone.mp3 -af volume=1/0.95 -c:a libmp3lame -b:a 128k -f mp3
sound tone.aac "${AAC[@]}" -f adts
sound tone.wav -c:a pcm_s16le -f wav
sound tone.aiff -c:a pcm_s16be -f aiff
sound tone.flac -c:a flac -f flac
make ac3-only.mp4 ff -f lavfi -i "$(tone 48000)" -t "$SECONDS_LONG" -c:a ac3 -b:a 192k -f mp4
if [ -s "$MAIN" ]; then
    make ac3.mp4 ff -i "$MAIN" -f lavfi -i "$(tone 48000)" -t "$SECONDS_LONG" -map 0:v -map 1:a \
        -c:v copy -c:a ac3 -b:a 192k -movflags +faststart -f mp4
    make eac3.mp4 ff -i "$MAIN" -f lavfi -i "$(tone 48000)" -t "$SECONDS_LONG" -map 0:v -map 1:a \
        -c:v copy -c:a eac3 -b:a 192k -movflags +faststart -f mp4
    # A track the readers of files do not know: they read the file without it, and say
    # nothing of it.
    make ima4.mov ff -i "$MAIN" -c:v copy -c:a adpcm_ima_qt -f mov
    make mjpeg.mov ff -i "$MAIN" -c:v mjpeg -q:v 8 -c:a copy -f mov
fi

# ---- What is no medium ----------------------------------------------------------------------
# missing.mp4 is the one name of formats.conf that is never made: its address answers 404.
if [ ! -s "$OUT/garbage.mp4" ]; then
    "$PYTHON" -c 'import random, sys
random.seed(20261115)
open(sys.argv[1], "wb").write(bytes(random.getrandbits(8) for _ in range(300000)))' "$OUT/garbage.mp4"
fi
if [ ! -s "$OUT/page.mp4" ]; then
    printf '%s\n' '<!doctype html>' '<html><head><title>Not available</title></head>' \
        '<body><h1>This video is not available</h1></body></html>' > "$OUT/page.mp4"
fi

echo "Formats in $OUT$([ "$MISSING" -gt 0 ] && echo " ($MISSING not made)")"
