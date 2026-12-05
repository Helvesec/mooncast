#!/usr/bin/env python3
"""Vérifie une session enregistrée par le harnais : l'image se décode-t-elle, le son aussi ?

Usage : analyze-session.py <dossier de session>
- video.h264 est décodé par ffmpeg (nombre d'images, erreurs) ;
- audio.frames (trames AAC-ELD brutes) est mis dans un fichier CAF puis décodé par afconvert,
  le décodeur du système (celui de ffmpeg ne rend pas l'AAC-ELD à trames de 480) ;
- les fichiers .csv donnent la régularité des arrivées et des horodatages.
"""
import csv
import statistics
import struct
import subprocess
import sys
from pathlib import Path


def audio_specific_config(sample_rate):
    """AAC-ELD stéréo, trames de 480 échantillons : type d'objet 39, puis ELDSpecificConfig."""
    index = {48000: 3, 44100: 4}[sample_rate]
    bits = (31 << 27) | ((39 - 32) << 21) | (index << 17) | (2 << 13) | (1 << 12)
    return bits.to_bytes(4, "big")


def descriptor(tag, body):
    return bytes([tag, len(body)]) + body


def caf(frames, sample_rate):
    """Un fichier CAF 'aace' : description, cookie (descripteur ES), table des paquets, données."""
    def chunk(kind, body):
        return kind + struct.pack(">q", len(body)) + body

    def varint(value):
        out = [value & 0x7F]
        value >>= 7
        while value:
            out.append(0x80 | (value & 0x7F))
            value >>= 7
        return bytes(reversed(out))

    config = descriptor(0x05, audio_specific_config(sample_rate))
    decoder = descriptor(0x04, bytes([0x40, 0x15, 0, 0, 0]) + struct.pack(">II", 0, 0) + config)
    cookie = descriptor(0x03, struct.pack(">HB", 0, 0) + decoder + descriptor(0x06, b"\x02"))
    desc = struct.pack(">d4sIIIII", float(sample_rate), b"aace", 0, 0, 480, 2, 0)
    table = struct.pack(">qqii", len(frames), len(frames) * 480, 0, 0) + b"".join(
        varint(len(frame)) for frame in frames)
    data = struct.pack(">I", 0) + b"".join(frames)
    return (b"caff" + struct.pack(">HH", 1, 0) + chunk(b"desc", desc) + chunk(b"kuki", cookie)
            + chunk(b"pakt", table) + chunk(b"data", data))


def spread(values):
    values = sorted(values)
    if not values:
        return "-"
    pick = lambda q: values[min(len(values) - 1, int(q * len(values)))]
    return "min %.1f  médiane %.1f  p99 %.1f  max %.1f" % (values[0], pick(0.5), pick(0.99), values[-1])


def main():
    session = Path(sys.argv[1])
    video = session / "video.h264"
    if video.exists():
        probe = subprocess.run(["ffprobe", "-v", "error", "-count_frames", "-select_streams", "v:0",
                                "-show_entries", "stream=nb_read_frames,width,height,profile,pix_fmt",
                                "-of", "default=nw=1", str(video)], capture_output=True, text=True)
        errors = [line for line in probe.stderr.splitlines() if line.strip()]
        print("VIDÉO décodée :", " ".join(probe.stdout.split()))
        print("  erreurs du décodeur :", len(errors), errors[:3])
        # Un enregistrement encore en cours se termine par une ligne incomplète.
        rows = [row for row in csv.DictReader(open(session / "video-frames.csv"))
                if None not in row.values() and "" not in row.values()]
        arrival = [float(r["arrival_ms"]) for r in rows]
        sender = [float(r["sender_ms"]) for r in rows]
        transit = [float(r["transit_ms"]) for r in rows]
        print("  images reçues :", len(rows), " clés :", sum(int(r["key"]) for r in rows),
              " durée %.1f s" % ((arrival[-1] - arrival[0]) / 1000))
        print("  écart entre arrivées (ms) :", spread([b - a for a, b in zip(arrival, arrival[1:])]))
        print("  écart entre horodatages (ms) :", spread([b - a for a, b in zip(sender, sender[1:])]))
        backwards = sum(1 for a, b in zip(sender, sender[1:]) if b <= a)
        print("  horodatages non croissants :", backwards)
        print("  avance à l'arrivée sur l'échéance (ms) :", spread([-t for t in transit[30:]]))
    audio = session / "audio.frames"
    if audio.exists():
        data = audio.read_bytes()
        frames, lost, offset = [], 0, 0
        while offset + 4 <= len(data):
            (length,) = struct.unpack(">i", data[offset:offset + 4])
            offset += 4
            if length < 0:
                lost += 1
                continue
            frames.append(data[offset:offset + length])
            offset += length
        header = open(session / "audio-frames.csv").readline()
        sample_rate = 48000 if "48000" in header else 44100
        packed = session / "audio.caf"
        packed.write_bytes(caf(frames, sample_rate))
        wav = session / "audio.wav"
        wav.unlink(missing_ok=True)
        decode = subprocess.run(["/usr/bin/afconvert", "-f", "WAVE", "-d", "LEI16", str(packed), str(wav)],
                                capture_output=True, text=True)
        errors = [line for line in (decode.stderr + decode.stdout).splitlines() if line.strip()]
        print("AUDIO :", header.strip("# \n"), "|", len(frames), "trames,", lost, "perdues ; tailles",
              spread([len(f) for f in frames]))
        print("  erreurs du décodeur du système :", len(errors), errors[:3])
        if wav.exists():
            info = subprocess.run(["ffprobe", "-v", "error", "-show_entries",
                                   "stream=codec_name,sample_rate,channels,duration", "-of",
                                   "default=nw=1", str(wav)], capture_output=True, text=True)
            print("  son décodé :", " ".join(info.stdout.split()),
                  "| attendu %.1f s" % (len(frames) * 480 / sample_rate))
            level = subprocess.run(["ffmpeg", "-v", "info", "-i", str(wav), "-af", "volumedetect",
                                    "-f", "null", "-"], capture_output=True, text=True)
            print("  niveau :", " ; ".join(line.split("] ")[-1] for line in level.stderr.splitlines()
                                           if "mean_volume" in line or "max_volume" in line))
        rows = [r for r in csv.reader(open(session / "audio-frames.csv"))
                if len(r) == 5 and r[0].lstrip("-").isdigit()]
        arrival = [float(r[1]) for r in rows]
        position = [int(r[0]) for r in rows]
        print("  écart entre arrivées (ms) :", spread([b - a for a, b in zip(arrival, arrival[1:])]))
        steps = {}
        for a, b in zip(position, position[1:]):
            steps[b - a] = steps.get(b - a, 0) + 1
        print("  pas entre positions d'échantillons :", dict(sorted(steps.items(), key=lambda kv: -kv[1])[:4]))


if __name__ == "__main__":
    main()
