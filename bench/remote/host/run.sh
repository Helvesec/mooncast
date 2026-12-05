#!/usr/bin/env bash
# Usage, on the machine of the remote bench (run there by bench/remote/run.sh):
#   bench/remote/host/run.sh [--detach] NAME mirror CLIP SECONDS FPS [FakeSenderMain options]
#   bench/remote/host/run.sh [--detach] NAME play FILE|URL [PlaybackSenderMain options]
#   bench/remote/host/run.sh [--detach] NAME photo FILE [PlaybackSenderMain options]
#   bench/remote/host/run.sh [--detach] NAME replay DIRECTORY [ReplaySenderMain options]
#   bench/remote/host/run.sh --follow [RESULTS]
#
# Plays one scenario of a test sender to the app in the bench's emulator, from the loopback
# of the machine, and keeps what it gave under $RUN_DIR/results/NAME-DATE-TIME:
#
#   sender.log     what the sender printed
#   receiver.log   every line the receiver logged during the scenario
#   measures.log   its measurement lines only ("video received=…", "Player: …"), each
#                  followed by "| host_load=N": the load of the machine (1 min average)
#                  at the instant the receiver wrote the line
#   samples.log    before, every 30 s and after: the app (threads, memory, open files), the
#                  load of the machine, the processor time the emulator took since the last
#                  sample (in percent of one core; "before" is 3 s at rest) and the load
#                  inside the emulator
#   load.log       the load of the machine, a reading a second ("seconds load")
#   meta.txt       the readings the verdict is made of: load_before, load_after, load_later
#   media.log      the requests the media server got ("play" of a FILE)
#   summary.txt    the scenario, the commit, the machine, the sender's exit status, the
#                  samples, the last measurement line, the loads and whether the measures
#                  can be read
#   run.log        what the scenario printed: the summary, or why it stopped
#   status         the exit status, written last: the scenario is over once it is there
#
# mirror  CLIP is a file, or wide, ultra, hd (bench/emulator/clips.sh).
# play    FILE is a path under $RUN_DIR/media (clip.mp4, hls/clip.m3u8: bench/emulator/media.sh),
#         served for the length of the scenario on the loopback and handed over under the
#         address the emulator has for it (10.0.2.2); a URL is handed over as it is, and
#         is an address of this machine too (address.sh): nothing is fetched from a network.
# photo   FILE is a path under $RUN_DIR/media (photo.jpg, turned.jpg), sent whole.
# replay  DIRECTORY is a recorded session on this machine.
#
# A scenario whose sender does not pair (no --identity, no --pair-code) is refused when the
# app requires the code of every device it does not know: its sender would be turned away,
# and the summary would speak of the sender instead of the receiver it was played to.
#
# The scenario plays in a process of its own, detached from this one: whoever started it
# may go, it plays to its end. One plays at a time; a second is refused while it does.
# Without --detach this script waits for its end, prints its summary and exits with its
# status. With --detach it prints "STARTED directory" and exits as soon as the scenario
# plays. --follow waits for the end of the scenario that plays, or takes the last one that
# played (or the one of RESULTS, a directory or its name), and prints and exits the same
# way: it starts nothing, and may be run again as often as needed.
#
# The measures are the receiver's only on a calm machine (see load.py). The load is read
# before the scenario, every second while it plays, after it and, unless a reading was
# above the limit already, once more a while later; above the limit of the machine
# (BENCH_LOAD_LIMIT) the summary says the measures cannot be read.
#
# Exit status: the sender's; 4 when the sender ended well on a machine loaded past the
# limit; 1 when the scenario could not be played. The last line printed is
# "RESULTS directory".
set -uo pipefail
HOST_DIR="$(cd "$(dirname "$0")" && pwd)"
BENCH="$(cd "$HOST_DIR/../../emulator" && pwd)"
source "$BENCH/env.sh"
source "$HOST_DIR/media-server.sh"
source "$HOST_DIR/scenario.sh"
source "$HOST_DIR/address.sh"
DIST="$REPO_DIR/harness/build/install/harness/lib"
MEDIA_FILE=""

