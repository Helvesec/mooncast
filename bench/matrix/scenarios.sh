# The scenarios of the test matrix. Sourced by bench/matrix.sh, never run.
#
# Each scenario is a function that plays the test senders of the harness against the
# receiver at $TARGET_HOST:$TARGET_PORT, takes its screenshots, and says in meta.txt what
# judge.py must find (see the kinds there). SCENARIOS lists them in the order of the table:
# identifier, function, title.
#
# The test sender plays a Mac that mirrors its screen: pictures stamped 100 ms ahead, sound
# due 160 ms after it is sent (measured with a Mac, NOTES-emu.md).
#
# The scenarios come in families, and MATRIX_FAMILY in the environment names the one that
# is played:
#
#   base     (when it names none) the scenarios listed below
#   formats  one scenario for each line of formats.conf: a video or a sound of one format
#            handed over by its address, judged played, refused cleanly, or a defect;
#            refused is a failure too for a format the list says every device plays
#   all      both
#
# as in "MATRIX_FAMILY=formats bench/matrix.sh"; --only and --list then work within it.

MAC_LEADS="--screen-lead-ms 100 --audio-lead-ms 160"

SCENARIOS="
mirror-16x9|sc_mirror_16x9|recopie 16:9 (1920x1080 à 60 i/s, son PCM)
mirror-32x9|sc_mirror_32x9|recopie 32:9 (1920x540 à 60 i/s, son PCM)
mirror-portrait|sc_mirror_portrait|recopie portrait (608x1080 à 60 i/s, son PCM)
mirror-turn|sc_mirror_turn|changement de format en cours de session (1920x884, 498x1080, 1920x884 ; session synthétique rejouée)
sound-pcm|sc_sound_pcm|son PCM (avec recopie 1280x720)
sound-alac|sc_sound_alac|son ALAC (avec recopie 1280x720)
sound-aac|sc_sound_aac|son AAC-ELD (session synthétique rejouée, avec recopie 1920x884)
sound-only|sc_sound_only|son seul (ALAC, comme un Mac qui joue sa musique)
loss-resend|sc_loss_resend|pertes de son, 1 trame sur 10, avec renvoi
loss-noresend|sc_loss_noresend|pertes de son, 1 trame sur 10, sans renvoi
reconnect|sc_reconnect|arrêt puis reconnexion, trois fois
takeover|sc_takeover|prise de main par un second émetteur
link-mp4|sc_link_mp4|vidéo par lien, MP4
link-hls|sc_link_hls|vidéo par lien, HLS
link-sound|sc_link_sound|fichier son par lien (MP3)
link-odd|sc_link_odd|vidéo par lien à largeur impaire (853x480) : image, ou erreur rendue à l'émetteur
photo|sc_photo|photo
chain|sc_chain|enchaînement recopie, vidéo par lien, recopie
"

FORMATS_CONF="$(dirname "${BASH_SOURCE[0]}")/formats.conf"
case "${MATRIX_FAMILY:-base}" in
    base) ;;
    formats) SCENARIOS="$(awk -F'|' '/^fmt-/ { print $1 "|sc_format|" $7 }' "$FORMATS_CONF")" ;;
    all) SCENARIOS="$SCENARIOS$(awk -F'|' '/^fmt-/ { print $1 "|sc_format|" $7 }' "$FORMATS_CONF")" ;;
    *)
        echo "No family of scenarios named $MATRIX_FAMILY: base, formats or all" >&2
        exit 3 ;;
esac
# For assets.sh, which makes the media of the family played.
export MATRIX_FAMILY="${MATRIX_FAMILY:-base}"

# One mirroring session of the test sender: CLIP, its SIZE, SECONDS, then more options.
mirror() {
    local clip="$1" size="$2" seconds="$3"
    shift 3
    meta kind mirror
    meta session M
    meta fps 60
    meta sizes "$size"
    meta shots "a:$size,b:$size"
    meta moving "a,b"
    send_bg main FakeSenderMain "$TARGET_HOST" "$TARGET_PORT" "$CLIPS/$clip" "$seconds" 60 \
        --name M $MAC_LEADS "$@"
    if wait_log "Screen format: $size" 20; then
        sleep 3
        shot a
        sleep 1.5
        shot b
    fi
    send_wait main $((seconds + 60))
}

sc_mirror_16x9() { meta audio PCM; mirror wide-1920x1080-60.h264 1920x1080 12; }
sc_mirror_32x9() { meta audio PCM; mirror ultra-1920x540-60.h264 1920x540 10; }
sc_mirror_portrait() { meta audio PCM; mirror tall-608x1080-60.h264 608x1080 10; }
sc_sound_pcm() { meta audio PCM; mirror hd-1280x720-60.h264 1280x720 10; }
sc_sound_alac() { meta audio ALAC; mirror hd-1280x720-60.h264 1280x720 10 --alac; }

