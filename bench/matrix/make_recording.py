#!/usr/bin/env python3
"""Writes a small synthetic session in the layout the harness records.

Usage: make_recording.py OUT_DIR [--fps N] [--lead-ms N] [--audio-lead-ms N]
                         [--pcm-tone | --aac-eld FILE.frames] CLIP.h264:SECONDS ...

ReplaySenderMain replays a session directory of the harness: video.h264 and
video-frames.csv, audio.frames and audio-frames.csv. The real ones hold somebody's screen.
This makes one from test clips (ffmpeg's test card), so that what a phone does when it is
turned over, a format announced in the middle of a session, can be played to a receiver
without a recording of anyone.

Each CLIP is an Annex B file that starts with its parameter sets and a key frame and holds
no other key frame (bench/matrix/assets.sh makes such clips). It gives one part of the
session, SECONDS long: its format is announced, then its pictures arrive FPS a second, the
clip starting again from its key frame when it runs out. The parts follow each other
without a gap. Every picture is stamped --lead-ms ahead of its arrival (100 by default, what
a Mac leaves).

The sound, when asked for, lasts as long as the pictures and is due --audio-lead-ms after
it arrives (160 by default):
  --pcm-tone   a 440 Hz tone in uncompressed frames of 352 samples;
  --aac-eld    the frames of FILE.frames, AAC-ELD of 480 samples (aac_eld_frames.swift).
"""
import argparse
import math
import os
import struct
import sys

START_CODE = b"\x00\x00\x00\x01"
NAL_SLICE, NAL_IDR, NAL_SPS, NAL_PPS, NAL_DELIMITER = 1, 5, 7, 8, 9
SAMPLE_RATE = 44100
# What the recorded sender's clock read when the session opened: any large number.
SENDER_CLOCK_MS = 83_005_180.0


class ClipError(Exception):
    pass


def split_units(stream):
    """The NAL units between start codes of three or four bytes, without trailing zeros."""
    units = []
    start = -1
    i = 0
    while i + 2 < len(stream):
        if stream[i] == 0 and stream[i + 1] == 0 and stream[i + 2] == 1:
            if start >= 0:
                units.append(stream[start:i].rstrip(b"\x00"))
            start = i + 3
            i += 3
        else:
            i += 1
    if start < 0:
        raise ClipError("no start code: not an Annex B stream")
    units.append(stream[start:].rstrip(b"\x00"))
    return [unit for unit in units if unit]


def read_clip(stream):
    """(sps, pps, pictures): each picture is (annex_b_bytes, is_key_frame).

    Parameter sets are kept apart, as a sender announces them; delimiters are dropped. A
    picture ends where something that can only open the next one appears: a unit that is
    not a slice after its slices, or a slice that starts again at the first macroblock.
    """
    sps = pps = None
    pictures = []
    current = []
    has_slice = has_idr = False
    for unit in split_units(stream):
        kind = unit[0] & 0x1f
        is_slice = kind in (NAL_SLICE, NAL_IDR)
        opens = (len(unit) > 1 and unit[1] & 0x80 != 0) if is_slice else kind > NAL_IDR
        if has_slice and opens:
            pictures.append((b"".join(START_CODE + part for part in current), has_idr))
            current = []
            has_slice = has_idr = False
        if kind == NAL_SPS:
            if sps is not None and sps != unit:
                raise ClipError("the stream changes its sequence parameters")
            sps = unit
        elif kind == NAL_PPS:
            if pps is not None and pps != unit:
                raise ClipError("the stream changes its picture parameters")
            pps = unit
        elif kind != NAL_DELIMITER:
            current.append(unit)
            has_slice = has_slice or is_slice
            has_idr = has_idr or kind == NAL_IDR
    if has_slice:
        pictures.append((b"".join(START_CODE + part for part in current), has_idr))
    if sps is None or pps is None:
        raise ClipError("no sequence and picture parameter sets")
    if not pictures or not pictures[0][1]:
        raise ClipError("the stream does not start with a key frame")
    if any(key for _, key in pictures[1:]):
        raise ClipError("more than one key frame: the clip cannot start again in the middle")
    return sps, pps, pictures


def pcm_tone_frame(position, samples=352):
    """One frame of the harness's tone: 16 bits big-endian, two channels, from `position`."""
    out = bytearray()
    for i in range(samples):
        value = round(6000 * math.sin(2 * math.pi * 440 * ((position + i) % SAMPLE_RATE)
                                      / SAMPLE_RATE))
        out += struct.pack(">hh", value, value)
    return bytes(out)