# Sets SENDER, SCENARIO and, for a file to serve, MEDIA_FILE from "KIND arguments".
scenario_of() {
    local kind="$1" clip target
    shift
    case "$kind" in
        mirror)
            clip="$1"
            shift
            case "$clip" in
                wide) clip="$RUN_DIR/clips/wide-1920x1080-60.h264" ;;
                ultra) clip="$RUN_DIR/clips/ultra-1920x540-60.h264" ;;
                hd) clip="$RUN_DIR/clips/hd-1280x720-60.h264" ;;
            esac
            SENDER=(tv.mooncast.receiver.harness.FakeSenderMain 127.0.0.1 "$CONTROL_PORT" "$clip" "$@")
            SCENARIO="mirror $clip $*"
            ;;
        play)
            target="$1"
            shift
            case "$target" in
                http://* | https://*)
                    if ! bench_url_stays "$target"; then
                        echo "$target is not an address of this machine (10.0.2.2, 127.0.0.1," \
                            "localhost): the remote bench fetches nothing from a network." >&2
                        return 2
                    fi
                    ;;
                *)
                    if ! bench_path_stays "$target" || [ ! -f "$RUN_DIR/media/$target" ]; then
                        echo "No $RUN_DIR/media/$target (bench/emulator/media.sh makes the media)." >&2
                        return 1
                    fi
                    MEDIA_FILE="$target"
                    target="http://10.0.2.2:$MEDIA_PORT/$target"
                    ;;
            esac
            SENDER=(tv.mooncast.receiver.harness.PlaybackSenderMain 127.0.0.1 "$CONTROL_PORT" play "$target" "$@")
            SCENARIO="play $target $*"
            ;;
        photo)
            target="$1"
            shift
            if ! bench_path_stays "$target" || [ ! -f "$RUN_DIR/media/$target" ]; then
                echo "No $RUN_DIR/media/$target (bench/emulator/media.sh makes the media)." >&2
                return 1
            fi
            SENDER=(tv.mooncast.receiver.harness.PlaybackSenderMain 127.0.0.1 "$CONTROL_PORT" photo "$RUN_DIR/media/$target" "$@")
            SCENARIO="photo $target $*"
            ;;
        replay)
            SENDER=(tv.mooncast.receiver.harness.ReplaySenderMain 127.0.0.1 "$CONTROL_PORT" "$@")
            SCENARIO="replay $*"
            ;;
        *)
            echo "Unknown scenario $kind (mirror, play, photo, replay)" >&2
            return 2
            ;;
    esac
}

# True when the sender options among "KIND arguments" make a sender that pairs by the
# code, or asks for one: a receiver that requires the code does not turn it away.
sender_pairs() {
    local argument
    for argument in "$@"; do
        case "$argument" in
            --identity | --pair-code | --pair-code-file | --code-request-only \
                | --code-already-shown) return 0 ;;
        esac
    done
    return 1
}

# ---- Waiting for a scenario and giving its result ------------------------------------------

