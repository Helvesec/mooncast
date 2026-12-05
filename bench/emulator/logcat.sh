#!/usr/bin/env bash
# Usage: bench/emulator/logcat.sh [--all] [--player] [--follow] [--clear]
#
# Prints what the receiver logged on the bench's emulator (tag MoonCast). By default
# only the measurement lines, one every 5 s during a session and one at its end:
#
#   video received=… decoded=… shown=… skipped=… overdue=… queue=… handover_ms … late_ms… |
#   audio played=… lost=… underruns=… error_ms=… | delay_ms=… |
#   audio_incidents undecodable=… unanswered=… left_out=… dropped=… jumps=… realigned=…
#   cut_ms=… added_ms=… speed_changes=… reopened=… untimed=… unfinished=… late_at_output=…
#   [| audio_output error_min_ms=… error_max_ms=… latency_ms=… buffered_min_ms=…
#   write_wait_max_ms=… behind_ms=… behind_interval_ms=…, once an audio output was measured
#   in the session]
#
# behind_ms is the time the audio output lost since its stream began, behind_interval_ms what
# it lost since the line before. An output whose clock is a little slow makes behind_ms climb
# steadily (one a little fast, fall below zero) without losing any sound; a stall is a step,
# which behind_interval_ms shows on its own.
#
# --player  the lines of the video played from its address and of the photos instead: one
#           measurement line every 2 s while a video exists, and one at each change,
#
#   Player: state=… position=… s duration=… s video=WxH buffered=…% screen=…
#
# --all     every line of the receiver (sessions, streams, delay raises, failures)
# --follow  keep printing as lines come, until interrupted
# --clear   empty the log of the emulator first (before a run)
set -euo pipefail
source "$(dirname "$0")/env.sh"

ALL=0
PATTERN="video received="
FOLLOW=0
for option in "$@"; do
    case "$option" in
        --all) ALL=1 ;;
        --player) PATTERN="Player: |Photo: " ;;
        --follow) FOLLOW=1 ;;
        --clear) bench_adb logcat -c; exit 0 ;;
        *) echo "Unknown option $option" >&2; exit 2 ;;
    esac
done
DUMP="-d"
[ "$FOLLOW" = 1 ] && DUMP=""
if [ "$ALL" = 1 ]; then
    bench_adb logcat $DUMP -v time -s "$LOG_TAG":V
else
    bench_adb logcat $DUMP -v time -s "$LOG_TAG":V | grep --line-buffered -E "$PATTERN"
fi
