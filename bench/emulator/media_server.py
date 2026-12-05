#!/usr/bin/env python3
"""Serves the media of the bench over HTTP, for the receiver's player and for Safari.

Usage: media_server.py ADDRESS PORT DIRECTORY

Python's own "http.server" answers a request for a part of a file with the whole file. A
player that moves in an MP4 asks for parts (Range), and Safari plays no file from a server
that cannot give one; so this serves ranges, and nothing else that http.server does not.

Each request is printed on one line: time, client address, request line, the range asked,
status. The client address tells who fetched: the emulator arrives from this Mac's own
address (its network is translated), Safari as well. A page reports what its video does
with GET /report?..., which is printed like any request and answered 204.

A stream without an end: "live.m3u8" asked for in a directory that holds "vod.m3u8" is
that playlist given out as a live stream gives its own, a window of LIVE_WINDOW segments
that slides as time passes (see live_playlist). The stream starts when it is first asked
for, and starts again when nobody asked for LIVE_IDLE_SECONDS.

A file that starts as a playlist is typed as one whatever its name, as a server of
streams types the playlist it gives under an address without ".m3u8".

A link that leads elsewhere: a name that is no file, beside a file of that name followed
by ".redirect", is answered 302 with the address that file holds on its first line,
relative to the name or not, as the address of a video that is kept on another server is.
"""
import http.server
import os
import re
import sys
import threading
import time

PLAYLIST_TYPE = "application/vnd.apple.mpegurl"
LIVE_WINDOW = 3
LIVE_IDLE_SECONDS = 15
# When each live stream started and was last asked for, by the directory of its playlist.
live_streams = {}
live_lock = threading.Lock()


def live_window(segments, elapsed, window=LIVE_WINDOW):
    """(first, count, ended): which of `segments`, a list of durations, the playlist of a
    live stream names `elapsed` seconds after it started. It starts with `window`
    segments; each further one is named once the time of those before it has passed
    since; the oldest leaves so that `window` stay. Once the last is named the stream
    has ended."""
    available = min(window, len(segments))
    passed = 0.0
    while available < len(segments) and passed + segments[available - window] <= elapsed:
        passed += segments[available - window]
        available += 1
    return max(0, available - window), min(window, available), available == len(segments)


def live_playlist(vod, elapsed):
    """The media playlist `vod` (text) as a live stream gives it after `elapsed` seconds."""
    target = re.search(r"^#EXT-X-TARGETDURATION:(\d+)", vod, re.M)
    segments = re.findall(r"^#EXTINF:([\d.]+),.*\n(?!#)(\S+)", vod, re.M)
    first, count, ended = live_window([float(length) for length, _ in segments], elapsed)
    lines = ["#EXTM3U", "#EXT-X-VERSION:3",
             "#EXT-X-TARGETDURATION:%s" % (target.group(1) if target else 2),
             "#EXT-X-MEDIA-SEQUENCE:%d" % first]
    for length, name in segments[first:first + count]:
        lines += ["#EXTINF:%s," % length, name]
    if ended:
        lines.append("#EXT-X-ENDLIST")
    return "\n".join(lines) + "\n"


