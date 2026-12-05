#!/usr/bin/env bash
# Usage: bench/emulator/status.sh
#
# Says what the bench is doing: emulator process, boot state, the app (installed version,
# process, threads, memory), the port redirections in force, and the receiver's last
# measurement line.
set -uo pipefail
source "$(dirname "$0")/env.sh"

pid="$(bench_emulator_pid)"
if [ -z "$pid" ]; then
    echo "emulator: not running"
    exit 1
fi
echo "emulator: PID $pid, device $SERIAL"
echo "booted:   $(bench_adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')"
echo "android:  $(bench_adb shell getprop ro.build.version.release | tr -d '\r') (API $(bench_adb shell getprop ro.build.version.sdk | tr -d '\r'))"
echo "display:  $(bench_adb shell wm size | tr -d '\r')"
version="$(bench_adb shell dumpsys package "$PACKAGE" 2>/dev/null | grep -m1 versionName | tr -d '\r ')"
echo "app:      ${version:-not installed}"
app_pid="$(bench_adb shell pidof "$PACKAGE" 2>/dev/null | tr -d '\r')"
if [ -n "$app_pid" ]; then
    threads="$(bench_adb shell ls /proc/"$app_pid"/task 2>/dev/null | wc -l | tr -d ' ')"
    pss="$(bench_adb shell dumpsys meminfo "$PACKAGE" 2>/dev/null | awk '/TOTAL PSS:/ {print $3; exit}')"
    echo "process:  PID $app_pid, $threads threads, PSS ${pss:-?} kB"
else
    echo "process:  not running"
fi
echo "redirections:"
bench_adb emu redir list 2>/dev/null | grep -v '^OK' | sed 's/^/  /'
echo "last measurement:"
bench_adb logcat -d -s "$LOG_TAG":I 2>/dev/null | grep -E "video received=" | tail -n 1 | sed 's/^/  /'
