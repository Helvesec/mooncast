"""What the device mixed while a session played, read from its mixer's own account.

The counters of the application say how many frames it played, not what was in them: a
decoder that turns every frame into noise plays them all, on time. Android's mixer keeps
the power of what it mixed, second by second, and prints it with its state
("dumpsys media.audio_flinger", which reads and writes nothing on the device):

    Output thread 0x..., name AudioOut_D, tid 593, type 0 (MIXER):
          Signal power history (resolution: 1000.0 ms):
           11-15 13:53:02.963: [  -58.0  -57.8  -57.8 ...
           11-15 13:53:12.964:    -71.3 ] sum(2.1)
      Local log:
           Type  Id Active Client(pid/uid) Session Port Id S  Flags ... G db  L dB ...
       11-15 13:53:13.184 AT::remove (0x...)  56  no  2331/ 10092  49 16 T 0x601 ... -40 0 ...

Every test sender plays the same sound, a 440 Hz tone of amplitude 6000 (AudioTone in the
harness, make_recording.py, aac_eld_frames.swift): a steady power of TONE_DB. Mixed at
the gain the mixer gave the application's track ("G db"), each second of a session must
hold that power. Noise, silence, a tone at another level or one with holes does not.

Measured on the bench emulator (Android 16), gain -40 dB: PCM, ALAC and AAC-ELD at -57.8
to -57.9 dB every second; one frame in ten lost and not sent again, -58.2 to -58.3 (a
tenth of the power is silence); AAC-ELD frames replaced by random bytes of the same
lengths, -46.5 to -118.7.

Not told by this: the pitch of the tone (a tone of another frequency at the same level
passes), and a hole shorter than about a tenth of a second.

A video or a sound played from its address goes through the player of the platform, whose
track is the application's as well. The mixer's last word on the gain of such a track is
of no use (it is written when the track is taken away, silenced by then: "-inf"); the
volume of its output ("PortVol dB") and the one the application set ("L dB") are, and
give the same level: see played_level. Measured on the bench emulator, port volume
-40 dB: the tone of the media of the "formats" family at -57.8 dB every second for AAC-LC
(in M4A, in ADTS and under the pictures of every video it plays), WAV, FLAC and MP3, and
at -57.8 to -57.9 for HE-AAC. Not measured: ALAC, AIFF, AC-3 and E-AC-3, which that
emulator does not play.
"""
import math
import re

TONE_DB = 20 * math.log10(6000 / 32768.0 / math.sqrt(2))

THREAD = re.compile(r"^Output thread \S+, name ([^,]+),")
HISTORY = re.compile(r"Signal power history \(resolution: ([\d.]+) ms\)")
POWER = re.compile(r"^\s*\d\d-\d\d (\d\d):(\d\d):(\d\d)\.(\d{3}):\s*\[?"
                   r"((?:\s+(?:-?\d+(?:\.\d+)?|-inf))+)\s*(?:\] sum\(.*\))?\s*$")
TRACK = re.compile(r"^\s*\d\d-\d\d (\d\d):(\d\d):(\d\d)\.(\d{3}) AT::(add|remove)\s+"
                   r"\(0x[0-9a-fA-F]+\)\s+(.*)$")
CLIENT = re.compile(r"^(\d+)/(\d+)$")


def seconds_of_day(hours, minutes, seconds, millis):
    return int(hours) * 3600 + int(minutes) * 60 + int(seconds) + int(millis) / 1000.0


def elapsed(start, end):
    return (end - start) % 86400


class Thread:
    """One output of the mixer: the windows of its coarsest power history, as (start,
    seconds, dB), and what its log says of the tracks it was given, as (time, pid, gain
    in dB or None)."""

    def __init__(self, name):
        self.name = name
        self.histories = {}
        self.tracks = []
        # (time, pid, volume of the output in dB + volume set by the client in dB or None)
        self.volumes = []

    def windows(self):
        return self.histories[max(self.histories)] if self.histories else []


def columns(header):
    """The names of the track table, one word each."""
    header = re.sub(r"\b(\w+) d[bB]\b", r"\1dB", header)
    return header.replace("Port Id", "PortId").replace("Chn mask", "ChnMask").split()