sc_loss_resend() {
    meta audio PCM
    meta loss resend
    mirror hd-1280x720-60.h264 1280x720 12 --audio-drop-every 10
}

sc_loss_noresend() {
    meta audio PCM
    meta loss noresend
    mirror hd-1280x720-60.h264 1280x720 12 --audio-drop-every 10 --no-resend
}

# A phone turned over twice: lying down 6 s, upright 4 s, lying down 4 s.
sc_mirror_turn() {
    meta kind mirror
    meta session Turn
    meta fps 30
    meta sizes "1920x884,498x1080,1920x884"
    meta audio PCM
    meta shots "land1:1920x884,port:498x1080,land2:1920x884"
    send_bg main ReplaySenderMain "$TARGET_HOST" "$TARGET_PORT" "$ASSETS/turn" --name Turn
    if wait_log "Screen format: 1920x884" 20; then sleep 2; shot land1; fi
    if wait_log "Screen format: 498x1080" 20; then sleep 1.5; shot port; fi
    if wait_log "Screen format: 1920x884" 20 2; then sleep 1.5; shot land2; fi
    send_wait main 90
}

sc_sound_aac() {
    if [ ! -s "$ASSETS/eld/audio-frames.csv" ]; then
        meta skipped "l'encodeur de ce Mac n'a pas donné de trames AAC-ELD de 480 échantillons"
        return
    fi
    meta kind mirror
    meta session Eld
    meta fps 30
    meta sizes "1920x884"
    meta audio AAC_ELD
    meta shots "a:1920x884,b:1920x884"
    meta moving "a,b"
    send_bg main ReplaySenderMain "$TARGET_HOST" "$TARGET_PORT" "$ASSETS/eld" --name Eld
    if wait_log "Screen format: 1920x884" 20; then sleep 3; shot a; sleep 1.5; shot b; fi
    send_wait main 90
}

# As a Mac plays its music: Apple Lossless, due 1.74 s after it is sent, in bursts of 16
# frames, the first synchronisation a second late, and a FLUSH at the start, answered before
# the first frame leaves and naming it: it asks to discard nothing.
sc_sound_only() {
    meta kind mirror
    meta session S
    meta sizes ""
    meta audio ALAC
    send_fg main FakeSenderMain "$TARGET_HOST" "$TARGET_PORT" - 12 60 --name S --no-screen \
        --alac --audio-lead-ms 1740 --audio-burst 16 --audio-first-sync 125 --flush-after 0
}

sc_reconnect() {
    local n
    meta kind reconnect
    meta sessions "R1,R2,R3"
    meta fps 60
    meta sizes "1280x720"
    meta audio PCM
    [ "$MODE" = jvm ] || meta pid_before "$(madb shell pidof "$PACKAGE" | tr -d '\r')"
    for n in 1 2 3; do
        send_fg "R$n" FakeSenderMain "$TARGET_HOST" "$TARGET_PORT" \
            "$CLIPS/hd-1280x720-60.h264" 7 60 --name "R$n" $MAC_LEADS
        sleep 1
    done
    [ "$MODE" = jvm ] || meta pid_after "$(madb shell pidof "$PACKAGE" | tr -d '\r')"
}

# The first sender is five seconds into its session, pictures and sound, when the second
# opens its own.
sc_takeover() {
    meta kind takeover
    meta first First
    meta second Second
    meta fps 60
    meta sizes "1920x540"
    meta audio PCM
    meta shots "a:1920x540,b:1920x540"
    meta moving "a,b"
    send_bg first FakeSenderMain "$TARGET_HOST" "$TARGET_PORT" \
        "$CLIPS/hd-1280x720-60.h264" 40 60 --name First $MAC_LEADS
    wait_log "Screen format: 1280x720" 20
    sleep 5
    send_bg second FakeSenderMain "$TARGET_HOST" "$TARGET_PORT" \
        "$CLIPS/ultra-1920x540-60.h264" 9 60 --name Second $MAC_LEADS
    if wait_log "Screen format: 1920x540" 20; then sleep 3; shot a; sleep 1.5; shot b; fi
    send_wait second 70
    send_wait first 20
}

# A video or a sound handed over by its address: FILE of the media directory, what is
# expected of it (video, sound, any), its SIZE, how long it is left to play.
link() {
    local file="$1" expect="$2" size="$3" seconds="$4"
    meta kind link
    meta expect "$expect"
    meta size "$size"
    send_bg main PlaybackSenderMain "$TARGET_HOST" "$TARGET_PORT" play "$MEDIA_URL/$file" \
        --for "$seconds"
    if [ "$MODE" != jvm ] && [ "$expect" != sound ]; then
        # A video that may fail has no picture to wait for when it does.
        if wait_log "Player: first picture drawn|cannot be played" 20 \
                && logged "Player: first picture drawn"; then
            meta shots "a:$size,b:$size"
            meta moving "a,b"
            sleep 1.5
            shot a
            sleep 1.5
            shot b
        fi
    fi
    send_wait main $((seconds + 60))
}

