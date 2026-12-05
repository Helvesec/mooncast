#!/usr/bin/env python3
"""Judges the scenarios of the test matrix and draws its table.

Usage: judge.py judge SCENARIO_DIR THRESHOLDS   writes SCENARIO_DIR/row.tsv, prints the row
       judge.py table RUN_DIR                   prints the Markdown table of a run; exits
                                                0 when every scenario passed, 1 when one
                                                failed, 2 when none failed but one is
                                                inconclusive

bench/matrix.sh plays each scenario and leaves in its directory:

  meta.txt          "key=value" lines: what was played and what is expected (see KINDS)
  receiver.log      what the receiver logged meanwhile: the application's logcat
                    ("MM-DD HH:MM:SS.mmm I/MoonCast( pid): ...") or the JVM
                    receiver's output ("HH:MM:SS.mmm ...")
  sender-NAME.log   what each test sender printed, and sender-NAME.exit, its status
  shots.tsv         one line per screenshot: name, size, digest, box of what is not black
  audio-flinger.txt the state of the device's mixer afterwards (see sound_level.py)

Nothing here measures: every figure is read from those files. A scenario fails when a
figure is past its threshold (thresholds.conf) or when something expected is missing; a
failure on a machine loaded past "load_limit" is reported as inconclusive instead, since a
busy host makes the emulator late whatever the receiver does.
"""
import math
import os
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import judge_formats  # noqa: E402
import sound_level  # noqa: E402

PASS, FAIL, INCONCLUSIVE, SKIPPED = "pass", "fail", "inconclusive", "skipped"
# What a device cannot play and said so to the sender, as it must: no failure of the
# receiver, and no success of the format either (the "formats" family, judge_formats.py,
# where a format that every device plays and that is refused is a failure).
REFUSED = "refused"
WORDS = {PASS: "réussi", FAIL: "ÉCHEC", INCONCLUSIVE: "non concluant (machine chargée)",
         SKIPPED: "non joué", REFUSED: "refusé proprement"}
REQUIRED = [
    "load_limit", "load_recheck_seconds", "mirror.first_picture_ms_max", "mirror.skipped_pct_max",
    "mirror.start_overdue_ms_max", "mirror.overdue_pct_max", "mirror.undecoded_max", "mirror.pending_max",
    "mirror.box_tolerance_px", "audio.underruns_max", "audio.error_ms_max",
    "audio.unplayed_pct_max", "audio.delay_ms_max", "audio.level_check",
    "audio.level_tolerance_db", "loss.delay_ms_max",
    "loss.resend_lost_max", "link.loaded_ms_max", "link.first_picture_ms_max",
    "link.advance_share_min", "link.advance_share_max", "photo.box_tolerance_px",
    "format.first_picture_ms_max", "format.refusal_ms_max", "format.level_tolerance_db",
]

LINE = re.compile(r"^(?:\d\d-\d\d )?(\d\d):(\d\d):(\d\d)\.(\d{3}) "
                  r"(?:[VDIWEF]/[^(]*\(\s*\d+\): )?(?:! )?(.*)$")
STATS = re.compile(r"video received=(\d+) decoded=(\d+) shown=(\d+) skipped=(\d+) "
                   r"overdue=(\d+) queue=(\d+) .*\| audio played=(\d+) lost=(\d+) "
                   r"underruns=(\d+) error_ms=(\S+) \| delay_ms=(-?\d+)")
LASTED = re.compile(r"Session lasted [\d.]+ s: (\d+) video frames \((\d+) key\), "
                    r"(\d+) audio frames \((\d+) lost\)")
HANDOVER = re.compile(r"handover_ms min=(-?[\d.]+) median=(-?[\d.]+) max=(-?[\d.]+) n=\d+")
PROCESS = re.compile(r"^\d\d-\d\d [\d:.]+ [VDIWEF]/[^(]*\(\s*(\d+)\): ")
AUDIO_STREAM = re.compile(r"^Audio stream: (\S+) (\d+) Hz, \d+ ch, (\d+) samples per frame")
AUDIO_CLOSED = re.compile(r"Audio stream closed: (\d+) frames, (\d+) recovered, (\d+) lost")
MEASURES = re.compile(r"Player: (?:.*, )?state=(\w+) position=([\d.]+) s duration=.*? "
                      r"video=(\d+x\d+) buffered=\d+% screen=(.*)$")
READING = re.compile(r"^t\+(\d+) s: position (\S+) of (\S+), rate (\S+), ready (\S+)$")
EVENT = re.compile(r"^event: (\S+) (\S+)(?: \((.*)\))?$")
PHOTO = re.compile(r"Photo: .* shown as (\d+)x(\d+) in a frame of (\d+)x(\d+)")


class ThresholdError(Exception):
    pass


def read_thresholds(path):
    values = {}
    with open(path, encoding="utf-8") as lines:
        for number, line in enumerate(lines, 1):
            line = line.split("#", 1)[0].strip()
            if not line:
                continue
            name, equals, value = line.partition("=")
            try:
                if not equals:
                    raise ValueError
                values[name.strip()] = float(value)
            except ValueError:
                raise ThresholdError("%s line %d is not \"name = number\"" % (path, number))
    missing = [name for name in REQUIRED if name not in values]
    if missing:
        raise ThresholdError("%s lacks %s" % (path, ", ".join(missing)))
    return values


