#!/usr/bin/env python3
"""Serves the media of the bench as media_server.py does, at a pace that changes.

Usage: paced_server.py ADDRESS PORT DIRECTORY FROM-TO:KBITS [FROM-TO:KBITS ...]

A player of a live stream with several qualities chooses one from how fast its pieces
arrive, and changes when that changes. On the bench the network is as fast as this Mac
and never changes; this makes it slow for a while. From FROM to TO seconds after the first
request, everything that is sent, all connections together, leaves at KBITS kilobits a
second at most; outside these windows it leaves as fast as it can. "0-25:600 60-80:600"
is a network that is slow for 25 s, fast for 35 s and slow again for 20 s.

Requests are printed as media_server.py prints them, and a line says when each window
opens and closes.
"""
import http.server
import os
import sys
import threading
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import media_server  # noqa: E402


class Pace:
    """What may be sent now: a share of KBITS for each window, nothing held outside."""

    def __init__(self, windows):
        self.windows = windows
        self.lock = threading.Lock()
        self.started = None
        self.allowed_at = 0.0
        self.said = None

    def wait_for(self, count):
        with self.lock:
            now = time.monotonic()
            if self.started is None:
                self.started = now
            since = now - self.started
            rate = None
            for first, last, kbits in self.windows:
                if first <= since < last:
                    rate = kbits * 1000 / 8
            if rate != self.said:
                self.said = rate
                print(f"{time.strftime('%H:%M:%S')} pace: "
                      + ("as fast as it goes" if rate is None else f"{rate * 8 / 1000:.0f} kbit/s")
                      + f" from {since:.1f} s", flush=True)
            if rate is None:
                self.allowed_at = now
                return 0.0
            # Each block waits for the time the ones before it took at this rate.
            start = max(now, self.allowed_at)
            self.allowed_at = start + count / rate
            return start - now


class PacedFile:
    """The connection's output, sent in small blocks that each wait their turn."""

    def __init__(self, raw, pace):
        self.raw = raw
        self.pace = pace

    def write(self, data):
        view = memoryview(data)
        for at in range(0, len(view), 4096):
            block = view[at:at + 4096]
            wait = self.pace.wait_for(len(block))
            if wait > 0:
                time.sleep(wait)
            self.raw.write(block)
        return len(view)

    def __getattr__(self, name):
        return getattr(self.raw, name)


def main():
    if len(sys.argv) < 5:
        print(__doc__, file=sys.stderr)
        sys.exit(2)
    address, port, directory = sys.argv[1], int(sys.argv[2]), sys.argv[3]
    windows = []
    for window in sys.argv[4:]:
        span, kbits = window.split(":")
        first, last = span.split("-")
        windows.append((float(first), float(last), float(kbits)))
    pace = Pace(windows)

    class Handler(media_server.Handler):
        def setup(self):
            super().setup()
            self.wfile = PacedFile(self.wfile, pace)

    os.chdir(directory)
    server = http.server.ThreadingHTTPServer((address, port), Handler)
    server.daemon_threads = True
    print(f"Serving {directory} at http://{address}:{port}/, paced {sys.argv[4:]}", flush=True)
    server.serve_forever()


if __name__ == "__main__":
    main()