class Handler(http.server.SimpleHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    extensions_map = dict(http.server.SimpleHTTPRequestHandler.extensions_map, **{
        ".m3u8": PLAYLIST_TYPE,
        ".ts": "video/mp2t",
        ".mp4": "video/mp4",
        ".m4s": "video/iso.segment",
        ".m4v": "video/x-m4v",
        ".mov": "video/quicktime",
        ".m4a": "audio/mp4",
        ".aac": "audio/aac",
        ".mp3": "audio/mpeg",
        ".wav": "audio/wav",
        ".aiff": "audio/aiff",
        ".flac": "audio/flac",
        ".vtt": "text/vtt",
    })

    def do_GET(self):
        if self.path.startswith("/report"):
            self.send_response(204)
            self.send_header("Content-Length", "0")
            self.end_headers()
            return
        self.serve(body=True)

    def do_HEAD(self):
        self.serve(body=False)

    def serve(self, body):
        path = self.translate_path(self.path)
        if os.path.isdir(path):
            path = os.path.join(path, "index.html")
        if os.path.basename(path) == "live.m3u8" and not os.path.exists(path):
            self.serve_live(os.path.dirname(path), body)
            return
        if not os.path.isfile(path):
            elsewhere = self.elsewhere(path)
            if elsewhere is None:
                self.send_error(404)
                return
            self.send_response(302)
            self.send_header("Location", elsewhere)
            self.send_header("Content-Length", "0")
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            return
        size = os.path.getsize(path)
        first, last = 0, size - 1
        asked = re.fullmatch(r"bytes=(\d*)-(\d*)", self.headers.get("Range", ""))
        partial = bool(asked) and (asked.group(1) or asked.group(2))
        if partial:
            if asked.group(1):
                first = int(asked.group(1))
                if asked.group(2):
                    last = min(int(asked.group(2)), size - 1)
            else:
                first = max(0, size - int(asked.group(2)))
            if first > last:
                self.send_response(416)
                self.send_header("Content-Range", f"bytes */{size}")
                self.send_header("Content-Length", "0")
                self.end_headers()
                return
        self.send_response(206 if partial else 200)
        self.send_header("Content-Type", self.type_of(path))
        self.send_header("Accept-Ranges", "bytes")
        self.send_header("Content-Length", str(last - first + 1))
        if partial:
            self.send_header("Content-Range", f"bytes {first}-{last}/{size}")
        # A page of the bench changes between runs; nothing here is worth keeping.
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        if not body:
            return
        with open(path, "rb") as source:
            source.seek(first)
            left = last - first + 1
            try:
                while left > 0:
                    block = source.read(min(65536, left))
                    if not block:
                        break
                    self.wfile.write(block)
                    left -= len(block)
            except (BrokenPipeError, ConnectionResetError):
                # A player drops a connection when it moves elsewhere in the file.
                self.close_connection = True

    def elsewhere(self, path):
        """Where whoever asks for `path`, which is no file, is sent; None when nowhere."""
        try:
            with open(path + ".redirect", encoding="utf-8") as note:
                return note.readline().strip() or None
        except OSError:
            return None

    def type_of(self, path):
        with open(path, "rb") as source:
            if source.read(7) == b"#EXTM3U":
                return PLAYLIST_TYPE
        return self.guess_type(path)

    def serve_live(self, directory, body):
        try:
            with open(os.path.join(directory, "vod.m3u8"), encoding="utf-8") as source:
                vod = source.read()
        except OSError:
            self.send_error(404)
            return
        now = time.monotonic()
        with live_lock:
            started, asked = live_streams.get(directory, (now, now))
            if now - asked > LIVE_IDLE_SECONDS:
                started = now
            live_streams[directory] = (started, now)
        playlist = live_playlist(vod, now - started).encode("utf-8")
        self.send_response(200)
        self.send_header("Content-Type", PLAYLIST_TYPE)
        self.send_header("Content-Length", str(len(playlist)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        if body:
            self.wfile.write(playlist)

    def log_request(self, code="-", size="-"):
        status = code.value if hasattr(code, "value") else code
        print(f"{time.strftime('%H:%M:%S')} {self.client_address[0]} \"{self.requestline}\" "
              f"range={self.headers.get('Range', '-')} "
              f"agent={self.headers.get('User-Agent', '-')[:40]!r} {status}", flush=True)

    def log_message(self, format, *args):
        print(f"{time.strftime('%H:%M:%S')} {self.client_address[0]} {format % args}",
              flush=True)


def main():
    if len(sys.argv) != 4:
        print(__doc__, file=sys.stderr)
        sys.exit(2)
    address, port, directory = sys.argv[1], int(sys.argv[2]), sys.argv[3]
    os.chdir(directory)
    server = http.server.ThreadingHTTPServer((address, port), Handler)
    server.daemon_threads = True
    print(f"Serving {directory} at http://{address}:{port}/", flush=True)
    server.serve_forever()


if __name__ == "__main__":
    main()