def read_log(text):
    """[(seconds of the day, message)] for every line that starts with a time."""
    lines = []
    for raw in text.splitlines():
        match = LINE.match(raw.rstrip("\r"))
        if match:
            hours, minutes, seconds, millis, message = match.groups()
            lines.append((int(hours) * 3600 + int(minutes) * 60 + int(seconds)
                          + int(millis) / 1000.0, message))
    return lines


def elapsed(start, end):
    """Seconds from one time of day to a later one, across midnight if need be."""
    return (end - start) % 86400


class Stats:
    """One measurement line of the application."""

    def __init__(self, match):
        (self.received, self.decoded, self.shown, self.skipped, self.overdue, self.queue,
         self.played, self.lost, self.underruns) = (int(match.group(i)) for i in range(1, 10))
        self.error_ms = None if match.group(10) == "unknown" else float(match.group(10))
        self.delay_ms = int(match.group(11))
        # Hand-overs of the interval against their deadlines: (median, latest), or None
        # when no picture was handed over in it.
        handover = HANDOVER.search(match.string)
        self.handover = (float(handover.group(2)), float(handover.group(3))) if handover \
            else None


class Session:
    """What the receiver logged from one session opening to the next."""

    def __init__(self, name):
        self.name = name
        self.formats = []
        self.codec = None
        self.frame_seconds = None
        self.undecodable = 0
        self.started = None
        self.sound_ended = None
        self.periodic = []
        self.ended = None
        self.lasted = None
        self.audio_closed = None

    def last_stats(self):
        if self.ended is not None:
            return self.ended
        return self.periodic[-1][1] if self.periodic else None


def read_sessions(lines):
    sessions = []
    current = None
    for time, message in lines:
        opened = re.match(r"Session opened by (.*) \([^()]*\)$", message)
        if opened or message == "Session opened":
            current = Session(opened.group(1) if opened else None)
            sessions.append(current)
            continue
        if current is None:
            continue
        if message.startswith("Screen format: "):
            current.formats.append(message[len("Screen format: "):])
        elif AUDIO_STREAM.match(message):
            codec, rate, samples = AUDIO_STREAM.match(message).groups()
            current.codec = codec
            current.frame_seconds = int(samples) / float(rate)
        elif message == "Sender started streaming":
            current.started = time
        elif message.startswith("An audio frame could not be decoded"):
            current.undecodable += 1
        elif AUDIO_CLOSED.search(message):
            current.audio_closed = tuple(int(x) for x in AUDIO_CLOSED.search(message).groups())
            current.sound_ended = time
        elif LASTED.search(message):
            current.lasted = tuple(int(x) for x in LASTED.search(message).groups())
        else:
            stats = STATS.search(message)
            if stats and message.startswith("Session ended: "):
                current.ended = Stats(stats)
            elif stats:
                current.periodic.append((time, Stats(stats)))
    return sessions


class Sender:
    """What one test sender printed, and how it ended."""

    def __init__(self, text, status):
        self.status = status
        self.pictures = self.audio = self.withheld = self.resent = None
        self.dropped = "The receiver dropped the session" in text
        self.photo_sent = "Photo sent: " in text
        self.events = []
        self.readings = []
        for line in text.splitlines():
            line = line.strip()
            if line.startswith("Sent "):
                pictures = re.search(r"Sent (\d+) pictures", line)
                audio = re.search(r"(\d+) audio frames \((\d+) withheld", line)
                resent = re.search(r"(\d+) sent again", line)
                self.pictures = int(pictures.group(1)) if pictures else 0
                self.audio = int(audio.group(1)) if audio else 0
                self.withheld = int(audio.group(2)) if audio else 0
                self.resent = int(resent.group(1)) if resent else 0
            event = EVENT.match(line)
            if event:
                self.events.append(event.groups())
            reading = READING.match(line)
            if reading:
                second, position, _, rate, ready = reading.groups()
                self.readings.append((int(second),
                                      None if position == "null" else float(position),
                                      None if rate == "null" else float(rate),
                                      ready == "true"))

    def saw(self, state, reason=None):
        return any(event[1] == state and (reason is None or event[2] == reason)
                   for event in self.events)


class Scenario:
    def __init__(self, directory):
        self.directory = directory
        self.meta = {}
        for line in self._text("meta.txt").splitlines():
            name, equals, value = line.partition("=")
            if equals:
                self.meta[name.strip()] = value.strip()
        self.mode = self.meta.get("mode", "app")
        log = self._text("receiver.log")
        self.lines = read_log(log)
        # The process that wrote the log: the mixer names the tracks it plays by it.
        writers = [PROCESS.match(line) for line in log.splitlines()]
        self.pid = next((int(writer.group(1)) for writer in writers if writer), None)
        self.mixer = self._text("audio-flinger.txt")
        self.sessions = read_sessions(self.lines)
        self.shots = {}
        for line in self._text("shots.tsv").splitlines():
            fields = line.split("\t")
            if len(fields) == 4:
                self.shots[fields[0]] = fields[1:]

    def _text(self, name):
        try:
            with open(os.path.join(self.directory, name), encoding="utf-8",
                      errors="replace") as file:
                return file.read()
        except OSError:
            return ""

    def sender(self, name):
        status = self._text("sender-%s.exit" % name).strip()
        return Sender(self._text("sender-%s.log" % name),
                      int(status) if re.fullmatch(r"-?\d+", status) else None)

    def session(self, name, index, count):
        # The controlled senders open in scenario order. An unexpected opening leaves
        # anonymous sessions ambiguous. Older logs carry the test sender's name.
        if len(self.sessions) == count and all(session.name is None for session in self.sessions):
            return self.sessions[index]
        found = [session for session in self.sessions if name and session.name == name]
        return found[-1] if found else None

    def said(self, pattern):
        """The time of the first line that matches, or None."""
        for time, message in self.lines:
            if re.search(pattern, message):
                return time
        return None

    def numbers(self, name):
        text = self.meta.get(name, "")
        return [part for part in text.split(",") if part]


