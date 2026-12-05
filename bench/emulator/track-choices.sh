#!/usr/bin/env bash
# Usage: bench/emulator/track-choices.sh URL [PlaybackSenderMain options]
# URL points to sound/choices.m3u8 or sound/choices-ladder.m3u8 from player-media.sh, served to the emulator.
# The caller owns the emulator bench lock; this sends only the existing harness orders.
set -euo pipefail
if [ $# -lt 1 ]; then
    echo "Usage: $0 URL [PlaybackSenderMain options]" >&2
    exit 2
fi
MEDIA_URL="$1"
shift
exec "$(dirname "$0")/play.sh" play "$MEDIA_URL" --as-iphone --media-type streaming \
    --for 24 --select-first sound:fr:Français \
    --select-after 3:sub:en:English --select-after 8:sound:en:English \
    --select-after 13:sub:fr:Français --select-after 18:off "$@"
