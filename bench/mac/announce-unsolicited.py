#!/usr/bin/env python3
"""Annonce répétée de services DNS-SD pour un récepteur qui tourne sur un autre hôte.

Cet hôte n'écoute rien : il envoie, à intervalle régulier, des réponses mDNS non sollicitées
(PTR, SRV, TXT, A) vers le groupe multicast. Un pare-feu qui refuse toute entrée ne gêne donc
pas, et les enregistrements à durée courte sont rafraîchis avant d'expirer. À l'arrêt
(SIGTERM), des « adieux » à durée nulle retirent les services.

Usage : announce-unsolicited.py <fichier announce.tsv> <nom d'hôte .local> <IPv4 du récepteur>
                                <IPv4 locale d'envoi> [période en secondes]
Chaque ligne du fichier : ANNOUNCE <tab> type <tab> instance <tab> port <tab> clé=valeur ...
"""
import signal
import socket
import struct
import sys
import time

GROUP = ("224.0.0.251", 5353)
FLUSH = 0x8000


def name(labels):
    out = b""
    for label in labels:
        raw = label.encode("utf-8")
        out += bytes([len(raw)]) + raw
    return out + b"\x00"


def record(owner, rtype, rclass, ttl, rdata):
    return owner + struct.pack(">HHIH", rtype, rclass, ttl, len(rdata)) + rdata


def packet(services, host, address, alive):
    host_name = name(host.split("."))
    long_ttl = 4500 if alive else 0
    short_ttl = 120 if alive else 0
    records = [record(host_name, 1, 1 | FLUSH, short_ttl, socket.inet_aton(address))]
    for service_type, instance, port, txt in services:
        type_name = name(service_type.split(".") + ["local"])
        instance_name = name([instance] + service_type.split(".") + ["local"])
        records.append(record(type_name, 12, 1, long_ttl, instance_name))
        records.append(record(instance_name, 33, 1 | FLUSH, short_ttl,
                              struct.pack(">HHH", 0, 0, port) + host_name))
        body = b"".join(bytes([len(item)]) + item for item in (t.encode("utf-8") for t in txt))
        records.append(record(instance_name, 16, 1 | FLUSH, long_ttl, body or b"\x00"))
    return struct.pack(">HHHHHH", 0, 0x8400, 0, len(records), 0, 0) + b"".join(records)


def main():
    table, host, address, local = sys.argv[1:5]
    period = float(sys.argv[5]) if len(sys.argv) > 5 else 10.0
    services = []
    for line in open(table, encoding="utf-8"):
        fields = line.rstrip("\n").split("\t")
        if fields[0] == "ANNOUNCE":
            services.append((fields[1], fields[2], int(fields[3]), fields[4:]))
    out = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    out.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    if hasattr(socket, "SO_REUSEPORT"):
        try:
            out.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEPORT, 1)
        except OSError:
            pass
    out.bind(("", 5353))
    out.setsockopt(socket.IPPROTO_IP, socket.IP_MULTICAST_TTL, 255)
    out.setsockopt(socket.IPPROTO_IP, socket.IP_MULTICAST_IF, socket.inet_aton(local))
    running = [True]
    signal.signal(signal.SIGTERM, lambda *_: running.__setitem__(0, False))
    signal.signal(signal.SIGINT, lambda *_: running.__setitem__(0, False))
    print("annonce de", len(services), "service(s) pour", host, "toutes les", period, "s", flush=True)
    while running[0]:
        out.sendto(packet(services, host, address, True), GROUP)
        deadline = time.monotonic() + period
        while running[0] and time.monotonic() < deadline:
            time.sleep(0.2)
    for _ in range(2):
        out.sendto(packet(services, host, address, False), GROUP)
        time.sleep(0.3)
    print("adieux envoyés", flush=True)


if __name__ == "__main__":
    main()