class Report:
    def __init__(self):
        self.figures = []
        self.failures = []
        # "refused" when what was handed over was refused as it must be: see REFUSED.
        self.outcome = None
        # True when a failure is one a busy machine cannot make: it is not inconclusive.
        self.certain = False

    def figure(self, text):
        self.figures.append(text)

    def fail(self, text):
        self.failures.append(text)

    def check(self, held, text):
        if not held:
            self.fail(text)
        return held


def allowed(count, percent):
    return int(math.ceil(count * percent / 100.0))


def number(value):
    """A threshold as it is written: 1500, not 1500.0."""
    return "%g" % value


# ---- Sessions: mirroring and sound ------------------------------------------------------

def check_sender_done(report, sender, label=""):
    if sender.status is None:
        report.fail(label + "l'émetteur n'a pas fini")
        return False
    if sender.status != 0 or sender.pictures is None:
        report.fail(label + "l'émetteur s'est arrêté sur un échec (code %d%s)" % (
            sender.status, ", session fermée par le récepteur" if sender.dropped else ""))
        return False
    return True


def check_session(report, th, scenario, session, sender, fps, sizes, codec, loss, label=""):
    """One session of a scenario against what its sender sent. sizes: the formats expected
    in order, [] for sound alone. codec: the encoding expected, None for no sound. loss:
    None, "resend" or "noresend"."""
    if session is None:
        report.fail(label + "aucune session ne correspond au scénario")
        return
    if session.formats != sizes:
        report.fail(label + "formats d'image annoncés %s au lieu de %s" % (
            ", ".join(session.formats) or "aucun", ", ".join(sizes) or "aucun"))
    if session.codec != codec:
        report.fail(label + "son annoncé en %s au lieu de %s" % (session.codec, codec))
    if scenario.mode == "jvm":
        check_recorded(report, th, session, sender, loss, label)
        return
    stats = session.last_stats()
    if stats is None:
        report.fail(label + "aucune ligne de mesures de la session")
        return
    if sizes:
        check_pictures(report, th, session, stats, sender, fps, label)
    else:
        report.check(stats.received == 0, label + "%d images reçues pour un son seul"
                     % stats.received)
    if codec is not None:
        check_sound(report, th, stats, sender, loss, label)
        check_heard(report, th, scenario, session, stats, sender, label)


def check_recorded(report, th, session, sender, loss, label):
    """The JVM receiver: every picture and frame sent is in its record of the session."""
    if session.lasted is None:
        report.fail(label + "session sans bilan (\"Session lasted\")")
        return
    video, _, audio, lost = session.lasted
    recovered = session.audio_closed[1] if session.audio_closed else 0
    report.figure(label + "images %d/%d, trames de son %d/%d (%d perdues, %d renvoyées)" % (
        video, sender.pictures, audio, sender.audio, lost, recovered))
    report.check(video == sender.pictures, label + "%d images reçues pour %d envoyées"
                 % (video, sender.pictures))
    report.check(audio == sender.audio, label + "%d trames de son comptées pour %d envoyées"
                 % (audio, sender.audio))
    check_losses(report, th, sender, lost, recovered, loss, 0, label)


def check_losses(report, th, sender, lost, recovered, loss, budget, label):
    if loss is not None:
        report.check(sender.withheld > 0, label + "l'émetteur n'a retenu aucune trame")
    if loss == "noresend":
        # The last frames withheld have no frame behind them to show the hole.
        report.check(sender.withheld - 3 <= lost <= sender.withheld + budget,
                     label + "%d trames perdues pour %d retenues sans renvoi"
                     % (lost, sender.withheld))
        report.check(sender.resent == 0, label + "%d trames renvoyées malgré tout"
                     % sender.resent)
    elif loss == "resend":
        report.check(sender.resent >= sender.withheld - 3,
                     label + "%d trames renvoyées pour %d retenues"
                     % (sender.resent, sender.withheld))
        if recovered is not None:
            report.check(recovered >= sender.withheld - 3,
                         label + "%d trames récupérées pour %d retenues"
                         % (recovered, sender.withheld))
        report.check(lost <= th["loss.resend_lost_max"] + budget,
                     label + "%d trames perdues malgré le renvoi (seuil %s)"
                     % (lost, number(th["loss.resend_lost_max"] + budget)))
    else:
        report.check(lost <= budget, label + "%d trames de son perdues (seuil %d)"
                     % (lost, budget))