follow() { # [results directory or its name]
    local out="${1:-}" pid
    [ -n "$out" ] || out="$(scenario_last)"
    case "$out" in
        "") echo "No scenario was played on this bench yet." >&2; return 1 ;;
        /*) ;;
        *) out="$RUN_DIR/results/$out" ;;
    esac
    if [ ! -d "$out" ]; then
        echo "No results at $out" >&2
        return 1
    fi
    while [ ! -f "$out/status" ]; do
        pid="$(scenario_pid)"
        if [ -z "$pid" ] || [ "$(scenario_last)" != "$out" ]; then
            # Over between the two looks, or gone without a word.
            [ -f "$out/status" ] && break
            echo "The scenario of $out stopped without a result; what it left:" >&2
            cat "$out/run.log" >&2 2>/dev/null
            echo "RESULTS $out"
            return 1
        fi
        sleep 1
    done
    cat "$out/run.log"
    echo "RESULTS $out"
    return "$(cat "$out/status")"
}

# ---- Playing one scenario, detached --------------------------------------------------------

meta() { printf '%s=%s\n' "$1" "$2" >> "$OUT/meta.txt"; }

# Processor time of the emulator's process so far, in clock ticks (user + system).
emulator_ticks() {
    # Past the name in brackets, the 12th and 13th fields.
    sed 's/^.*) //' "/proc/$emulator_pid/stat" 2>/dev/null | awk '{print $12 + $13}'
}

sample() {
    local pid threads pss fds ticks now cpu
    ticks="$(emulator_ticks)"
    now="$(date +%s.%N)"
    cpu="$(awk -v a="$last_ticks" -v b="$ticks" -v s="$last_time" -v e="$now" -v hz="$TICKS_PER_SECOND" \
        'BEGIN { if (e > s) printf "%.0f", (b - a) / hz / (e - s) * 100; else print "?" }')"
    last_ticks="$ticks"
    last_time="$now"
    pid="$(bench_adb shell pidof "$PACKAGE" | tr -d '\r')"
    if [ -z "$pid" ]; then echo "$(date +%H:%M:%S) app not running"; return; fi
    threads="$(bench_adb shell ls /proc/"$pid"/task | wc -l | tr -d ' ')"
    pss="$(bench_adb shell dumpsys meminfo "$PACKAGE" | awk '/TOTAL PSS:/ {print $3; exit} /TOTAL:/ {print $2; exit}')"
    fds="$(bench_app_fds "$pid")"
    echo "$(date +%H:%M:%S) pid=$pid threads=$threads pss_kB=$pss fds=$fds host_load=$(host_load)" \
        "emulator_cpu=${cpu}% guest_load=$(bench_adb shell cat /proc/loadavg | cut -d' ' -f1)"
}

# True when PID still runs a command that holds WORD.
runs() { ps -p "$1" -o command= 2>/dev/null | grep -q -- "$2"; }

stop_sender() {
    STOPPED=1
    if [ -n "${sender:-}" ] && runs "$sender" tv.mooncast.receiver.harness; then kill "$sender"; fi
}

# Whatever way the scenario ends: nothing of it is left running, and it is said to be over.
finish() {
    local status=$?
    stop_sender
    if [ -n "${LOAD_PID:-}" ]; then kill "$LOAD_PID" 2>/dev/null; fi
    [ -n "$MEDIA_FILE" ] && media_server_stop
    [ -f "$OUT/status" ] || echo "$status" > "$OUT/status"
    if [ "$(cat "$SCENARIO_PID_FILE" 2>/dev/null)" = "$$" ]; then rm -f "$SCENARIO_PID_FILE"; fi
}

play() { # results-directory KIND arguments
    OUT="$1"
    shift
    echo $$ > "$SCENARIO_PID_FILE"
    STOPPED=0
    sender=""
    LOAD_PID=""
    trap finish EXIT
    # Asked to stop (bench/remote/stop.sh): the sender is stopped, and what the scenario
    # gave until then is kept as for any other.
    trap stop_sender TERM INT
    trap '' HUP
    scenario_of "$@" || exit 1
    emulator_pid="$(bench_emulator_pid)"
    TICKS_PER_SECOND="$(getconf CLK_TCK)"
    limit="$(load_limit)"
    recheck="$(load_recheck_seconds)"
    if [ -n "$MEDIA_FILE" ]; then
        media_server_start "$OUT/media.log" || exit 1
    fi

    bench_adb logcat -c
    # One instant, as the emulator's log will write it and as this machine counts it.
    echo "$(bench_adb shell "date '+%m-%d %H:%M:%S'" | tr -d '\r') $(date +%s)" > "$OUT/clock.txt"
    ( while true; do echo "$(date +%s) $(host_load)"; sleep 1; done ) >> "$OUT/load.log" 2>/dev/null &
    LOAD_PID=$!
    meta load_limit "$limit"
    meta load_before "$(host_load)"
    {
        last_ticks="$(emulator_ticks)"
        last_time="$(date +%s.%N)"
        sleep 3
        echo "before:"
        sample
        meta sender_started "$(date +%s)"
        if [ "$STOPPED" = 0 ]; then
            "$JAVA_HOME/bin/java" -cp "$DIST/*" "${SENDER[@]}" > "$OUT/sender.log" 2>&1 &
            sender=$!
            while kill -0 "$sender" 2>/dev/null; do
                for _ in $(seq 1 30); do
                    kill -0 "$sender" 2>/dev/null || break
                    sleep 1
                done
                kill -0 "$sender" 2>/dev/null && sample
            done
            wait "$sender" && status=0 || status=$?
        else
            status=143
        fi
        meta sender_ended "$(date +%s)"
        echo "$status" > "$OUT/sender.status"
        sleep 3
        echo "after:"
        sample
    } > "$OUT/samples.log"
    status="$(cat "$OUT/sender.status")"
    rm -f "$OUT/sender.status"
    meta load_after "$(host_load)"

    bench_adb logcat -d -v time -s "$LOG_TAG":V > "$OUT/receiver.log"
    # The average lags: a machine that got busy as the scenario started says so later. Not
    # waited for when a reading is above the limit already, or when the scenario was stopped.
    if [ "$STOPPED" = 0 ] && "$PYTHON" "$LOAD_PY" verdict "$OUT" "$limit" > /dev/null; then
        sleep "$recheck"
        meta load_later "$(host_load)"
    fi
    kill "$LOAD_PID" 2>/dev/null
    wait "$LOAD_PID" 2>/dev/null
    LOAD_PID=""
    "$PYTHON" "$LOAD_PY" annotate "$OUT"
    {
        echo "scenario: $SCENARIO"
        echo "commit:   $(git -C "$REPO_DIR" log -1 --format='%h %s')"
        echo "machine:  $(uname -srm), $(getconf _NPROCESSORS_ONLN) processors, $SERIAL," \
            "Android $(bench_adb shell getprop ro.build.version.release | tr -d '\r')" \
            "(API $(bench_adb shell getprop ro.build.version.sdk | tr -d '\r'), $(bench_adb shell getprop ro.product.cpu.abi | tr -d '\r')), gpu ${BENCH_GPU:-host}"
        echo "sender:   exit $status$([ "$STOPPED" = 1 ] && echo ' (the scenario was stopped)')"
        echo "samples:"
        sed 's/^/  /' "$OUT/samples.log"
        # A sender that failed ends on the lines of where it was; what it says of why is
        # the first line of its exception.
        failure="$(grep -m 1 '^Exception in thread' "$OUT/sender.log")"
        [ -n "$failure" ] && echo "sender's failure: $failure"
        echo "sender's last lines:"
        tail -n 6 "$OUT/sender.log" | sed 's/^/  /'
        echo "measurement lines: $(wc -l < "$OUT/measures.log" | tr -d ' '), the last:"
        tail -n 1 "$OUT/measures.log" | sed 's/^/  /'
        "$PYTHON" "$LOAD_PY" verdict "$OUT" "$limit"
        echo $? > "$OUT/readable.status"
    } > "$OUT/summary.txt"
    readable="$(cat "$OUT/readable.status")"
    rm -f "$OUT/readable.status"
    cat "$OUT/summary.txt"
    if [ "$status" = 0 ] && [ "$readable" != 0 ]; then status="$readable"; fi
    echo "$status" > "$OUT/status"
    exit "$status"
}

# ---- Starting one --------------------------------------------------------------------------

case "${1:-}" in
    --follow)
        shift
        follow "${1:-}"
        exit $?
        ;;
    --play)
        shift
        play "$@"
        ;;
esac
DETACH=0
if [ "${1:-}" = "--detach" ]; then
    DETACH=1
    shift
fi
if [ $# -lt 3 ]; then
    sed -n '2,7p' "$0" >&2
    exit 2
fi
NAME="$1"
shift
case "$NAME" in *[!A-Za-z0-9._-]*) echo "NAME is letters, digits, . _ - only." >&2; exit 2 ;; esac
scenario_of "$@" || exit $?
if [ -z "$(bench_emulator_pid)" ]; then
    echo "The bench emulator is not running: bench/remote/start.sh" >&2
    exit 1
fi
if [ -z "$(bench_adb shell pidof "$PACKAGE" | tr -d '\r')" ]; then
    echo "The app is not running: bench/remote/install.sh" >&2
    exit 1
fi
if [ ! -d "$DIST" ]; then
    echo "The test senders are not built: bench/remote/build.sh" >&2
    exit 1
fi
FLAGS="$(receiver_flags 127.0.0.1 "$CONTROL_PORT")"
if flags_require_code "$FLAGS" && ! sender_pairs "$@"; then
    echo "The app requires the code of every device it does not know (flags $FLAGS), and" \
        "the sender of this scenario does not pair: it would be turned away. Start the app" \
        "with no code required (bench/remote/install.sh --no-require-code), or give the" \
        "sender a key that paired (--identity FILE) or the code (--pair-code)." >&2
    exit 1
fi
playing="$(scenario_pid)"
if [ -n "$playing" ]; then
    echo "A scenario plays already (PID $playing, $(scenario_last)): wait for its end" \
        "(bench/remote/run.sh --resume) or stop it (bench/remote/stop.sh)." >&2
    exit 1
fi

OUT="$RUN_DIR/results/$NAME-$(date +%Y%m%d-%H%M%S)"
mkdir -p "$OUT"
echo "$OUT" > "$SCENARIO_LAST"
rm -f "$SCENARIO_PID_FILE"
# In a session of its own where the machine can make one: a connection that closes takes
# the processes of its session with it.
if command -v setsid >/dev/null 2>&1; then
    setsid nohup bash "$HOST_DIR/run.sh" --play "$OUT" "$@" > "$OUT/run.log" 2>&1 < /dev/null &
else
    nohup bash "$HOST_DIR/run.sh" --play "$OUT" "$@" > "$OUT/run.log" 2>&1 < /dev/null &
fi
for _ in $(seq 1 50); do
    { [ -n "$(scenario_pid)" ] || [ -f "$OUT/status" ]; } && break
    sleep 0.1
done
if [ "$DETACH" = 1 ]; then
    echo "STARTED $OUT"
    exit 0
fi
follow "$OUT"
