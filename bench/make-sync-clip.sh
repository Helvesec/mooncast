#!/bin/bash
# Fabrique le clip de mesure de la synchronisation : chaque seconde, un flash blanc de 50 ms et
# un bip de 1 kHz au même instant. À jouer pendant une recopie avec mac/play-clip.swift, puis à
# mesurer avec sync-check.py.
# Usage : make-sync-clip.sh [dossier de sortie]   (ffmpeg requis)
set -eu
OUT="${1:-$(cd "$(dirname "$0")" && pwd)/media}"; mkdir -p "$OUT"; cd "$OUT"
python3 - <<'PY'
import math, struct, wave
rate, seconds = 44100, 24
clip = wave.open('beep.wav', 'wb'); clip.setnchannels(2); clip.setsampwidth(2); clip.setframerate(rate)
frames = bytearray()
for n in range(rate * seconds):
    phase = n / rate % 1.0
    value = int(0.5 * 32767 * math.sin(2 * math.pi * 1000 * phase)) if phase < 0.05 else 0
    frames += struct.pack('<hh', value, value)
clip.writeframes(bytes(frames)); clip.close()
PY
ffmpeg -v error -y -f lavfi -i "color=c=black:s=1280x720:r=60:d=24,drawbox=x=0:y=0:w=iw:h=ih:color=white:t=fill:enable='lt(mod(t\,1)\,0.05)'" \
  -i beep.wav -c:v libx264 -preset fast -pix_fmt yuv420p -bf 0 -c:a pcm_s16le -shortest sync.mov
echo "$OUT/sync.mov"
