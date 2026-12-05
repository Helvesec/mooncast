#!/usr/bin/env bash
# Usage: bench/emulator/safari-handoff.sh URL [RECEIVER]
#
# Hands the video of a bench page over from the Safari of this Mac to RECEIVER (default
# "MoonCast"), without a hand on the mouse and without a key typed: opens URL in a new
# Safari window, brings up the AirPlay menu of its video, picks the receiver, and starts
# the video if it is not playing. Prints the id of the window; close it with
#   osascript bench/emulator/safari.applescript close ID
# and drive the video meanwhile with the controls Safari draws in it:
#   osascript bench/emulator/safari.applescript press "Mettre en pause"   (or "Lire",
#   "Avancer de 15 secondes", "Reculer de 15 secondes": the names of a French system)
#
# safari-trial.sh must be up. Safari is put in front, and the application that was in
# front is given the front back at the end. See safari.applescript for what was measured
# about the menu: it only comes up for a press made while Safari is behind, once Safari is
# then put in front, and not every time; so the press is tried a few times.
set -euo pipefail
BENCH_DIR="$(cd "$(dirname "$0")" && pwd)"
URL="${1:?Give the address of the page}"
RECEIVER="${2:-MoonCast}"
ax() { osascript "$BENCH_DIR/safari.applescript" "$@" 2>&1 | grep -v ApplePersistence || true; }
front_application() {
    osascript -e 'tell application "System Events" to return name of first process whose frontmost is true' 2>/dev/null
}

BEFORE="$(front_application)"
if [ "$BEFORE" = "Safari" ]; then
    echo "Safari is in front: put another application in front first." >&2
    exit 1
fi
ID="$(ax open "$URL")"
echo "window $ID"
sleep 3
ROUTES=""
for attempt in 1 2 3 4; do
    ax press "AirPlay bench video" > /dev/null
    sleep 2
    ax front > /dev/null
    ROUTES="$(ax routes)"
    [ -n "$ROUTES" ] && break
    # Behind again for the next press.
    osascript -e "tell application \"$BEFORE\" to activate" > /dev/null 2>&1
    sleep 1.5
done
if [ -z "$ROUTES" ]; then
    echo "The AirPlay menu did not come up." >&2
    exit 1
fi
echo "menu after $attempt press(es): $(echo "$ROUTES" | tr '\n' ' ')"
if echo "$ROUTES" | grep -q -x "$RECEIVER=1"; then
    echo "$RECEIVER is already the target of Safari"
else
    ax pick "$RECEIVER"
fi
sleep 2
# A video that ended, or that the page left paused, is not handed over until it plays.
if ax locate "Lire" | grep -q '^[0-9]'; then
    ax press "Lire"
fi
osascript -e "tell application \"$BEFORE\" to activate" > /dev/null 2>&1 || true
