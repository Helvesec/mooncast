#!/usr/bin/env bash
# Usage: bench/emulator/relay.sh LAN_ADDRESS [--announce-as ADDRESS]
#
# For a sender that is not on this Mac's loopback (a real Mac): listens on LAN_ADDRESS,
# ports 7100-7105, and relays to the emulator's redirections on 127.0.0.1 (forward.sh must
# have been run). The control connection gets a PROXY v1 line with the sender's address,
# which the app trusts when started by install.sh. Runs in the foreground until Ctrl-C.
# See lan_relay.py for what travels on each port.
#
# The receiver is then reachable at LAN_ADDRESS:7100. Nothing announces it there: the
# app's own announcement is made inside the emulator's private network and does not reach
# the LAN. Whoever tries a real sender has to publish _airplay._tcp and _raop._tcp for
# LAN_ADDRESS:7100 with the TXT records of the receiver (GET /info gives them).
set -euo pipefail
source "$(dirname "$0")/env.sh"
if [ $# -lt 1 ]; then
    sed -n '2,14p' "$0"
    exit 2
fi
exec "$PYTHON" "$BENCH_DIR/lan_relay.py" "$@"
