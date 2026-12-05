#!/usr/bin/env bash
# Usage: BENCH_REMOTE_WHO=name bench/remote/start.sh [--wipe]
#
# Starts the emulator of the remote bench (made the first time), waits for Android,
# redirects the receiver's ports on the loopback of that machine and makes the clips and
# the media of the test senders there. --wipe starts from an empty user data partition.
set -euo pipefail
source "$(dirname "$0")/env.sh"
remote_bench bench/remote/host/start.sh "$@"
