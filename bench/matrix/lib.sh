# Helpers of the test matrix. Sourced by bench/matrix.sh, never run.
#
# A scenario works in its own directory, $SC, and leaves there what judge.py reads:
# meta.txt, receiver.log, sender-NAME.log and sender-NAME.exit, shots.tsv and
# audio-flinger.txt. It also leaves receiver.live, what a follower of the log caught
# while it played, and its screenshots.
#
# Every adb command names its device with -s ($SERIAL); none writes to the device: the
# receiver's log is read from an instant on (never cleared), screenshots and the state of
# the mixer are read out.

PYTHON=/opt/homebrew/bin/python3
FFMPEG=/opt/homebrew/bin/ffmpeg
FFPROBE=/opt/homebrew/bin/ffprobe

madb() { "$ADB" -s "$SERIAL" "$@"; }

# One line of meta.txt.
meta() { printf '%s=%s\n' "$1" "$2" >> "$SC/meta.txt"; }

# The 1 min load average of this Mac.
mac_load() { sysctl -n vm.loadavg | awk '{print $2}'; }

# True when PID still runs a command that holds WORD: a PID is only ever signalled after
# this check, since it may have been given to another process.
runs() { # pid word
    ps -p "$1" -o command= 2>/dev/null | grep -q -- "$2"
}

# ---- The directory of a run ----------------------------------------------------------------

# True when DIRECTORY may take the files of a run: it is empty, or an earlier run of the
# matrix left it (its order.txt lists scenarios of the matrix and nothing else).
is_run_directory() {
    local line
    [ -d "$1" ] || return 1
    [ -z "$(ls -A "$1")" ] && return 0
    [ -f "$1/order.txt" ] || return 1
    while IFS= read -r line; do
        [ -z "$line" ] || echo "$SCENARIOS" | grep -q "^$line|" || return 1
    done < "$1/order.txt"
    return 0
}

# ---- The bench's emulator ------------------------------------------------------------------

# True when the emulator already redirects this Mac's control port to the receiver.
redirections_present() {
    madb emu redir list 2>/dev/null | tr -d '\r' | grep -q "tcp:$CONTROL_PORT  *=> "
}

# ---- The device and its address ------------------------------------------------------------

# The IPv4 addresses the device says it has, on one line, the loopback one left out. A
# reading: nothing is written to the device.
device_addresses() {
    madb shell ip -o -4 addr show 2>/dev/null | tr -d '\r' \
        | sed -n 's/.* inet \([0-9.]*\)\/.*/\1/p' | grep -v '^127\.' | paste -sd' ' -
}

# True when the senders, playing against HOST, play against the adb device SERIAL, whose
# own ADDRESSES are given. An emulator is behind this Mac's loopback interface, where its
# redirections listen; any other device is at one of the addresses it says it has.
host_is_of_device() { # serial host addresses
    local address
    case "$1" in
        emulator-*) [ "$2" = 127.0.0.1 ]; return ;;
    esac
    for address in $3; do
        [ "$2" = "$address" ] && return 0
    done
    return 1
}

# ---- Test senders -----------------------------------------------------------------------

# Starts a test sender of the harness in the background: NAME, then its class and arguments.
send_bg() {
    local name="$1"
    shift
    "$JAVA_HOME/bin/java" -cp "$DIST/*" "tv.mooncast.receiver.harness.$1" "${@:2}" \
        > "$SC/sender-$name.log" 2>&1 &
    echo $! > "$SC/sender-$name.pid"
}

# Waits for a sender started by send_bg, SECONDS at most (90), and writes its status. One
# that has not finished by then is stopped, and has no status: the judge says so.
send_wait() {
    local name="$1" limit="${2:-90}" pid deadline
    pid="$(cat "$SC/sender-$name.pid")"
    deadline=$((SECONDS + limit))
    while kill -0 "$pid" 2>/dev/null; do
        if [ $SECONDS -ge $deadline ]; then
            kill "$pid" 2>/dev/null
            wait "$pid" 2>/dev/null
            echo "stopped after $limit s" > "$SC/sender-$name.exit"
            return 1
        fi
        sleep 0.2
    done
    wait "$pid"
    echo $? > "$SC/sender-$name.exit"
}