def first_picture_ms(session, fps):
    """The latest the first picture can have been handed to the display, in milliseconds
    from "Sender started streaming"; None when the session has no measurement line.

    The application writes no line for its first picture. Its first measurement line, 5 s
    into the session, counts the pictures shown so far; shown one every 1/fps, the first
    was shown that many intervals before the line. That holds for a session that started
    on time. One that started late hands its first pictures over at once, past their
    deadlines, and then catches up: the line gives the latest hand-over of the interval
    against the usual one, and the first picture cannot have been later than that. A
    picture skipped on the way makes the figure larger, never smaller.
    """
    if session.started is None or not session.periodic:
        return None
    time, stats = session.periodic[0]
    if stats.shown < 1:
        return float("inf")
    on_time = max(0.0, elapsed(session.started, time) * 1000
                  - (stats.shown - 1) * 1000.0 / fps)
    late = max(0.0, stats.handover[1] - stats.handover[0]) if stats.handover else 0.0
    return on_time + late


def check_pictures(report, th, session, stats, sender, fps, label):
    sent = sender.pictures
    first = first_picture_ms(session, fps)
    # Pictures handed over late while the session starts are a start that took long,
    # and are held to how long it may take; those of the rest of the session are counted
    # against their own threshold.
    at_start = min(session.periodic[0][1].overdue, stats.overdue) if session.periodic else 0
    since_pictures = sent - session.periodic[0][1].received if session.periodic else sent
    report.figure(label + "images reçues/décodées/montrées %d/%d/%d sur %d, sautées %d, "
                  "en retard %d au départ puis %d, 1re image %s" % (
                      stats.received, stats.decoded, stats.shown, sent, stats.skipped,
                      at_start, stats.overdue - at_start,
                      "non mesurée" if first is None
                      else "jamais" if first == float("inf") else "≤ %.0f ms" % first))
    report.check(stats.received == sent, label + "%d images reçues pour %d envoyées"
                 % (stats.received, sent))
    report.check(stats.received - stats.decoded <= th["mirror.undecoded_max"],
                 label + "%d images non décodées (seuil %s)"
                 % (stats.received - stats.decoded, number(th["mirror.undecoded_max"])))
    skipped_max = allowed(sent, th["mirror.skipped_pct_max"])
    report.check(stats.skipped <= skipped_max, label + "%d images sautées (seuil %d)"
                 % (stats.skipped, skipped_max))
    start_max = int(th["mirror.start_overdue_ms_max"] * fps / 1000.0)
    report.check(at_start <= start_max,
                 label + "%d images en retard au départ, %.0f ms d'images (seuil %d images, "
                 "%s ms)" % (at_start, at_start * 1000.0 / fps, start_max,
                             number(th["mirror.start_overdue_ms_max"])))
    overdue_max = allowed(max(0, since_pictures), th["mirror.overdue_pct_max"])
    report.check(stats.overdue - at_start <= overdue_max,
                 label + "%d images en retard après le départ (seuil %d)"
                 % (stats.overdue - at_start, overdue_max))
    pending = sent - stats.shown - stats.skipped
    report.check(pending <= th["mirror.pending_max"],
                 label + "%d images ni montrées ni sautées (seuil %s)"
                 % (pending, number(th["mirror.pending_max"])))
    if first is None:
        report.fail(label + "délai de première image non mesuré (pas de ligne de mesures "
                    "en cours de session)")
    else:
        report.check(first <= th["mirror.first_picture_ms_max"],
                     label + "première image après %s ms (seuil %s)" % (
                         "plus de 5000" if first == float("inf") else "%.0f" % first,
                         number(th["mirror.first_picture_ms_max"])))


def check_sound(report, th, stats, sender, loss, label):
    sent = sender.audio
    report.figure(label + "son joué %d/%d, perdu %d, sous-alimentations %d, écart %s, "
                  "délai %d ms" % (
                      stats.played, sent, stats.lost, stats.underruns,
                      "inconnu" if stats.error_ms is None else "%.1f ms" % stats.error_ms,
                      stats.delay_ms))
    budget = allowed(sent, th["audio.unplayed_pct_max"])
    check_losses(report, th, sender, stats.lost, None, loss, budget, label)
    # The application plays silence in the place of a frame it counts lost, and counts
    # that played as well: "played" alone is every frame given its time at the output.
    report.check(stats.played >= sent - budget,
                 label + "%d trames de son non jouées (seuil %d)"
                 % (sent - stats.played, budget))
    report.check(stats.underruns <= th["audio.underruns_max"],
                 label + "%d sous-alimentations (seuil %s)"
                 % (stats.underruns, number(th["audio.underruns_max"])))
    if stats.error_ms is None:
        report.fail(label + "écart du son jamais mesuré")
    else:
        report.check(abs(stats.error_ms) <= th["audio.error_ms_max"],
                     label + "écart du son %.1f ms (seuil %s)"
                     % (stats.error_ms, number(th["audio.error_ms_max"])))
    delay_max = th["loss.delay_ms_max"] if loss else th["audio.delay_ms_max"]
    report.check(stats.delay_ms <= delay_max, label + "délai de lecture %d ms (seuil %s)"
                 % (stats.delay_ms, number(delay_max)))


