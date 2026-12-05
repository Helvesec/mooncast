#!/usr/bin/env python3
"""The load of the machine behind the measures of one scenario of the remote bench.

Usage: load.py annotate RESULTS    writes RESULTS/measures.log: the measurement lines of
                                   RESULTS/receiver.log, each with the load of the machine
                                   at the instant the receiver wrote it
       load.py verdict RESULTS LIMIT   prints the loads of the scenario and whether its
                                   measures can be read; exits 4 when they cannot
       load.py stream ROOT LIMIT [MM-DD HH:MM:SS SECONDS]
                                   copies its input, each measurement line of the receiver
                                   followed by the load of the machine when it was written
                                   and, above LIMIT or without a load, by the words that say
                                   it cannot be read; ROOT holds the results of the scenarios
                                   played, the three last words are one instant as the
                                   emulator's log writes it and as the machine counts it
       load.py limit | recheck     prints the load limit, or the seconds to wait before
                                   the last reading, of the test matrix

The emulator draws with the processor of a machine other people use. Its figures are the
receiver's only while that machine is calm: measured on one of 24 processors, the same
session that shows 28 pictures late at a load of 4 to 9 shows 386 late and ends with a
delay of 60 ms when a build of another project takes the load to 13 and 18. So no measure
is given without the load it was taken under, and a scenario played on a machine loaded
past its limit is said to be unreadable.

The rule is the test matrix's (bench/matrix/judge.py, scenario_load): the load of a
scenario is the highest reading of the 1 min average before it, after it and, since that
average lags, once more a while later. Here the readings made while it played count as
well: a scenario of two minutes can be spoilt in its middle by a load that is gone from
the average by its end.

A measurement line read outside a scenario (the log of the emulator, the last line the
status shows) is the same figure and needs the same load: "stream" gives each the reading
a scenario made at that instant, found through that scenario's own clock.txt so that it
is the very load measures.log gives the line, or the load read now for a line just
written, and says so when there is neither: a session played while no scenario read the
load cannot be read.

What files are read:

  meta.txt       "key=value" lines: load_before, load_after, load_later, and the instants
                 the sender started and ended (seconds of the machine's clock)
  load.log       "seconds load" lines, one reading a second while the scenario played
  clock.txt      "MM-DD HH:MM:SS seconds": one instant as the emulator's log writes it and
                 as the machine's clock counts it, read together before the scenario
  receiver.log   what the receiver logged ("MM-DD HH:MM:SS.mmm I/MoonCast(...")
"""
import bisect
import datetime
import os
import re
import sys
import time

MATRIX = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "matrix")
sys.path.insert(0, MATRIX)
# Nothing is written into the worktree of the bench: no compiled copy of the matrix's judge.
sys.dont_write_bytecode = True
import judge  # noqa: E402

MEASURE = re.compile(r"video received=|Player: |Photo: ")
STAMP = re.compile(r"^(\d\d)-(\d\d) (\d\d):(\d\d):(\d\d)(?:\.(\d{3}))?")
UNREADABLE = 4
# A line written that close to the readings of a scenario was written under them (the two
# clocks are matched to the second), and a line that young under the load read now.
NEAR_SECONDS = 2
FRESH_SECONDS = 3


def read_meta(directory):
    meta = {}
    path = os.path.join(directory, "meta.txt")
    if os.path.exists(path):
        with open(path, encoding="utf-8") as lines:
            for line in lines:
                key, equals, value = line.rstrip("\n").partition("=")
                if equals:
                    meta[key] = value
    return meta


def read_samples(directory):
    """[(seconds, load)] in the order they were read."""
    samples = []
    path = os.path.join(directory, "load.log")
    if os.path.exists(path):
        with open(path, encoding="utf-8") as lines:
            for line in lines:
                words = line.split()
                try:
                    samples.append((float(words[0]), float(words[1])))
                except (IndexError, ValueError):
                    continue  # a line cut short by the end of the scenario
    return samples


def stamp(text):
    """The instant a line of the emulator's log starts with, in a year of no account."""
    found = STAMP.match(text)
    if not found:
        return None
    month, day, hour, minute, second = (int(found.group(i)) for i in range(1, 6))
    millis = int(found.group(6) or 0)
    try:
        return datetime.datetime(2000, month, day, hour, minute, second, millis * 1000)
    except ValueError:
        return None


def load_at(samples, seconds):
    """The last reading made at or before `seconds`, the first one for an earlier instant."""
    if not samples:
        return None
    index = bisect.bisect_right([when for when, _ in samples], seconds) - 1
    return samples[max(index, 0)][1]


def clock_of(words):
    """(guest, host) from "MM-DD HH:MM:SS seconds": one instant as the emulator's log
    writes it and as the machine counts it; (None, None) when that is not what it holds."""
    try:
        guest, host = stamp(" ".join(words[:2])), float(words[2])
    except (IndexError, ValueError):
        return None, None
    return (guest, host) if guest is not None else (None, None)


def read_clock(directory):
    try:
        with open(os.path.join(directory, "clock.txt"), encoding="utf-8") as clock:
            return clock_of(clock.read().split())
    except OSError:
        return None, None


