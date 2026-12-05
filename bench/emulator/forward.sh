#!/usr/bin/env bash
# Usage: bench/emulator/forward.sh [--host-base PORT] [--remove]
#
# Makes the receiver inside the emulator reachable from this Mac. The receiver listens on
# 7100 (control) and 7101-7105 (event, video, audio data, audio control, timing); host port
# PORT+n is redirected to guest port 7100+n, TCP for 7100-7102 and UDP for 7103-7105.
# PORT defaults to 7100: a sender on this Mac then connects to 127.0.0.1:7100 and finds the
# session ports the receiver names at the same numbers. (With BENCH_CONTROL_PORT, read that
# port for 7100 everywhere here.) The emulator listens on 127.0.0.1
# only, so the LAN relay (relay.sh) can listen on the same numbers on the LAN address.
#
# The redirections are made by the emulator (console command "redir", sent through
# "adb -s emulator-5700 emu"), not by "adb forward", for two reasons: adb forwards TCP only,
# and the receiver accepts the media of a session only from the address its control
# connection came from. Through the emulator both TCP and UDP arrive from 10.0.2.2, the
# emulator's name for this Mac; through "adb forward" TCP would arrive from 127.0.0.1 and
# the datagrams from 10.0.2.2, and the sound would be refused.
#
# --remove takes away the redirections on PORT..PORT+5.
set -euo pipefail
source "$(dirname "$0")/env.sh"

HOST_BASE="$CONTROL_PORT"
REMOVE=0
while [ $# -gt 0 ]; do
    case "$1" in
        --host-base) HOST_BASE="$2"; shift 2 ;;
        --remove) REMOVE=1; shift ;;
        *) echo "Unknown option $1" >&2; exit 2 ;;
    esac
done
if [ -z "$(bench_emulator_pid)" ]; then
    echo "The bench emulator is not running." >&2
    exit 1
fi

redirect() { # protocol guest-port
    local host_port=$((HOST_BASE + $2 - CONTROL_PORT))
    # Removed first so that the script can be run again; an absent one is not an error.
    bench_adb emu redir del "$1:$host_port" >/dev/null 2>&1 || true
    if [ "$REMOVE" = 0 ]; then
        bench_adb emu redir add "$1:$host_port:$2" >/dev/null
    fi
}
for port in $TCP_PORTS; do redirect tcp "$port"; done
for port in $UDP_PORTS; do redirect udp "$port"; done
bench_adb emu redir list | grep -v '^OK' || true
