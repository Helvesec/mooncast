"""Remux the remote-choice ladder onto the existing audio and subtitle timeline."""
from pathlib import Path
import re
import subprocess
import sys


def timeline(path):
    text = path.read_text()
    target = int(re.search(r"#EXT-X-TARGETDURATION:(\d+)", text).group(1))
    duration = sum(float(value) for value in re.findall(r"#EXTINF:([\d.]+)", text))
    if "#EXT-X-ENDLIST" not in text:
        raise ValueError(f"The fixture is not complete: {path.name}")
    return target, duration


def validate(master):
    """Alternative renditions share a target duration and end within one segment."""
    videos, audio, captions = [], [], []
    for line in master.read_text().splitlines():
        if line and not line.startswith("#"):
            videos.append(master.parent / line)
        elif line.startswith("#EXT-X-MEDIA:"):
            uri = re.search(r'URI="([^"]+)"', line).group(1)
            (audio if "TYPE=AUDIO," in line else captions).append(master.parent / uri)
    if len(videos) != 3 or len(audio) != 2 or len(captions) != 2:
        raise ValueError("The choices fixture needs three heights and two languages")
    schedules = [timeline(path) for path in videos + audio]
    targets = {target for target, _ in schedules}
    ends = [duration for _, duration in schedules + [timeline(path) for path in captions]]
    if targets != {4} or max(ends) - min(ends) > 4 or not 59 <= min(ends) <= 61:
        raise ValueError("Choice renditions must share the 60-second, four-second timeline")


def build(media, ffmpeg):
    output = media / "choices"
    output.mkdir(exist_ok=True)
    for name in ("high", "mid", "low"):
        # Copy just the video: the two sound renditions remain the only audio choices.
        subprocess.run([ffmpeg, "-hide_banner", "-loglevel", "error", "-nostdin", "-y",
                        "-i", str(media / "ladder" / (name + ".m3u8")), "-t", "60",
                        "-map", "0:v:0", "-c:v", "copy", "-an", "-f", "hls",
                        "-hls_time", "4", "-hls_playlist_type", "vod",
                        "-hls_flags", "independent_segments", "-hls_segment_filename",
                        str(output / (name + "-%03d.ts")), str(output / (name + ".m3u8"))],
                       check=True)
    master = media / "sound/choices-ladder.m3u8"
    master.write_bytes(Path(__file__).with_name("track-choices-ladder.m3u8").read_bytes())
    validate(master)


if __name__ == "__main__":
    if len(sys.argv) != 3:
        raise SystemExit("Usage: track_choices_media.py MEDIA_DIRECTORY FFMPEG")
    build(Path(sys.argv[1]), sys.argv[2])