def annotate(directory):
    samples = read_samples(directory)
    guest, host = read_clock(directory)
    written = 0
    with open(os.path.join(directory, "receiver.log"), encoding="utf-8", errors="replace") as log, \
            open(os.path.join(directory, "measures.log"), "w", encoding="utf-8") as out:
        for line in log:
            line = line.rstrip("\r\n")
            if not MEASURE.search(line):
                continue
            when = stamp(line)
            load = None
            if when is not None and guest is not None:
                load = load_at(samples, host + (when - guest).total_seconds())
            out.write("%s | host_load=%s\n" % (line, "?" if load is None else "%.2f" % load))
            written += 1
    return written


def recorded_scenarios(root):
    """(guest, host, samples) of every scenario played under `root` that read the load:
    its clock.txt and its load.log."""
    scenarios = []
    try:
        names = os.listdir(root)
    except OSError:
        names = []
    for name in names:
        directory = os.path.join(root, name)
        guest, host = read_clock(directory)
        samples = read_samples(directory)
        if guest is not None and samples:
            scenarios.append((guest, host, samples))
    return scenarios


def recorded_load(scenarios, when):
    """The load a scenario read at the instant the emulator's log calls `when`, as
    `annotate` gives it to the lines of that scenario; None when none was reading then."""
    for guest, host, samples in scenarios:
        seconds = host + (when - guest).total_seconds()
        if samples[0][0] - NEAR_SECONDS <= seconds <= samples[-1][0] + NEAR_SECONDS:
            return load_at(samples, seconds)
    return None


def load_now():
    """The load of this machine now; from BENCH_LOADAVG_FILE when the tests give one."""
    given = os.environ.get("BENCH_LOADAVG_FILE")
    try:
        if given:
            with open(given, encoding="utf-8") as loadavg:
                return float(loadavg.read().split()[0])
        return os.getloadavg()[0]
    except (OSError, IndexError, ValueError):
        return None


def measured_under(load, limit):
    """What follows a measurement line: the load it was written under, and whether that
    lets it be read."""
    if load is None:
        return ("host_load=?, not read at that instant (no scenario of run.sh played): %s"
                % judge.WORDS[judge.INCONCLUSIVE].split(" (")[0])
    if load > limit:
        return "host_load=%.2f, above the limit of %s: %s" % (
            load, judge.number(limit), judge.WORDS[judge.INCONCLUSIVE])
    return "host_load=%.2f" % load


def stream(root, limit, clock, lines, out):
    scenarios = recorded_scenarios(root)
    guest, host = clock_of(clock)
    for line in lines:
        line = line.rstrip("\r\n")
        if MEASURE.search(line):
            when = stamp(line.lstrip())
            load = None
            if when is not None:
                load = recorded_load(scenarios, when)
            if load is None and when is not None and guest is not None:
                instant = host + (when - guest).total_seconds()
                if abs(time.time() - instant) <= FRESH_SECONDS:
                    load = load_now()
            line = "%s | %s" % (line, measured_under(load, limit))
        out.write(line + "\n")
        out.flush()


def scenario_loads(directory):
    """(before, during, after, later, highest): the readings of a scenario, `during` the
    lowest and highest made while its sender ran; None for what was not read."""
    meta = read_meta(directory)

    def number(name):
        try:
            return float(meta[name])
        except (KeyError, ValueError):
            return None

    started, ended = number("sender_started"), number("sender_ended")
    during = [load for when, load in read_samples(directory)
              if started is not None and ended is not None and started <= when <= ended]
    readings = [judge.scenario_load(meta)] + during
    readings = [reading for reading in readings if reading is not None]
    return (number("load_before"), (min(during), max(during)) if during else None,
            number("load_after"), number("load_later"), max(readings) if readings else None)


def verdict(directory, limit):
    before, during, after, later, highest = scenario_loads(directory)

    def text(value):
        return "?" if value is None else "%.2f" % value

    parts = ["before %s" % text(before)]
    if during:
        parts.append("while it played %s to %s" % (text(during[0]), text(during[1])))
    parts.append("after %s" % text(after))
    if later is not None:
        parts.append("later %s" % text(later))
    print("load:     %s (1 min average of the machine)" % ", ".join(parts))
    if highest is None:
        print("reading:  %s: the load of the machine was not read"
              % judge.WORDS[judge.INCONCLUSIVE])
        return UNREADABLE
    if highest > limit:
        print("reading:  %s: the load reached %s, above the limit of %s of this bench; the"
              " figures of this scenario are not the receiver's" %
              (judge.WORDS[judge.INCONCLUSIVE], text(highest), judge.number(limit)))
        return UNREADABLE
    print("reading:  the load stayed at or under the limit of %s of this bench (highest %s)"
          % (judge.number(limit), text(highest)))
    return 0


def main(argv):
    if len(argv) == 3 and argv[1] == "annotate":
        annotate(argv[2])
        return 0
    if len(argv) == 4 and argv[1] == "verdict":
        return verdict(argv[2], float(argv[3]))
    if len(argv) >= 4 and argv[1] == "stream":
        stream(argv[2], float(argv[3]), argv[4:], sys.stdin, sys.stdout)
        return 0
    if len(argv) == 2 and argv[1] in ("limit", "recheck"):
        thresholds = judge.read_thresholds(os.path.join(MATRIX, "thresholds.conf"))
        print(judge.number(thresholds["load_limit" if argv[1] == "limit"
                                      else "load_recheck_seconds"]))
        return 0
    print(__doc__, file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv))
