#!/usr/bin/env bash
# Usage: bench/emulator/crash.sh [MS]
#
# Asks the app on the bench's emulator to throw an exception nobody catches in a thread of
# its own, "bench-crash", MS milliseconds from now (5000 without MS, 60000 at most), then
# puts the launcher of the device in front: the process dies with the app in the
# background, which is where a receiver lives. For the trial of what the receiver's log
# says of a crash and of how long the system takes to bring the receiver back; follow it
# with bench/emulator/logcat.sh. The debug and trial builds only, like every option of the
# bench.
# The receiver that comes back was started by the system, without the options of the bench:
# it listens on port 7000 under the name of the device, and requires the code of every
# device it does not know (the rule of the app), until install.sh --launch-only.
set -euo pipefail
source "$(dirname "$0")/env.sh"

AFTER="${1:-5000}"
if [ -z "$(bench_emulator_pid)" ]; then
    echo "The bench emulator is not running." >&2
    exit 1
fi
bench_adb shell am start -n "$PACKAGE/.MainActivity" \
    --ei "$PACKAGE.bench.CRASH_AFTER_MS" "$AFTER"
bench_adb shell input keyevent KEYCODE_HOME
echo "The thread \"bench-crash\" of $PACKAGE throws in $AFTER ms; the launcher is in front."