def check_heard(report, th, scenario, session, stats, sender, label):
    """What was in the frames played: the tone that was sent, by the mixer's account."""
    report.check(session.undecodable == 0,
                 label + "au moins %d trames de son indécodables, jouées en silence"
                 % session.undecodable)
    if not th["audio.level_check"]:
        report.figure(label + "contenu du son non vérifié (audio.level_check = 0)")
        return
    start = session.started
    if None in (start, session.sound_ended, session.frame_seconds, scenario.pid):
        report.fail(label + "contenu du son non vérifié : début ou fin du son absents du "
                    "journal")
        return
    lost = stats.lost / float(sender.audio) if sender.audio else 0.0
    heard = sound_level.level(scenario.mixer, scenario.pid, start, session.sound_ended, lost)
    if heard.unreadable:
        report.fail(label + "contenu du son non vérifié : " + heard.unreadable)
        return
    tolerance = th["audio.level_tolerance_db"]
    # The sound sent, less the window at each end, which holds silence too, and less the
    # time the sound takes to start (1.74 s when a Mac plays its music).
    wanted = int(sender.audio * session.frame_seconds / heard.seconds) - 4 \
        if heard.seconds else 1
    if len(heard.powers) < max(1, wanted):
        report.fail(label + "contenu du son non vérifié : %d fenêtres de puissance pour "
                    "%.0f s de son" % (len(heard.powers), sender.audio * session.frame_seconds))
        return
    report.figure(label + "niveau du son %.1f à %.1f dB sur %d fenêtres de %g s (tonalité "
                  "envoyée : %.1f)" % (min(heard.powers), max(heard.powers),
                                       len(heard.powers), heard.seconds, heard.expected))
    off = [power for power in heard.powers if abs(power - heard.expected) > tolerance]
    report.check(not off, label + "le son joué n'est pas la tonalité envoyée : %d fenêtres "
                 "sur %d hors de %.1f ± %s dB (de %.1f à %.1f)" % (
                     len(off), len(heard.powers), heard.expected, number(tolerance),
                     min(off or [0]), max(off or [0])))


# ---- Screenshots ------------------------------------------------------------------------

