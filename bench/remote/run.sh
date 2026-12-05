#!/usr/bin/env bash
# Usage: BENCH_REMOTE_WHO=name bench/remote/run.sh NAME mirror CLIP SECONDS FPS [FakeSenderMain options]
#        BENCH_REMOTE_WHO=name bench/remote/run.sh NAME play FILE|URL [PlaybackSenderMain options]
#        BENCH_REMOTE_WHO=name bench/remote/run.sh NAME photo FILE [PlaybackSenderMain options]
#        BENCH_REMOTE_WHO=name bench/remote/run.sh NAME replay DIRECTORY [ReplaySenderMain options]
#        bench/remote/run.sh --resume [RESULTS]
#
# Plays one scenario of a test sender on the remote bench (sender, emulator and media
# server all on the loopback of that machine), prints its summary, and brings its log and
# its measures back to $BENCH_REMOTE_RESULTS/NAME-DATE-TIME on this Mac.
#
#   mirror  CLIP is wide (1920x1080 at 60), ultra (1920x540), hd (1280x720), or a file there
#   play    FILE is clip.mp4 or hls/clip.m3u8 (made there by bench/emulator/media.sh); a URL
#           is an address of that machine as its emulator names it (10.0.2.2, 127.0.0.1,
#           localhost): the remote bench fetches nothing from a network
#   photo   FILE is photo.jpg or turned.jpg (made there by bench/emulator/media.sh)
#   replay  DIRECTORY is a session recorded on this Mac; it is copied there first
#
# What each file of the results holds: see bench/remote/host/run.sh. Examples:
#
#   bench/remote/run.sh mirror-2min mirror wide 120 60 --screen-lead-ms 100 --audio-lead-ms 160
#   bench/remote/run.sh link-mp4 play clip.mp4 --for 20
#
# The scenario plays there on its own: the connection only waits for it. One that drops is
# made again, six times at most, ten seconds apart ($BENCH_REMOTE_RETRIES); if the machine
# still cannot be reached, or if this script itself was stopped, the scenario goes on to
# its end there, and
#
#   bench/remote/run.sh --resume
#
# waits for it if it still plays, prints its summary and brings its results back: those of
# the last scenario started, or of RESULTS (a name as NAME-DATE-TIME). It starts nothing,
# needs neither the lock nor a name, and may be run as often as needed. A second scenario
# is refused there while one plays.
#
# Every measure carries the load of that machine when it was taken, and the summary ends
# with whether the measures can be read ("reading:"): the emulator there draws with a
# processor other people use, and above the load limit of the machine its figures are not
# the receiver's. This is the only way a session is played on the remote bench, since the
# load is read only while a scenario plays.
#
# The exit status is the sender's; 4 when the sender ended well but the machine was loaded
# past its limit; 255 whenever the machine could not be reached, be it to start the
# scenario, to wait for it or to bring its results back, whatever the scenario gave: the
# results are still there, and --resume gives them with the status of the scenario. A copy
# cut short leaves nothing under $BENCH_REMOTE_RESULTS that could be read as results.
set -uo pipefail
source "$(dirname "$0")/env.sh"
source "$REMOTE_DIR/host/address.sh"

# Waits for the end of a scenario there, prints its summary, brings its results back.
follow() { # [results there]
    local tries=0 status results
    LOG="$(mktemp -t bench-remote-run.XXXXXX)"
    while true; do
        remote_reading bench/remote/host/run.sh --follow "$@" | tee "$LOG"
        status="${PIPESTATUS[0]}"
        # 255 is ssh's own for a connection that failed, unless the scenario said its last.
        if [ "$status" != 255 ] || grep -q '^RESULTS ' "$LOG"; then break; fi
        tries=$((tries + 1))
        if [ "$tries" -gt "${BENCH_REMOTE_RETRIES:-6}" ]; then
            echo "$BENCH_REMOTE_ROUTE cannot be reached. The scenario goes on there:" \
                "bench/remote/run.sh --resume brings its results back." >&2
            rm -f "$LOG"
            return 255
        fi
        echo "The connection to $BENCH_REMOTE_ROUTE dropped; the scenario goes on there." \
            "Waiting for it again ($tries)." >&2
        sleep "${BENCH_REMOTE_RETRY_SECONDS:-10}"
    done
    results="$(sed -n 's/^RESULTS //p' "$LOG" | tail -n 1)"
    rm -f "$LOG"
    if [ -n "$results" ] && ! bring_back "$results"; then
        echo "The results were not brought back (the scenario ended there with status $status):" \
            "bench/remote/run.sh --resume $(basename "$results")" >&2
        return 255
    fi
    return "$status"
}

# Copies the results of a scenario to this Mac: into a directory of its own first, so that
# a copy cut short leaves nothing that could be read as results.
bring_back() { # results there
    local name incoming
    name="$(basename "$1")"
    incoming="$BENCH_REMOTE_RESULTS/.incoming-$name.$$"
    mkdir -p "$incoming" || return 1
    if remote_fetch "$1" "$incoming/" && mkdir -p "$BENCH_REMOTE_RESULTS/$name" \
            && cp -R "$incoming/$name/." "$BENCH_REMOTE_RESULTS/$name/"; then
        rm -rf "$incoming"
        echo "Brought back: $BENCH_REMOTE_RESULTS/$name"
    else
        rm -rf "$incoming"
        return 1
    fi
}

if [ "${1:-}" = "--resume" ]; then
    shift
    case "${1:-}" in */* | *[!A-Za-z0-9._-]*) echo "RESULTS is a name as NAME-DATE-TIME." >&2; exit 2 ;; esac
    follow "$@"
    exit $?
fi
if [ $# -lt 3 ]; then
    sed -n '2,46p' "$0" >&2
    exit 2
fi
who="$(remote_who)" || exit 2
NAME="$1"
KIND="$2"
shift 2
if [ "$KIND" = play ]; then
    case "$1" in
        http://* | https://*)
            if ! bench_url_stays "$1"; then
                echo "$1 is not an address of $BENCH_REMOTE_ROUTE itself (10.0.2.2, 127.0.0.1," \
                    "localhost): the remote bench fetches nothing from a network." >&2
                exit 2
            fi
            ;;
    esac
fi
if [ "$KIND" = replay ]; then
    RECORDING="$1"
    shift
    if [ ! -d "$RECORDING" ]; then
        echo "No recorded session at $RECORDING" >&2
        exit 1
    fi
    there="$BENCH_REMOTE_RUN/recordings/$(basename "$RECORDING")"
    remote_ssh "$(remote_lock_check "$who") mkdir -p $(remote_quote "$there")" || exit $?
    rsync -a -e "ssh ${REMOTE_SSH_OPTIONS[*]}" "$RECORDING/" "$BENCH_REMOTE_ROUTE:$there/" || exit $?
    set -- "$there" "$@"
fi

started="$(remote_bench bench/remote/host/run.sh --detach "$NAME" "$KIND" "$@")"
status=$?
if [ "$status" != 0 ]; then
    [ -n "$started" ] && echo "$started"
    if [ "$status" = 255 ]; then
        echo "$BENCH_REMOTE_ROUTE could not be reached. If the scenario started all the same," \
            "bench/remote/run.sh --resume brings its results back." >&2
    fi
    exit "$status"
fi
there="$(echo "$started" | sed -n 's/^STARTED //p' | tail -n 1)"
if [ -z "$there" ]; then
    echo "$started"
    echo "The scenario did not start." >&2
    exit 1
fi
follow "$there"
