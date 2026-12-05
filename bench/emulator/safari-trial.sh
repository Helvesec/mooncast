#!/usr/bin/env bash
# Usage: bench/emulator/safari-trial.sh up LAN_ADDRESS
#        bench/emulator/safari-trial.sh down
#
# Puts the receiver in the emulator where the Safari of this Mac finds it and can hand a
# video over to it, and takes all of that down again.
#
# "up" needs the emulator started (start.sh) and the app installed (install.sh
# --no-require-code: a Mac was not seen yet with the code required, and without that option
# Safari asks for the code on the emulator's screen). It then
#   1. redirects the receiver's ports to this Mac (forward.sh),
#   2. relays them on LAN_ADDRESS, this Mac's address on the local network (relay.sh),
#   3. serves the media of media.sh at http://LAN_ADDRESS:8642/ (media_server.py),
#   4. has another host announce the receiver: macOS ignores a receiver announced from the
#      Mac itself. The host is the SSH route $ANNOUNCE_ROUTE, which must hold
#      announce-remote.sh and announce-unsolicited.py (bench/mac) in $ANNOUNCE_DIR; both
#      are given in the environment.
# and prints the two pages to open in Safari. In each, the video plays without sound;
# safari-handoff.sh opens one and picks "MoonCast" in the AirPlay menu of its video, or do
# it by hand. With "?still" after its address the page leaves the video alone; without, it
# pauses, resumes and moves the video by itself once it plays on the receiver. What the
# video does on both sides is in "logcat.sh --player" and in the log of the media server.
#
# The PIDs of the relay and of the media server are written under $BENCH_HOME/avd/run;
# "down" stops those two processes, after checking what each runs, and the announcement.
set -euo pipefail
source "$(dirname "$0")/env.sh"

MEDIA_PORT=8642
MEDIA="$RUN_DIR/media"

# The host that announces the receiver, or stop.
announcer() {
    : "${ANNOUNCE_ROUTE:?Set ANNOUNCE_ROUTE to the ssh alias of the host that announces}"
    : "${ANNOUNCE_DIR:?Set ANNOUNCE_DIR to the directory of announce-remote.sh on that host}"
}

stop_recorded() { # pid-file what-its-command-contains
    [ -f "$1" ] || return 0
    local pid
    pid="$(cat "$1")"
    if [ -n "$pid" ] && ps -p "$pid" -o command= 2>/dev/null | grep -q -- "$2"; then
        kill "$pid"
        echo "Stopped $2 (PID $pid)"
    fi
    rm -f "$1"
}

case "${1:-}" in
    up)
        ADDRESS="${2:?Give the address of this Mac on the local network}"
        announcer
        if [ -z "$(bench_emulator_pid)" ]; then
            echo "The bench emulator is not running." >&2
            exit 1
        fi
        [ -f "$MEDIA/clip.mp4" ] || "$BENCH_DIR/media.sh" > /dev/null
        "$BENCH_DIR/forward.sh" > /dev/null
        stop_recorded "$RUN_DIR/trial-relay.pid" lan_relay.py
        stop_recorded "$RUN_DIR/trial-media.pid" media_server.py
        nohup "$PYTHON" "$BENCH_DIR/lan_relay.py" "$ADDRESS" \
            > "$RUN_DIR/trial-relay.log" 2>&1 &
        echo $! > "$RUN_DIR/trial-relay.pid"
        nohup "$PYTHON" "$BENCH_DIR/media_server.py" "$ADDRESS" "$MEDIA_PORT" \
            "$MEDIA" > "$RUN_DIR/trial-media.log" 2>&1 &
        echo $! > "$RUN_DIR/trial-media.pid"
        sleep 1
        "$PYTHON" "$BENCH_DIR/announce-lines.py" 127.0.0.1 "$CONTROL_PORT" \
            > "$RUN_DIR/announce.tsv"
        scp -q -o BatchMode=yes "$RUN_DIR/announce.tsv" "$ANNOUNCE_ROUTE:$ANNOUNCE_DIR/announce.tsv"
        ssh -o BatchMode=yes "$ANNOUNCE_ROUTE" \
            "bash $ANNOUNCE_DIR/announce-remote.sh start mooncast-emu.local $ADDRESS"
        echo "Relay: PID $(cat "$RUN_DIR/trial-relay.pid"), log $RUN_DIR/trial-relay.log"
        echo "Media: PID $(cat "$RUN_DIR/trial-media.pid"), log $RUN_DIR/trial-media.log"
        echo "Hand one over with bench/emulator/safari-handoff.sh, or by hand in Safari:"
        echo "  http://$ADDRESS:$MEDIA_PORT/mp4.html"
        echo "  http://$ADDRESS:$MEDIA_PORT/hls.html"
        ;;
    down)
        stop_recorded "$RUN_DIR/trial-relay.pid" lan_relay.py
        stop_recorded "$RUN_DIR/trial-media.pid" media_server.py
        announcer
        ssh -o BatchMode=yes "$ANNOUNCE_ROUTE" "bash $ANNOUNCE_DIR/announce-remote.sh stop" || true
        ;;
    *)
        sed -n '2,23p' "$0"
        exit 2
        ;;
esac