not_on_jvm() {
    if [ "$MODE" = jvm ]; then
        meta skipped "le récepteur JVM n'a pas de lecteur : le lien est joué par l'appli seule"
        return 0
    fi
    return 1
}

sc_link_mp4() { link clip.mp4 video 1280x720 8; }
sc_link_hls() { not_on_jvm || link hls/clip.m3u8 video 1280x720 8; }
sc_link_sound() { not_on_jvm || link tone.mp3 sound 0x0 8; }
sc_link_odd() { not_on_jvm || link odd.mp4 any 853x480 6; }

# One format of the "formats" family: the line of formats.conf that the scenario is named
# after. Its sender hands the file over, waits for it to start for as long as the receiver
# may take to give it up (30 s to load), reads it playing for six seconds and stops it; a
# video the receiver gives up is left at once.
sc_format() {
    local id file content size handed expected title media through=""
    IFS='|' read -r id file content size handed expected title \
        <<< "$(grep "^$(basename "$SC")|" "$FORMATS_CONF")"
    not_on_jvm && return
    # What follows a "?" is asked for with the file and is no part of its name.
    media="$ASSETS/media/formats/${file%%\?*}"
    # A stream without an end is no file: the media server makes it from "vod.m3u8".
    [ "$(basename "$file")" = live.m3u8 ] && media="$(dirname "$media")/vod.m3u8"
    # Nor is a link that leads elsewhere: the media server answers it from its note.
    [ -s "$media.redirect" ] && media="$media.redirect"
    if [ "$file" != missing.mp4 ] && [ ! -s "$media" ]; then
        meta skipped "média non fabriqué sur cette machine (bench/matrix/formats.sh dit lequel et pourquoi)"
        return
    fi
    meta kind format
    meta content "$content"
    meta size "$size"
    meta handed "$handed"
    meta expected "$expected"
    case "$handed" in
        sender) through="--through-sender" ;;
        sender-all) through="--through-sender --segments-too" ;;
    esac
    # shellcheck disable=SC2086
    send_bg main PlaybackSenderMain "$TARGET_HOST" "$TARGET_PORT" play \
        "$MEDIA_URL/formats/$file" --for 6 --wait-start 45 $through
    # Whatever becomes of it shows in the log: its first picture, the words that say it is
    # a sound, or why it cannot be played.
    if wait_log "Player: first picture drawn|Player: a sound without pictures|cannot be played" 45 \
            && [ "$content" = video ] && logged "Player: first picture drawn"; then
        meta shots "a:$size,b:$size"
        meta moving "a,b"
        sleep 1.5
        shot a
        sleep 1.5
        shot b
    fi
    send_wait main 120
    # Played or not, it is over: the media screen must have closed.
    sleep 1
    meta front "$(front_activity)"
}

sc_photo() {
    meta kind photo
    # The size of the photo sent: its proportions say where it belongs on the screen.
    meta photo "$("$FFPROBE" -v error -select_streams v:0 -show_entries stream=width,height \
        -of csv=p=0:s=x "$ASSETS/media/photo.jpg" 2>/dev/null)"
    send_bg main PlaybackSenderMain "$TARGET_HOST" "$TARGET_PORT" photo \
        "$ASSETS/media/photo.jpg" --for 6
    if [ "$MODE" != jvm ] && wait_log "Photo: .* shown as" 15; then
        sleep 1.5
        shot photo
    fi
    send_wait main 60
}

# Mirroring for four seconds; a video by its address takes the screen; three seconds into
# the video another mirroring session takes it back.
sc_chain() {
    meta kind chain
    meta first ChainA
    meta last ChainC
    meta fps 60
    meta sizes "1920x540"
    meta audio PCM
    meta shots "c:1920x540"
    send_bg first FakeSenderMain "$TARGET_HOST" "$TARGET_PORT" \
        "$CLIPS/hd-1280x720-60.h264" 60 60 --name ChainA $MAC_LEADS
    wait_log "Screen format: 1280x720" 20
    sleep 4
    send_bg video PlaybackSenderMain "$TARGET_HOST" "$TARGET_PORT" play \
        "$MEDIA_URL/clip.mp4" --for 9
    if [ "$MODE" = jvm ]; then
        wait_log "Playback sink: play " 15
    else
        wait_log "Player: first picture drawn" 20
    fi
    sleep 3
    send_bg last FakeSenderMain "$TARGET_HOST" "$TARGET_PORT" \
        "$CLIPS/ultra-1920x540-60.h264" 8 60 --name ChainC $MAC_LEADS
    if wait_log "Screen format: 1920x540" 20; then sleep 3; shot c; fi
    send_wait last 70
    send_wait video 40
    send_wait first 20
}