send_fg() {
    send_bg "$@"
    send_wait "$1"
}

# Stops the senders of the scenario that still run: one that waits for a receiver that will
# not answer must not send into the next scenario.
stop_senders() {
    local file pid
    for file in "$SC"/sender-*.pid; do
        [ -f "$file" ] || continue
        pid="$(cat "$file")"
        if runs "$pid" "tv.mooncast.receiver.harness"; then kill "$pid" 2>/dev/null; fi
    done
}

# ---- The receiver's log -------------------------------------------------------------------

# Starts following what the receiver logs from now on, into $SC/receiver.live: what
# wait_log looks at while the scenario plays.
log_begin() {
    if [ "$MODE" = jvm ]; then
        LOG_SINCE="$(wc -c < "$HARNESS_LOG" | tr -d ' ')"
        tail -c "+$((LOG_SINCE + 1))" -f "$HARNESS_LOG" > "$SC/receiver.live" 2>/dev/null &
    else
        LOG_SINCE="$(madb shell "date '+%m-%d %H:%M:%S.000'" | tr -d '\r')"
        meta log_since "$LOG_SINCE"
        # adb itself, not the function: the PID kept must be the one that reads the log.
        "$ADB" -s "$SERIAL" logcat -v time -T "$LOG_SINCE" "$LOG_TAG:V" '*:S' \
            > "$SC/receiver.live" 2>/dev/null &
    fi
    LOG_PID=$!
}

# Stops following, and writes $SC/receiver.log, what the judge reads: everything the
# receiver logged since log_begin, read again in one piece. The follower is not trusted
# for that: measured on the emulator, it now and then starts a fraction of a second into
# the scenario and misses the lines before ("Session opened" among them), which a
# reading made afterwards has.
log_end() {
    [ -n "${LOG_PID:-}" ] || return 0
    kill "$LOG_PID" 2>/dev/null
    wait "$LOG_PID" 2>/dev/null
    LOG_PID=""
    if [ "$MODE" = jvm ]; then
        tail -c "+$((LOG_SINCE + 1))" "$HARNESS_LOG" > "$SC/receiver.log"
    else
        madb logcat -d -v time -T "$LOG_SINCE" "$LOG_TAG:V" '*:S' > "$SC/receiver.log" \
            2>/dev/null
    fi
}

# True when the receiver has logged COUNT lines (1) that match PATTERN since log_begin,
# by a reading of the whole log.
logged() { # pattern [count]
    local found
    if [ "$MODE" = jvm ]; then
        found="$(tail -c "+$((LOG_SINCE + 1))" "$HARNESS_LOG" | grep -cE -- "$1")"
    else
        found="$(madb logcat -d -v time -T "$LOG_SINCE" "$LOG_TAG:V" '*:S' 2>/dev/null \
            | grep -cE -- "$1")"
    fi
    [ "${found:-0}" -ge "${2:-1}" ]
}

# Waits until the receiver has logged COUNT lines (1) that match PATTERN, SECONDS at most
# (15). A wait that runs out is written down, and fails the scenario. The follower is
# looked at five times a second; once a second the whole log is read as well, for the
# lines the follower missed.
wait_log() { # pattern [seconds [count]]
    local pattern="$1" limit="${2:-15}" count="${3:-1}" deadline found turn=0
    deadline=$((SECONDS + limit))
    while [ $SECONDS -le $deadline ]; do
        found="$(grep -cE -- "$pattern" "$SC/receiver.live" 2>/dev/null)"
        [ "${found:-0}" -ge "$count" ] && return 0
        turn=$((turn + 1))
        if [ $((turn % 5)) = 0 ] && logged "$pattern" "$count"; then return 0; fi
        sleep 0.2
    done
    echo "$pattern" | tr ',' ' ' >> "$SC/timeouts.txt"
    return 1
}

