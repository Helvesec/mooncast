# The media server of a "play" scenario on the machine of the remote bench. Sourced after
# bench/emulator/env.sh, never run.
#
# It listens on the loopback of the machine only. The emulator reaches that loopback under
# the address 10.0.2.2, which is the address the receiver is given.

MEDIA_PORT="${BENCH_MEDIA_PORT:-8650}"
MEDIA_PID_FILE="$RUN_DIR/media-server.pid"

# The PID of the bench's media server if it is still that process, else nothing.
media_server_pid() {
    [ -f "$MEDIA_PID_FILE" ] || return 0
    local pid
    pid="$(cat "$MEDIA_PID_FILE")"
    [ -n "$pid" ] || return 0
    if ps -p "$pid" -o command= 2>/dev/null | grep -q -- "media_server.py 127.0.0.1 $MEDIA_PORT"; then
        echo "$pid"
    fi
}

media_server_start() { # log-file
    if [ -n "$(media_server_pid)" ]; then return 0; fi
    if lsof -nP -iTCP:"$MEDIA_PORT" -sTCP:LISTEN >/dev/null 2>&1; then
        echo "Port $MEDIA_PORT is taken by another process." >&2
        return 1
    fi
    nohup "$PYTHON" -u "$BENCH_DIR/media_server.py" 127.0.0.1 "$MEDIA_PORT" "$RUN_DIR/media" \
        > "$1" 2>&1 &
    echo $! > "$MEDIA_PID_FILE"
    sleep 1
    if [ -z "$(media_server_pid)" ]; then
        echo "The media server did not start; see $1" >&2
        return 1
    fi
}

media_server_stop() {
    local pid
    pid="$(media_server_pid)"
    if [ -n "$pid" ]; then
        kill "$pid"
        for _ in 1 2 3 4 5; do
            [ -z "$(media_server_pid)" ] && break
            sleep 1
        done
    fi
    rm -f "$MEDIA_PID_FILE"
}
