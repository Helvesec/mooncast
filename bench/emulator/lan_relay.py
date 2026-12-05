#!/usr/bin/env python3
"""Relay between a sender on the network and the receiver inside the bench's emulator.

The emulator's redirections (forward.sh) listen on 127.0.0.1 only, so a sender on the LAN,
a real Mac for instance, cannot reach them. This relay listens on a LAN address of this Mac,
on the same port numbers the receiver names in its replies, and passes everything on to
127.0.0.1:

  TCP 7100  control; a PROXY protocol v1 line is written first, so that the receiver knows
            the address of the real sender (bench option TRUST_PROXY_HEADER) and can send
            its timing requests and resend requests there
  TCP 7101  events
  TCP 7102  screen stream
  UDP 7103  audio data
  UDP 7104  audio control (synchronisation, frames sent again; requests go back the same way)
  UDP 7105  timing

Usage: lan_relay.py LISTEN_ADDRESS [--announce-as ADDRESS] [--target 127.0.0.1]

--announce-as replaces the sender's address in the PROXY line: needed only when the sender's
address means something else inside the emulator (a sender on 127.0.0.1 is 10.0.2.2 there).

Only the standard library is used. It runs until interrupted (Ctrl-C or SIGTERM).
"""
import argparse
import os
import select
import signal
import socket
import sys
import threading
import time

# 7100-7105, unless the bench was given another control port (env.sh exports it).
CONTROL_PORT = int(os.environ.get("BENCH_CONTROL_PORT", "7100"))
TCP_PORTS = (CONTROL_PORT, CONTROL_PORT + 1, CONTROL_PORT + 2)
UDP_PORTS = (CONTROL_PORT + 3, CONTROL_PORT + 4, CONTROL_PORT + 5)
UDP_IDLE_SECONDS = 60
stopping = threading.Event()


def log(message):
    print(time.strftime("%H:%M:%S"), message, flush=True)


def pump(source, sink):
    """Copies one direction of a TCP connection until it ends, then ends the other side."""
    try:
        while True:
            data = source.recv(65536)
            if not data:
                break
            sink.sendall(data)
    except OSError:
        pass
    finally:
        for end in (source, sink):
            try:
                end.shutdown(socket.SHUT_RDWR)
            except OSError:
                pass
            end.close()


def serve_tcp(listener, port, target, announce_as):
    while not stopping.is_set():
        try:
            client, peer = listener.accept()
        except OSError:
            return
        try:
            upstream = socket.create_connection((target, port), timeout=5)
        except OSError as failure:
            log(f"tcp {port}: {peer[0]} refused, the receiver does not answer ({failure})")
            client.close()
            continue
        upstream.settimeout(None)
        for end in (client, upstream):
            end.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
        if port == CONTROL_PORT:
            local = client.getsockname()
            source = announce_as or peer[0]
            upstream.sendall(
                f"PROXY TCP4 {source} {local[0]} {peer[1]} {local[1]}\r\n".encode("ascii"))
        log(f"tcp {port}: {peer[0]}:{peer[1]} connected")
        threading.Thread(target=pump, args=(client, upstream), daemon=True).start()
        threading.Thread(target=pump, args=(upstream, client), daemon=True).start()


def serve_udp(listener, port, target):
    """One upstream socket per sender address, so that answers find their way back."""
    upstreams = {}  # sender address -> [socket, last use]
    while not stopping.is_set():
        try:
            readable, _, _ = select.select(
                [listener] + [u[0] for u in upstreams.values()], [], [], 1)
        except (OSError, ValueError):
            break  # The listener was closed: the relay is stopping.
        now = time.monotonic()
        for ready in readable:
            try:
                if ready is listener:
                    data, sender = listener.recvfrom(65536)
                    entry = upstreams.get(sender)
                    if entry is None:
                        up = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
                        up.connect((target, port))
                        entry = upstreams[sender] = [up, now]
                        log(f"udp {port}: {sender[0]}:{sender[1]} sends")
                    entry[1] = now
                    entry[0].send(data)
                else:
                    data = ready.recv(65536)
                    for sender, entry in upstreams.items():
                        if entry[0] is ready:
                            entry[1] = now
                            listener.sendto(data, sender)
                            break
            except OSError:
                continue
        for sender in [s for s, e in upstreams.items() if now - e[1] > UDP_IDLE_SECONDS]:
            upstreams.pop(sender)[0].close()
    for entry in upstreams.values():
        entry[0].close()


def main():
    parser = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    parser.add_argument("listen_address")
    parser.add_argument("--announce-as")
    parser.add_argument("--target", default="127.0.0.1")
    options = parser.parse_args()

    sockets = []
    try:
        for port in TCP_PORTS:
            listener = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
            listener.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
            listener.bind((options.listen_address, port))
            listener.listen(8)
            sockets.append(listener)
            threading.Thread(target=serve_tcp, daemon=True,
                             args=(listener, port, options.target, options.announce_as)).start()
        for port in UDP_PORTS:
            listener = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            listener.bind((options.listen_address, port))
            sockets.append(listener)
            threading.Thread(target=serve_udp, daemon=True,
                             args=(listener, port, options.target)).start()
    except OSError as failure:
        sys.exit(f"Cannot listen on {options.listen_address}: {failure}")

    signal.signal(signal.SIGTERM, lambda *_: stopping.set())
    log(f"relay on {options.listen_address}, TCP {TCP_PORTS}, UDP {UDP_PORTS} -> {options.target}")
    try:
        while not stopping.is_set():
            time.sleep(0.2)
    except KeyboardInterrupt:
        pass
    stopping.set()
    for listener in sockets:
        listener.close()
    log("relay stopped")


if __name__ == "__main__":
    main()
