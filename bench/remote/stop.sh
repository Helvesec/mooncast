#!/usr/bin/env bash
# Usage: BENCH_REMOTE_WHO=name bench/remote/stop.sh
#
# Stops everything the remote bench runs on its machine (media server, emulator, the
# bench's adb server), each by its recorded PID, and says if anything is left. The lock is
# not given back: bench/remote/lock.sh give.
set -euo pipefail
source "$(dirname "$0")/env.sh"
remote_bench bench/remote/host/stop.sh