def read_frames(data):
    """The frames of an audio.frames file: each behind its length on four bytes."""
    frames = []
    at = 0
    while at + 4 <= len(data):
        (length,) = struct.unpack(">i", data[at:at + 4])
        if length <= 0 or at + 4 + length > len(data):
            raise ClipError("frame of %d bytes at byte %d" % (length, at))
        frames.append(data[at + 4:at + 4 + length])
        at += 4 + length
    if at != len(data):
        raise ClipError("%d bytes left over behind the last frame" % (len(data) - at))
    return frames


def write_recording(out_dir, parts, fps, lead_ms, audio=None, audio_lead_ms=160.0):
    """Writes the session and returns what it holds, for whoever checks a replay against it.

    parts: [(clip_bytes, seconds)]. audio: None, ("PCM", 352, None) for the tone, or
    ("AAC_ELD", 480, [frames]).
    """
    os.makedirs(out_dir, exist_ok=True)
    video = bytearray()
    index = ["frame,arrival_ms,sender_ms,transit_ms,bytes,key"]
    count = 0
    formats = 0
    for clip, seconds in parts:
        sps, pps, pictures = read_clip(clip)
        video += START_CODE + sps + START_CODE + pps
        formats += 1
        for i in range(round(seconds * fps)):
            annex_b, key = pictures[i % len(pictures)]
            arrival = count * 1000.0 / fps
            index.append("%d,%.3f,%.3f,%.3f,%d,%d" % (
                count, arrival, SENDER_CLOCK_MS + arrival + lead_ms, -lead_ms, len(annex_b),
                1 if key else 0))
            video += annex_b
            count += 1
    with open(os.path.join(out_dir, "video.h264"), "wb") as out:
        out.write(video)
    with open(os.path.join(out_dir, "video-frames.csv"), "w") as out:
        out.write("\n".join(index) + "\n")
    frames = 0
    if audio is not None:
        codec, samples, given = audio
        wanted = int(count / fps * SAMPLE_RATE / samples)
        if given is not None and len(given) < wanted:
            raise ClipError("%d audio frames for %d wanted" % (len(given), wanted))
        stream = bytearray()
        lines = ["# %s %d Hz, 2 ch, %d samples per frame" % (codec, SAMPLE_RATE, samples),
                 "position,arrival_ms,due_ms,lead_ms,bytes"]
        for i in range(wanted):
            payload = given[i] if given is not None else pcm_tone_frame(i * samples, samples)
            arrival = i * samples * 1000.0 / SAMPLE_RATE
            stream += struct.pack(">i", len(payload)) + payload
            lines.append("%d,%.3f,%.3f,%.3f,%d" % (
                i * samples, arrival, SENDER_CLOCK_MS + arrival + audio_lead_ms, audio_lead_ms,
                len(payload)))
        with open(os.path.join(out_dir, "audio.frames"), "wb") as out:
            out.write(stream)
        with open(os.path.join(out_dir, "audio-frames.csv"), "w") as out:
            out.write("\n".join(lines) + "\n")
        frames = wanted
    return {"pictures": count, "formats": formats, "audio_frames": frames}


def main(argv):
    parser = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    parser.add_argument("out_dir")
    parser.add_argument("parts", nargs="+", metavar="CLIP.h264:SECONDS")
    parser.add_argument("--fps", type=float, default=30)
    parser.add_argument("--lead-ms", type=float, default=100)
    parser.add_argument("--audio-lead-ms", type=float, default=160)
    sound = parser.add_mutually_exclusive_group()
    sound.add_argument("--pcm-tone", action="store_true")
    sound.add_argument("--aac-eld", metavar="FILE.frames")
    options = parser.parse_args(argv)
    try:
        parts = []
        for part in options.parts:
            path, _, seconds = part.rpartition(":")
            if not path or float(seconds) <= 0:
                parser.error("%s is not CLIP.h264:SECONDS" % part)
            with open(path, "rb") as clip:
                parts.append((clip.read(), float(seconds)))
        audio = None
        if options.pcm_tone:
            audio = ("PCM", 352, None)
        elif options.aac_eld:
            with open(options.aac_eld, "rb") as frames:
                audio = ("AAC_ELD", 480, read_frames(frames.read()))
        made = write_recording(options.out_dir, parts, options.fps, options.lead_ms, audio,
                               options.audio_lead_ms)
    except (ClipError, OSError, ValueError) as failure:
        print("Cannot make the recording: %s" % failure, file=sys.stderr)
        return 1
    print("%s: %d pictures behind %d announcements of a format, %d audio frames" % (
        options.out_dir, made["pictures"], made["formats"], made["audio_frames"]))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
