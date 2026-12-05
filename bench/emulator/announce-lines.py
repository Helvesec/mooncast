#!/usr/bin/env python3
"""Prints the two DNS-SD records of a running receiver, read from its GET /info.

Usage: announce-lines.py HOST PORT [ANNOUNCED_PORT]

The receiver inside the emulator announces itself on the emulator's private network only.
To let a real sender on the LAN find it behind relay.sh, another host has to announce it:
this prints one line per service in the form bench/mac/announce-unsolicited.py reads
(ANNOUNCE, service type, instance name, port, then the TXT entries, tab separated).
"""
import plistlib
import socket
import sys


def info(host, port):
    body = plistlib.dumps({"qualifier": ["txtAirPlay"]}, fmt=plistlib.FMT_BINARY)
    head = ("GET /info RTSP/1.0\r\nCSeq: 1\r\nContent-Type: application/x-apple-binary-plist\r\n"
            f"Content-Length: {len(body)}\r\n\r\n").encode()
    with socket.create_connection((host, port), timeout=5) as link:
        link.sendall(head + body)
        data = b""
        while b"\r\n\r\n" not in data:
            data += link.recv(65536)
        head, _, rest = data.partition(b"\r\n\r\n")
        length = next(int(line.split(b":")[1]) for line in head.split(b"\r\n")
                      if line.lower().startswith(b"content-length"))
        while len(rest) < length:
            rest += link.recv(65536)
    return plistlib.loads(rest[:length])


def lines(document, announced):
    """The two lines of a receiver whose GET /info gave DOCUMENT, announced on ANNOUNCED."""
    record, entries, offset = document["txtAirPlay"], [], 0
    while offset < len(record):
        size = record[offset]
        entries.append(record[offset + 1:offset + 1 + size].decode())
        offset += 1 + size
    txt = dict(entry.split("=", 1) for entry in entries)
    name, device = document["name"], document["deviceID"]
    # The status flags are the receiver's, in both records: one that requires a pairing
    # code says so in both (0x204), and a sender that read 0x4 in one would not ask.
    audio = ["txtvers=1", "vn=65537", "ch=2", "cn=0,1,2,3", "et=0,3,5", "da=true", "md=0,1,2",
             "pw=false", "sr=44100", "ss=16", "sv=false", "tp=UDP", "vs=" + txt["srcvers"],
             "am=" + txt["model"], "sf=" + txt["flags"], "ft=" + txt["features"],
             "pi=" + txt["pi"], "pk=" + txt["pk"]]
    return ["\t".join(["ANNOUNCE", "_airplay._tcp", name, announced] + entries),
            "\t".join(["ANNOUNCE", "_raop._tcp", device.replace(":", "") + "@" + name,
                       announced] + audio)]


def main():
    host, port = sys.argv[1], int(sys.argv[2])
    announced = sys.argv[3] if len(sys.argv) > 3 else str(port)
    for line in lines(info(host, port), announced):
        print(line)


if __name__ == "__main__":
    main()
