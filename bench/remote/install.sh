#!/usr/bin/env bash
# Usage: BENCH_REMOTE_WHO=name bench/remote/install.sh [options of bench/emulator/install.sh]
#
# Installs on the emulator of the remote bench the app build.sh built there, and starts it
# with the bench options (--launch-only, --no-media, --hold-start=MS, --loaded-whole,
# --no-require-code: see bench/emulator/install.sh). It does not build: bench/remote/build.sh
# does. The senders of run.sh do not pair by the code: give them --no-require-code, or the
# app, under its rule, refuses them.
set -euo pipefail
source "$(dirname "$0")/env.sh"
remote_bench bench/emulator/install.sh --no-build "$@"