def read_dump(text):
    threads = []
    current = None
    resolution = None
    names = None
    for line in text.splitlines():
        line = line.rstrip("\r")
        thread = THREAD.match(line)
        if thread:
            current = Thread(thread.group(1))
            threads.append(current)
            resolution = names = None
            continue
        if current is None:
            continue
        history = HISTORY.search(line)
        if history:
            resolution = float(history.group(1)) / 1000.0
            current.histories.setdefault(resolution, [])
            continue
        if "Client(pid/uid)" in line and re.search(r"\bG d[bB]\b", line):
            names = columns(line)
            continue
        power = POWER.match(line)
        if power and resolution is not None:
            start = seconds_of_day(*power.groups()[:4])
            for index, value in enumerate(power.group(5).split()):
                current.histories[resolution].append(
                    ((start + index * resolution) % 86400, resolution, float(value)))
            continue
        track = TRACK.match(line)
        if track and names:
            cells = re.sub(r"(\d+)/\s+(\d+)", r"\1/\2", track.group(6)).split()
            client = next((i for i, cell in enumerate(cells) if CLIENT.match(cell)), None)
            if client is None:
                continue
            at = client + names.index("GdB") - names.index("Client(pid/uid)")
            gain = None
            if 0 <= at < len(cells) and re.fullmatch(r"-?\d+(\.\d+)?", cells[at]):
                gain = float(cells[at])
            current.tracks.append((seconds_of_day(*track.groups()[:4]),
                                   int(CLIENT.match(cells[client]).group(1)), gain))
            volume = None
            if "PortVoldB" in names and "LdB" in names:
                parts = []
                for name in ("PortVoldB", "LdB"):
                    at = client + names.index(name) - names.index("Client(pid/uid)")
                    if 0 <= at < len(cells) and re.fullmatch(r"-?\d+(\.\d+)?", cells[at]):
                        parts.append(float(cells[at]))
                if len(parts) == 2:
                    volume = sum(parts)
            current.volumes.append((seconds_of_day(*track.groups()[:4]),
                                    int(CLIENT.match(cells[client]).group(1)), volume))
    return threads


class Level:
    """The power of each whole second of sound of a session, against the tone's."""

    def __init__(self):
        self.unreadable = None  # why nothing can be said, or None
        self.gain = None
        self.expected = None
        self.powers = []        # dB of each window judged
        self.seconds = 0.0      # how long each window is


def level(dump, pid, start, end, lost_share):
    """What the mixer of `dump` gave out for the application `pid` from `start` to `end`
    (seconds of the day, on the device's clock), when `lost_share` of the frames were
    replaced by silence."""
    result = Level()
    if not dump.strip():
        result.unreadable = "pas de relevé du mélangeur"
        return result
    span = elapsed(start, end)

    def within(time, slack=0.0):
        return elapsed(start, time) <= span + slack

    threads = [thread for thread in read_dump(dump)
               if any(owner == pid and within(time, 3.0) for time, owner, _ in thread.tracks)]
    if not threads:
        result.unreadable = "le mélangeur ne dit rien d'une piste de l'appli pendant la session"
        return result
    thread = threads[-1]
    gains = [gain for time, owner, gain in thread.tracks
             if owner == pid and gain is not None and within(time, 3.0)]
    if not gains:
        result.unreadable = "gain de la piste de l'appli illisible"
        return result
    result.gain = gains[-1]
    result.expected = result.gain + TONE_DB
    if 0 < lost_share < 1:
        result.expected += 10 * math.log10(1 - lost_share)
    whole = sorted((elapsed(start, time), seconds, power)
                   for time, seconds, power in thread.windows()
                   if within(time) and elapsed(start, time) + seconds <= span)
    # The first and the last hold the edges of the sound: silence before it and after.
    inside = whole[1:-1]
    result.powers = [power for _, _, power in inside]
    result.seconds = inside[0][1] if inside else 0.0
    return result


def played_level(dump, pid, start, end):
    """What the mixer of `dump` gave out from `start` to `end` (seconds of the day, on the
    device's clock) for what the player of the platform played for the application `pid`:
    the power of each whole second in between, against the tone's at the volume of the
    track (the volume of its output plus the one the application set)."""
    result = Level()
    if not dump.strip():
        result.unreadable = "pas de relevé du mélangeur"
        return result
    span = elapsed(start, end)

    def within(time, slack=0.0):
        return elapsed(start, time) <= span + slack

    threads = [thread for thread in read_dump(dump)
               if any(owner == pid and within(time, 3.0) for time, owner, _ in thread.volumes)]
    if not threads:
        result.unreadable = "le mélangeur ne dit rien d'une piste de l'appli pendant la lecture"
        return result
    thread = threads[-1]
    volumes = [volume for time, owner, volume in thread.volumes
               if owner == pid and volume is not None and within(time, 3.0)]
    if not volumes:
        result.unreadable = "volume de la piste de l'appli illisible"
        return result
    result.gain = volumes[-1]
    result.expected = result.gain + TONE_DB
    whole = sorted((elapsed(start, time), seconds, power)
                   for time, seconds, power in thread.windows()
                   if within(time) and elapsed(start, time) + seconds <= span)
    # The first and the last hold the edges of the sound: silence before it and after.
    inside = whole[1:-1]
    result.powers = [power for _, _, power in inside]
    result.seconds = inside[0][1] if inside else 0.0
    return result
