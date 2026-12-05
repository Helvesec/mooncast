#!/usr/bin/env python3
"""Tests of announce-lines.py: python3 bench/emulator/test_announce_lines.py

Each test gives the script what a receiver answers to GET /info and reads the two lines
it makes of it. No receiver and no network are needed.
"""
import importlib.util
import os
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
spec = importlib.util.spec_from_file_location("announce_lines",
                                              os.path.join(HERE, "announce-lines.py"))
announce_lines = importlib.util.module_from_spec(spec)
spec.loader.exec_module(announce_lines)


def answer(flags):
    """What GET /info answers, for a receiver whose status flags are FLAGS."""
    entries = ["deviceid=02:00:00:00:0C:01", "features=0x8004293", "model=AppleTV-MoonCast",
               "srcvers=200.54", "flags=" + flags, "pw=false", "pi=0f1e2d3c", "pk=a1b2c3d4"]
    record = b"".join(bytes([len(entry)]) + entry.encode() for entry in entries)
    return {"name": "MoonCast", "deviceID": "02:00:00:00:0C:01", "txtAirPlay": record}


def fields(line):
    return dict(entry.split("=", 1) for entry in line.split("\t")[4:])


class AnnounceLinesTest(unittest.TestCase):
    def test_both_records_are_named_as_the_receiver_names_them(self):
        screen, sound = announce_lines.lines(answer("0x4"), "7100")
        self.assertEqual(["ANNOUNCE", "_airplay._tcp", "MoonCast", "7100"],
                         screen.split("\t")[:4])
        self.assertEqual(["ANNOUNCE", "_raop._tcp", "020000000C01@MoonCast", "7100"],
                         sound.split("\t")[:4])
        self.assertEqual("0x8004293", fields(sound)["ft"])
        self.assertEqual("0f1e2d3c", fields(sound)["pi"])
        self.assertEqual("a1b2c3d4", fields(sound)["pk"])

    def test_the_record_of_sound_says_the_flags_of_the_receiver(self):
        screen, sound = announce_lines.lines(answer("0x4"), "7100")
        self.assertEqual("0x4", fields(screen)["flags"])
        self.assertEqual("0x4", fields(sound)["sf"])
        # A receiver that requires a pairing code says so in both records.
        screen, sound = announce_lines.lines(answer("0x204"), "7100")
        self.assertEqual("0x204", fields(screen)["flags"])
        self.assertEqual("0x204", fields(sound)["sf"])


if __name__ == "__main__":
    unittest.main()
