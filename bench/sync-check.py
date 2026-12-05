#!/usr/bin/env python3
"""Mesure l'écart image/son d'une session enregistrée pendant la lecture du clip flash + bip.

Usage : sync-check.py <dossier de session>   (après analyze-session.py, qui produit audio.wav)
Chaque seconde, le clip montre un flash blanc et joue un bip au même instant. On repère les
flashes dans l'image reçue et les bips dans le son reçu, on lit l'échéance que l'émetteur leur
a donnée, et on compare : un écart nul veut dire qu'en présentant image et son chacun à son
échéance, ils tombent ensemble.
"""
import csv
import math
import statistics
import subprocess
import sys
import wave
from pathlib import Path

W, H = 96, 27


def flashes(session):
    raw = subprocess.run(["ffmpeg", "-v", "error", "-i", str(session / "video.h264"), "-vf",
                          f"scale={W}:{H},format=gray", "-f", "rawvideo", "-"],
                         capture_output=True).stdout
    count = len(raw) // (W * H)
    means = [sum(raw[i * W * H:(i + 1) * W * H]) / (W * H) for i in range(count)]
    due = [float(row["sender_ms"]) for row in csv.DictReader(open(session / "video-frames.csv"))]
    onsets = []
    for i in range(20, count - 1):
        before = statistics.median(means[i - 20:i])
        if means[i] - before > 6 and means[i - 1] - before <= 6:
            onsets.append((due[i], means[i] - before))
    return onsets, count


def beeps(session):
    """Débuts des bips à 1 kHz, même mêlés à un autre son : énergie à 1 kHz par fenêtre de 5 ms."""
    clip = wave.open(str(session / "audio.wav"))
    rate = clip.getframerate()
    data = clip.readframes(clip.getnframes())
    samples = [int.from_bytes(data[i:i + 2], "little", signed=True) for i in range(0, len(data), 4)]
    rows = [row for row in csv.reader(open(session / "audio-frames.csv"))
            if row and row[0].lstrip("-").isdigit()]
    frame_due = [float(row[2]) if row[2] else None for row in rows]
    window = rate // 200
    coefficient = 2 * math.cos(2 * math.pi * 1000 / rate)
    onsets, quiet = [], 10 ** 9
    for start in range(0, len(samples) - window, window // 2):
        s1 = s2 = 0.0
        total = 0.0
        for value in samples[start:start + window]:
            s0 = value + coefficient * s1 - s2
            s2, s1 = s1, s0
            total += value * value
        tone = s1 * s1 + s2 * s2 - coefficient * s1 * s2
        # Un sinus pur d'amplitude A donne tone = (A * window / 2)^2 et total = A^2 * window / 2.
        loud = tone > (4000 * window / 2) ** 2
        pure = total > 0 and tone / (total * window / 2) > 0.7
        if loud and pure:
            if quiet > rate * 0.3:
                frame = start // 480
                if frame < len(frame_due) and frame_due[frame] is not None:
                    onsets.append(frame_due[frame] + (start % 480) * 1000.0 / rate)
            quiet = 0
        else:
            quiet += window // 2
    return onsets


def main():
    session = Path(sys.argv[1])
    video, frames = flashes(session)
    audio = beeps(session)
    print(f"{frames} images décodées ; {len(video)} flashes et {len(audio)} bips repérés")
    gaps = []
    for beep in audio:
        nearest = min(video, key=lambda flash: abs(flash[0] - beep), default=None)
        if nearest and abs(nearest[0] - beep) < 400:
            gaps.append(beep - nearest[0])
    if gaps:
        print("écart échéance du bip − échéance du flash (ms) :",
              " ".join(f"{g:+.0f}" for g in gaps))
        print(f"médiane {statistics.median(gaps):+.1f} ms, min {min(gaps):+.1f}, max {max(gaps):+.1f}"
              f", sur {len(gaps)} paires")
    intervals = [b[0] - a[0] for a, b in zip(video, video[1:])]
    if intervals:
        print("intervalle entre flashes (ms) : médiane %.1f" % statistics.median(intervals))


if __name__ == "__main__":
    main()