# Writes $SC/audio-flinger.txt, the state of the device's mixer, which holds the power of
# what it mixed second by second (see sound_level.py). A reading: nothing is written to
# the device. Nothing to read on the JVM, which plays nothing.
mixer_state() {
    [ "$MODE" = jvm ] && return 0
    madb shell dumpsys media.audio_flinger > "$SC/audio-flinger.txt" 2>/dev/null
}

# ---- Screenshots --------------------------------------------------------------------------

# Takes a screenshot of the device into $SC/shot-NAME.png and writes its line of shots.tsv:
# name, size, digest, and the box "w:h:x:y" of everything that is not black, which with a
# picture on screen is the frame the picture was given. Nothing to shoot on the JVM.
shot() {
    [ "$MODE" = jvm ] && return 0
    local out="$SC/shot-$1.png" box size
    madb exec-out screencap -p > "$out"
    box="$("$FFMPEG" -hide_banner -nostdin -loop 1 -i "$out" -frames:v 3 \
        -vf "cropdetect=limit=24:round=2:reset=0" -f null - 2>&1 \
        | sed -n 's/.*crop=\([0-9:]*\).*/\1/p' | tail -n 1)"
    size="$("$FFPROBE" -v error -select_streams v:0 -show_entries stream=width,height \
        -of csv=p=0:s=x "$out" 2>/dev/null)"
    printf '%s\t%s\t%s\t%s\n' "$1" "${size:-0x0}" "$(md5 -q "$out")" "${box:-none}" \
        >> "$SC/shots.tsv"
}

# ---- The screen in front -------------------------------------------------------------------

# The activity in front on the device, as the system names it (package/class), or nothing
# when the system does not tell. A reading: nothing is written to the device.
front_activity() {
    [ "$MODE" = jvm ] && return 0
    madb shell dumpsys activity activities 2>/dev/null | tr -d '\r' \
        | sed -n 's/.*ResumedActivity[:=] *ActivityRecord{[^ ]* [^ ]* \([^ }]*\).*/\1/p' \
        | head -n 1
}

# ---- One scenario -------------------------------------------------------------------------

# Plays the scenario ID, written TITLE in the table, with FUNCTION, and judges it.
run_scenario() { # id title function
    SC="$OUT/$1"
    rm -rf "$SC"
    mkdir -p "$SC"
    echo "$1" >> "$OUT/order.txt"
    meta id "$1"
    meta title "$2"
    meta mode "$([ "$MODE" = jvm ] && echo jvm || echo app)"
    meta started "$(date +%H:%M:%S)"
    meta load_before "$(mac_load)"
    local began=$SECONDS
    log_begin
    # In a shell of its own: whatever a scenario does to the shell stays there.
    ( "$3" )
    stop_senders
    # The receiver writes the last lines of a session once it has closed.
    sleep 1.5
    log_end
    mixer_state
    if [ -f "$SC/timeouts.txt" ]; then
        meta timeouts "$(paste -sd, "$SC/timeouts.txt")"
    fi
    meta load_after "$(mac_load)"
    meta seconds "$((SECONDS - began))"
    local row
    row="$("$PYTHON" "$MATRIX_DIR/judge.py" judge "$SC" "$THRESHOLDS")"
    # A failure with the load under the limit: the average lags behind a machine that
    # got busy as the scenario started, so it is read once more a while later.
    if [ "$(cut -f3 "$SC/row.tsv" 2>/dev/null)" = fail ]; then
        sleep "$LOAD_RECHECK"
        meta load_later "$(mac_load)"
        row="$("$PYTHON" "$MATRIX_DIR/judge.py" judge "$SC" "$THRESHOLDS")"
    fi
    echo "$row"
}