def letterbox(picture, screen):
    """The box "w:h:x:y" a picture of these proportions is given on that screen."""
    width, height = picture
    screen_width, screen_height = screen
    if width * screen_height >= screen_width * height:
        box_width, box_height = screen_width, screen_width * height // width
    else:
        box_width, box_height = screen_height * width // height, screen_height
    return (box_width, box_height, (screen_width - box_width) // 2,
            (screen_height - box_height) // 2)


def size(text):
    width, _, height = text.partition("x")
    return int(width), int(height)


def check_box(report, scenario, name, picture, tolerance, label=""):
    shot = scenario.shots.get(name)
    if shot is None:
        report.fail(label + "capture %s absente" % name)
        return
    if shot[2] in ("none", ""):
        report.fail(label + "capture %s noire" % name)
        return
    box = tuple(int(part) for part in shot[2].split(":"))
    wanted = letterbox(size(picture), size(shot[0]))
    report.figure(label + "cadre %s" % shot[2])
    report.check(all(abs(a - b) <= tolerance for a, b in zip(box, wanted)),
                 label + "image dans le cadre %s au lieu de %s (%s sur un écran %s)" % (
                     shot[2], ":".join(str(part) for part in wanted), picture, shot[0]))


def check_moving(report, scenario, names, label=""):
    digests = [scenario.shots[name][1] for name in names if name in scenario.shots]
    if len(digests) < 2:
        report.fail(label + "captures absentes (%s)" % ", ".join(names))
    else:
        report.check(len(set(digests)) == len(digests),
                     label + "captures identiques : l'image ne bouge pas")


def check_shots(report, scenario, tolerance, label=""):
    """The shots meta.txt names: "shots=a:1920x1080,b:1920x1080" and "moving=a,b"."""
    if scenario.mode == "jvm":
        return
    for part in scenario.numbers("shots"):
        name, _, picture = part.partition(":")
        check_box(report, scenario, name, picture, tolerance, label)
    moving = scenario.numbers("moving")
    if moving:
        check_moving(report, scenario, moving, label)


# ---- The kinds of scenario ----------------------------------------------------------------

def codec_of(scenario):
    codec = scenario.meta.get("audio", "none")
    return None if codec == "none" else codec


def judge_mirror(scenario, th, report):
    """One session: pictures, sound or both. meta: session, fps, sizes, audio, loss."""
    sender = scenario.sender("main")
    if not check_sender_done(report, sender):
        return
    check_session(report, th, scenario, scenario.session(scenario.meta.get("session"), 0, 1),
                  sender, float(scenario.meta.get("fps", "60")), scenario.numbers("sizes"),
                  codec_of(scenario), scenario.meta.get("loss") or None)
    check_shots(report, scenario, th["mirror.box_tolerance_px"])


def judge_reconnect(scenario, th, report):
    """Sessions one after the other. meta: sessions (names; sender-NAME for each)."""
    names = scenario.numbers("sessions")
    for index, name in enumerate(names):
        label = "session %d : " % (index + 1)
        sender = scenario.sender(name)
        if check_sender_done(report, sender, label):
            check_session(report, th, scenario, scenario.session(name, index, len(names)), sender,
                          float(scenario.meta.get("fps", "60")), scenario.numbers("sizes"),
                          codec_of(scenario), None, label)
    if scenario.mode != "jvm":
        before, after = scenario.meta.get("pid_before"), scenario.meta.get("pid_after")
        report.figure("processus de l'appli %s avant, %s après" % (before, after))
        report.check(bool(before) and before == after,
                     "le processus de l'appli a changé (%s puis %s)" % (before, after))


def judge_takeover(scenario, th, report):
    """A second sender takes the screen from the first. meta: first, second, and what the
    second sends (fps, sizes, audio)."""
    first = scenario.sender("first")
    report.check(first.status not in (None, 0) and first.dropped,
                 "le premier émetteur n'a pas vu sa session fermée (code %s)" % first.status)
    report.check(scenario.said(r"^A new sender takes over the screen$") is not None,
                 "le récepteur n'a pas dit qu'un nouvel émetteur prend l'écran")
    report.figure("premier émetteur : session fermée par le récepteur"
                  if first.dropped else "premier émetteur : code %s" % first.status)
    second = scenario.sender("second")
    if check_sender_done(report, second, "second : "):
        check_session(report, th, scenario, scenario.session(scenario.meta.get("second"), 1, 2),
                      second, float(scenario.meta.get("fps", "60")),
                      scenario.numbers("sizes"), codec_of(scenario), None, "second : ")
    check_shots(report, scenario, th["mirror.box_tolerance_px"], "second : ")


def advance(sender):
    """(seconds of position gained, seconds between the readings) while it played."""
    playing = [reading for reading in sender.readings
               if reading[1] is not None and reading[2] == 1.0 and reading[3]]
    if len(playing) < 3:
        return None
    return playing[-1][1] - playing[0][1], playing[-1][0] - playing[0][0]


def check_advance(report, th, sender):
    moved = advance(sender)
    if moved is None:
        report.fail("moins de trois lectures de l'état trouvent la vidéo en lecture")
        return
    report.figure("position lue par l'émetteur +%.1f s en %d s" % moved)
    report.check(moved[0] >= th["link.advance_share_min"] * moved[1],
                 "la position n'avance que de %.1f s en %d s" % moved
                 + " (seuil %s s par seconde)" % number(th["link.advance_share_min"]))
    report.check(moved[0] <= th["link.advance_share_max"] * moved[1],
                 "la position avance de %.1f s en %d s" % moved
                 + " (seuil %s s par seconde)" % number(th["link.advance_share_max"]))


def judge_link(scenario, th, report):
    """A video or a sound handed over by its address. meta: expect (video, sound, or any:
    a picture or an error given back to the sender), size."""
    sender = scenario.sender("main")
    expect = scenario.meta.get("expect", "video")
    if sender.status != 0:
        report.fail("l'émetteur s'est arrêté sur un échec (code %s)" % sender.status)
        return
    if scenario.mode == "jvm":
        report.check(sender.saw("loading") and sender.saw("playing"),
                     "l'émetteur n'a pas reçu loading puis playing")
        check_advance(report, th, sender)
        report.check(scenario.said(r"^Playback sink: stop at") is not None,
                     "l'arrêt demandé par l'émetteur n'est pas arrivé au lecteur")
        return

    def one(pattern):
        for _, message in scenario.lines:
            found = re.search(pattern, message)
            if found:
                return found
        return None

    loaded = one(r"Player: loaded in (\d+) ms")
    first = one(r"Player: first picture drawn (\d+) ms after the request")
    sound_only = one(r"Player: a sound without pictures")
    error = one(r"Player: .* cannot be played: (.*)$")
    measures = [(time, MEASURES.search(message).groups()) for time, message in scenario.lines
                if MEASURES.search(message)]
    playing = [(time, groups) for time, groups in measures if groups[0] == "PLAYING"]
    # Never a black screen told as playback: a video that says it plays has drawn a
    # picture, or shows that it is a sound, within two seconds.
    for time, groups in playing:
        if groups[3] == "none yet" and elapsed(playing[0][0], time) > 2.0:
            report.fail("écran noir annoncé comme lecture (state=PLAYING, screen=none yet "
                        "%.1f s après le début de la lecture)" % elapsed(playing[0][0], time))
            break
    if error and (expect != "any" or first):
        report.fail("le lecteur a abandonné : %s" % error.group(1))
    if expect == "any" and not first:
        told = sender.saw("stopped", "error")
        report.figure("pas d'image : %s" % (error.group(1) if error else "aucune erreur dite"))
        report.check(bool(error) and told,
                     "ni image ni erreur rendue à l'émetteur (événements reçus : %s)"
                     % ", ".join(event[1] for event in sender.events))
        if error and told:
            playing_told = scenario.said(r"Event for session .*state=playing")
            stopped_told = scenario.said(r"Event for session .*state=stopped, reason=error")
            if playing_told is not None and stopped_told is not None:
                report.figure("erreur rendue à l'émetteur %.0f ms après « playing »"
                              % (elapsed(playing_told, stopped_told) * 1000))
            report.check(sender.readings and sender.readings[-1][2] != 1.0,
                         "l'émetteur lit encore une lecture en cours après l'erreur")
        return
    if not report.check(loaded is not None, "la vidéo n'a pas été chargée"):
        return
    report.figure("chargé en %s ms" % loaded.group(1))
    report.check(int(loaded.group(1)) <= th["link.loaded_ms_max"],
                 "chargement en %s ms (seuil %s)"
                 % (loaded.group(1), number(th["link.loaded_ms_max"])))
    report.check(sender.saw("playing"), "l'émetteur n'a pas reçu playing")
    last = playing[-1][1] if playing else None
    if expect == "sound":
        report.check(sound_only is not None, "le récepteur n'a pas reconnu un son sans image")
        report.figure("écran : %s" % (last[3] if last else "inconnu"))
        report.check(last is not None and last[3] == "sound only",
                     "l'écran ne montre pas qu'un son joue")
    else:
        if report.check(first is not None, "aucune image dessinée"):
            report.figure("1re image à %s ms" % first.group(1))
            report.check(int(first.group(1)) <= th["link.first_picture_ms_max"],
                         "première image après %s ms (seuil %s)"
                         % (first.group(1), number(th["link.first_picture_ms_max"])))
        wanted = scenario.meta.get("size")
        if last is not None:
            report.figure("vidéo %s" % last[2])
            report.check(not wanted or last[2] == wanted or expect == "any",
                         "vidéo lue en %s au lieu de %s" % (last[2], wanted))
            report.check(last[3] == "drawn", "écran « %s » en fin de lecture" % last[3])
        check_shots(report, scenario, th["mirror.box_tolerance_px"])
    check_advance(report, th, sender)
    report.check(scenario.said(r"stopped its video$") is not None,
                 "l'arrêt demandé par l'émetteur n'a pas arrêté la vidéo")


def judge_photo(scenario, th, report):
    """A photo handed over. meta: photo, the size of the photo sent."""
    sender = scenario.sender("main")
    if not report.check(sender.status == 0 and sender.photo_sent,
                        "l'émetteur n'a pas remis la photo (code %s)" % sender.status):
        return
    if scenario.mode == "jvm":
        report.check(scenario.said(r"^Playback sink: photo .* written to ") is not None,
                     "la photo n'est pas arrivée au lecteur")
        report.check(scenario.said(r"^Playback sink: photo cleared$") is not None,
                     "la photo n'a pas été effacée à la fin")
        report.figure("photo reçue puis effacée")
        return
    shown = None
    for _, message in scenario.lines:
        shown = shown or PHOTO.search(message)
    if not report.check(shown is not None, "la photo n'a pas été montrée"):
        return
    report.figure("photo montrée en %sx%s dans un cadre de %sx%s" % shown.groups())
    # Where the photo belongs is told by the photo that was sent, not by the receiver:
    # one it stretches over the whole screen is in the frame it says it gave it.
    sent = scenario.meta.get("photo", "")
    if report.check(re.fullmatch(r"[1-9]\d*x[1-9]\d*", sent) is not None,
                    "taille de la photo envoyée inconnue : « %s »" % sent):
        report.figure("photo envoyée en %s" % sent)
        check_box(report, scenario, "photo", sent, th["photo.box_tolerance_px"])
    report.check(scenario.said(r"Photo: cleared$") is not None,
                 "la photo n'a pas été effacée à la fin")


def judge_chain(scenario, th, report):
    """Mirroring, then a video, then mirroring again. meta: first, last (session names),
    and what the last one sends (fps, sizes, audio)."""
    taken = scenario.said(r"^A media request takes the screen from mirroring$")
    if scenario.mode == "jvm":
        video = scenario.said(r"^Playback sink: play ")
    else:
        video = scenario.said(r"Player: first picture drawn")
    # A session that brings sound ends the video as it opens; one without sound, when it
    # sets up its screen.
    back = scenario.said(r"^(A session takes the sound from|Mirroring takes the screen "
                         r"from) the video of session ")
    report.check(taken is not None, "la vidéo n'a pas pris l'écran à la recopie")
    report.check(video is not None, "la vidéo n'a pas été lue après la recopie")
    report.check(back is not None, "la recopie n'a pas repris l'écran à la vidéo")
    if None not in (taken, video, back):
        report.check(elapsed(taken, video) < 43200 and elapsed(video, back) < 43200,
                     "recopie, vidéo et recopie ne se suivent pas dans cet ordre")
    first = scenario.sender("first")
    report.check(first.status not in (None, 0) and first.dropped,
                 "le premier émetteur n'a pas vu sa session fermée (code %s)" % first.status)
    opened = scenario.session(scenario.meta.get("first"), 0, 2)
    if scenario.mode != "jvm":
        stats = opened.last_stats() if opened else None
        report.check(stats is not None and stats.shown > 0,
                     "la première recopie n'a montré aucune image")
        report.figure("1re recopie : %s images montrées, fermée par la vidéo"
                      % (stats.shown if stats else 0))
    player = scenario.sender("video")
    report.check(player.saw("playing"), "l'émetteur de la vidéo n'a pas reçu playing")
    report.check(player.saw("stopped"), "l'émetteur de la vidéo n'a pas reçu stopped")
    report.figure("vidéo : événements %s" % ", ".join(event[1] for event in player.events))
    last = scenario.sender("last")
    if check_sender_done(report, last, "2e recopie : "):
        check_session(report, th, scenario, scenario.session(scenario.meta.get("last"), 1, 2),
                      last, float(scenario.meta.get("fps", "60")), scenario.numbers("sizes"),
                      codec_of(scenario), None, "2e recopie : ")
    check_shots(report, scenario, th["mirror.box_tolerance_px"])


def judge_format(scenario, th, report):
    """A video or a sound of one format handed over by its address: judge_formats.py."""
    judge_formats.judge_format(scenario, th, report, sys.modules[__name__])


KINDS = {"mirror": judge_mirror, "reconnect": judge_reconnect, "takeover": judge_takeover,
         "link": judge_link, "photo": judge_photo, "chain": judge_chain,
         "format": judge_format}


def scenario_load(meta):
    """The highest reading of this Mac's 1 min load average around the scenario: before
    it, after it and, for one that failed under the limit, a while later ("load_later",
    see run_scenario in lib.sh). None when there is no reading.

    The average is slow by design: a machine that gets busy as a scenario starts has
    spoilt it before the average says so, which is what the later reading is for. The
    load in between is not worked out from two readings: the system brings its average
    up to date every five seconds from the threads that want a processor at that
    instant, and what two readings 10 to 16 s apart imply is their difference times 4
    to 6.5. Of 78 scenarios played on a calm machine (readings of 9 to 14) that came out
    at 21 to 39 for four, where a failure would have been called inconclusive.
    """
    loads = [float(meta[name]) for name in ("load_before", "load_after", "load_later")
             if re.fullmatch(r"\d+(\.\d+)?", meta.get(name, ""))]
    return max(loads) if loads else None


def judge(directory, thresholds):
    """(verdict, figures, failures, load) of the scenario in `directory`."""
    scenario = Scenario(directory)
    load = scenario_load(scenario.meta)
    if scenario.meta.get("skipped"):
        return SKIPPED, [scenario.meta["skipped"]], [], None
    report = Report()
    kind = KINDS.get(scenario.meta.get("kind"))
    if kind is None:
        report.fail("scénario de genre inconnu : %s" % scenario.meta.get("kind"))
    else:
        for name in scenario.numbers("timeouts"):
            report.fail("attente dépassée : %s" % name)
        kind(scenario, thresholds, report)
    if not report.failures:
        verdict = REFUSED if report.outcome == "refused" else PASS
    elif load is not None and load > thresholds["load_limit"] and not report.certain:
        verdict = INCONCLUSIVE
    else:
        verdict = FAIL
    return verdict, report.figures, report.failures, load


def write_row(directory, thresholds):
    verdict, figures, failures, load = judge(directory, thresholds)
    scenario = Scenario(directory)
    cells = [scenario.meta.get("id", os.path.basename(directory)),
             scenario.meta.get("title", ""), verdict, " ; ".join(figures),
             " ; ".join(failures), "" if load is None else "%.1f" % load]
    with open(os.path.join(directory, "row.tsv"), "w", encoding="utf-8") as out:
        out.write("\t".join(cell.replace("\t", " ") for cell in cells) + "\n")
    return cells


def table(run_directory):
    """(markdown, exit status) of a run: the rows of the scenarios order.txt lists."""
    rows = []
    try:
        with open(os.path.join(run_directory, "order.txt"), encoding="utf-8") as order:
            identifiers = [line.strip() for line in order if line.strip()]
    except OSError:
        identifiers = []
    for identifier in identifiers:
        try:
            with open(os.path.join(run_directory, identifier, "row.tsv"),
                      encoding="utf-8") as row:
                cells = row.read().rstrip("\n").split("\t")
        except OSError:
            cells = [identifier, identifier, FAIL, "", "scénario non jugé", ""]
        rows.append((cells + [""] * 6)[:6])
    lines = ["| scénario | résultat | chiffres clés |", "|---|---|---|"]
    counts = {PASS: 0, FAIL: 0, INCONCLUSIVE: 0, SKIPPED: 0, REFUSED: 0}
    for identifier, title, verdict, figures, failures, load in rows:
        counts[verdict] = counts.get(verdict, 0) + 1
        detail = figures
        if failures:
            detail = (detail + " — " if detail else "") + "**hors seuil : " + failures + "**"
        if load:
            detail = (detail + " ; " if detail else "") + "charge " + load
        lines.append("| %s | %s | %s |" % (
            (title or identifier).replace("|", "/"), WORDS.get(verdict, verdict),
            detail.replace("|", "/")))
    lines.append("")
    lines.append("%d scénarios : %d réussis, %d en échec, %d non concluants, %d non joués%s." % (
        len(rows), counts[PASS], counts[FAIL], counts[INCONCLUSIVE], counts[SKIPPED],
        ", %d refusés proprement" % counts[REFUSED] if counts[REFUSED] else ""))
    status = 1 if counts[FAIL] or not rows else 2 if counts[INCONCLUSIVE] else 0
    return "\n".join(lines) + "\n", status


def main(argv):
    if len(argv) == 3 and argv[0] == "judge":
        try:
            thresholds = read_thresholds(argv[2])
        except (ThresholdError, OSError) as failure:
            print(failure, file=sys.stderr)
            return 3
        cells = write_row(argv[1], thresholds)
        print("%-22s %-32s %s%s" % (cells[0], WORDS[cells[2]], cells[3],
                                    (" — " + cells[4]) if cells[4] else ""))
        return 0
    if len(argv) == 2 and argv[0] == "table":
        text, status = table(argv[1])
        sys.stdout.write(text)
        return status
    print(__doc__, file=sys.stderr)
    return 3


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
