#!/usr/bin/env bash
# Usage, on the machine of the remote bench (run there by bench/remote/start.sh):
#   bench/remote/host/start.sh [--wipe]
#
# Makes the bench's virtual device if it is not there, starts its emulator, redirects the
# receiver's ports on the loopback of the machine, and makes the clips and the media the
# test senders play. Each step is the script of bench/emulator, with the machine's values.
#
# An emulator that runs already is left running, as bench/emulator/start.sh leaves it: the
# steps after its start are made again, which changes nothing when they were made, and the
# status is 0. Two cases apart: while a scenario plays nothing at all is touched (the
# redirections are those its session goes through), and --wipe is refused, since it needs
# an emulator that is stopped.
set -euo pipefail
BENCH="$(cd "$(dirname "$0")/../../emulator" && pwd)"
source "$BENCH/env.sh"
source "$(dirname "$0")/scenario.sh"

running="$(bench_emulator_pid)"
if [ -n "$running" ]; then
    if [ "${1:-}" = "--wipe" ]; then
        echo "The bench emulator is running (PID $running): bench/remote/stop.sh first, to" \
            "start it from an empty device." >&2
        exit 1
    fi
    echo "Already running: PID $running ($SERIAL)"
    if [ -n "$(scenario_pid)" ]; then
        echo "A scenario plays ($(scenario_last)): nothing was touched."
        exit 0
    fi
else
    "$BENCH/create.sh"
    "$BENCH/start.sh" "$@"
fi

# A telephone's image (an SDK without Android TV) starts on its mobile network,
# the one the emulator's redirections lead to, and moves to Wi-Fi within its first minute;
# half a minute later it closes the mobile network with every connection made through it.
# A session opened in that minute was cut after 29 s ("Software caused connection abort").
# Without Wi-Fi the mobile network stays the only one, from this start on.
if bench_adb shell pm list features | grep -q "android.hardware.telephony"; then
    bench_adb shell svc wifi disable
    settled=0
    for _ in $(seq 1 40); do
        networks="$(bench_adb shell dumpsys connectivity | grep -E 'NetworkAgentInfo\{ ni\{\[type: ')"
        if echo "$networks" | grep -q "type: MOBILE.*CONNECTED/CONNECTED" \
                && ! echo "$networks" | grep -q "type: WIFI"; then
            settled=$((settled + 1))
            [ "$settled" -ge 3 ] && break
        else
            settled=0
        fi
        sleep 2
    done
    if [ "$settled" -lt 3 ]; then
        echo "The network of the emulator did not settle on its mobile network:" >&2
        echo "$networks" | cut -c1-120 >&2
        exit 1
    fi
    echo "Network of the emulator: mobile only, Wi-Fi off"
fi

"$BENCH/forward.sh"
"$BENCH/clips.sh"
"$BENCH/media.sh" > /dev/null
echo "Ready: $SERIAL, receiver ports $CONTROL_PORT-$((CONTROL_PORT + 5)) on 127.0.0.1," \
    "load of the machine $(host_load) (measures are read up to $(load_limit))"
