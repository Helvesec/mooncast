#!/usr/bin/env python3
"""Tests of judge.py: python3 -m unittest bench/matrix/test_judge.py

Each test writes the files a scenario leaves (with lines as the receiver and the test
senders really print them) and looks at the verdict.
"""
import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import judge  # noqa: E402

THRESHOLDS = os.path.join(os.path.dirname(os.path.abspath(__file__)), "thresholds.conf")
APP = "11-15 00:14:%s I/MoonCast( 3866): %s"


def app_log(*entries):
    """Lines of the application's log; each entry is ("SS.mmm", message)."""
    return "\n".join(APP % entry for entry in entries) + "\n"


def stats(received, decoded, shown, skipped=0, overdue=0, played=0, lost=0, underruns=0,
          error="0.0", delay=0, latest="-32.2", usual="-32.2"):
    return ("video received=%d decoded=%d shown=%d skipped=%d overdue=%d queue=0 "
            "handover_ms min=-33.3 median=%s max=%s n=295 late_ms(display) min=-4.3 "
            "median=-2.4 max=0.9 n=286 | audio played=%d lost=%d underruns=%d error_ms=%s "
            "| delay_ms=%d | audio_incidents undecodable=0 unanswered=0 left_out=0 dropped=0 "
            "jumps=0 realigned=0 cut_ms=0 added_ms=0 speed_changes=0 reopened=0 untimed=0 "
            "unfinished=0 late_at_output=0"
            % (received, decoded, shown, skipped, overdue, usual, latest, played, lost,
               underruns, error, delay))


def mirror_log(name="M", size="1920x1080", first=stats(300, 299, 295, played=625),
               last=stats(720, 720, 720, played=1503)):
    return app_log(
        ("09.749", "Session opened by %s (FakeSender1,1)" % name),
        ("09.752", "Audio stream: PCM 44100 Hz, 2 ch, 352 samples per frame"),
        ("09.753", "Sender started streaming"),
        ("09.760", "Screen format: %s" % size),
        ("14.751", first),
        ("21.900", "Audio stream closed: 1503 frames, 0 recovered, 0 lost"),
        ("21.910", "Session ended: " + last))


def mixer(started="00:14:09", powers=(-57.8,) * 12, gain="-40", pid=3866, history=True):
    """The state of the device's mixer after a session, as dumpsys prints it: the power
    of each second from `started` on, and the track of the application `pid`."""
    hours, minutes, seconds = (int(part) for part in started.split(":"))
    rows = []
    for at in range(0, len(powers), 10):
        instant = hours * 3600 + minutes * 60 + seconds + at
        rows.append("       11-15 %02d:%02d:%02d.853: %s %s%s" % (
            instant // 3600, instant // 60 % 60, instant % 60, "[ " if at == 0 else "  ",
            "  ".join("%.1f" % power for power in powers[at:at + 10]),
            " ] sum(2.1)" if at + 10 >= len(powers) else ""))
    track = ("          56     no   %5d/  10092      49      16 %%s  0x601 00000001 00000003  "
             "44100  3   1  3  %%5s     0     0     0          -40      false" % pid)
    return "\n".join([
        "Output thread 0xb400007c266ea770, name AudioOut_D, tid 593, type 0 (MIXER):",
        "  Sample rate: 48000 Hz",
        "  Hal stream dump:",
        "      Signal power history (resolution: 1000.0 ms):" if history
        else "      Signal power history: (none)"] + (rows if history else []) + [
        "      Signal power history (resolution: 50.0 ms):",
        "       11-15 00:14:19.512:    -90.0  -90.0  -90.0 ] sum(1.8)",
        "  Local log:",
        "         Type     Id Active Client(pid/uid) Session Port Id S  Flags   Format "
        "Chn mask  SRate ST Usg CT  G db  L dB  R dB  VS dB  PortVol dB  PortMuted   Server",
        "   11-15 00:14:09.760 AT::add       (0xb400007ae68604a8)" + track % ("A", "-inf"),
        "   11-15 00:14:22.040 AT::remove    (0xb400007ae68604a8)" + track % ("T", gain),
        "Output thread 0xb400007c2650c770, name AudioOut_15, tid 613, type 0 (MIXER):",
        "      Signal power history: (none)",
        "  Local log:", ""])


SENT = ("Receiver: MoonCast\nSent 720 pictures, 1503 audio frames (0 withheld, 0 sent again), "
        "11 timing answers\n")
MIRROR_META = {"kind": "mirror", "mode": "app", "session": "M", "fps": "60",
               "sizes": "1920x1080", "audio": "PCM", "load_before": "9.1",
               "load_after": "9.8", "id": "mirror-16x9", "title": "recopie 16:9"}


class JudgeTest(unittest.TestCase):
    def setUp(self):
        self.root = tempfile.TemporaryDirectory()
        self.addCleanup(self.root.cleanup)
        self.thresholds = judge.read_thresholds(THRESHOLDS)

    def scenario(self, meta, receiver="", senders=None, shots=None, name="scenario",
                 mixer_state=mixer()):
        directory = os.path.join(self.root.name, name)
        os.makedirs(directory, exist_ok=True)
        files = {"meta.txt": "".join("%s=%s\n" % item for item in meta.items()),
                 "receiver.log": receiver, "audio-flinger.txt": mixer_state}
        for sender, (text, status) in (senders or {}).items():
            files["sender-%s.log" % sender] = text
            if status is not None:
                files["sender-%s.exit" % sender] = "%d\n" % status
        if shots:
            files["shots.tsv"] = "".join("\t".join(shot) + "\n" for shot in shots)
        for file, text in files.items():
            with open(os.path.join(directory, file), "w", encoding="utf-8") as out:
                out.write(text)
        return directory

    def verdict(self, *arguments, **named):
        return judge.judge(self.scenario(*arguments, **named), self.thresholds)

    # ---- Mirroring on the application ------------------------------------------------

    def test_a_clean_session_passes_with_its_figures(self):
        verdict, figures, failures, load = self.verdict(
            dict(MIRROR_META, shots="a:1920x1080,b:1920x1080", moving="a,b"), mirror_log(),
            {"main": (SENT, 0)},
            [("a", "1920x1080", "aaa", "1920:1080:0:0"),
             ("b", "1920x1080", "bbb", "1920:1080:0:0")])
        self.assertEqual((judge.PASS, []), (verdict, failures))
        self.assertEqual(9.8, load)
        text = " ; ".join(figures)
        self.assertIn("images reçues/décodées/montrées 720/720/720 sur 720, sautées 0, "
                      "en retard 0 au départ puis 0", text)
        # 4.998 s after streaming started, 295 pictures shown at 60 a second: the first
        # one 4998 - 294 * 16.67 = 98 ms in.
        self.assertIn("1re image ≤ 98 ms", text)
        self.assertIn("son joué 1503/1503, perdu 0, sous-alimentations 0, écart 0.0 ms", text)

    def test_pictures_skipped_past_the_threshold_fail(self):
        verdict, _, failures, _ = self.verdict(
            MIRROR_META, mirror_log(last=stats(720, 720, 700, skipped=20, played=1503)),
            {"main": (SENT, 0)})
        self.assertEqual(judge.FAIL, verdict)
        self.assertEqual(["20 images sautées (seuil 8)"], failures)

    def test_the_same_failure_on_a_loaded_machine_is_inconclusive(self):
        verdict, _, failures, load = self.verdict(
            dict(MIRROR_META, load_after="35.2"),
            mirror_log(last=stats(720, 720, 700, skipped=20, played=1503)),
            {"main": (SENT, 0)})
        self.assertEqual(judge.INCONCLUSIVE, verdict)
        self.assertEqual(35.2, load)
        self.assertTrue(failures)

    def test_a_machine_that_got_busy_during_the_scenario_is_told_by_a_later_reading(self):
        failed = mirror_log(last=stats(720, 720, 700, skipped=20, played=1503))
        # 12.4 before and 18.2 after, under the limit at both ends; 31.5 a while later.
        verdict, _, _, load = self.verdict(
            dict(MIRROR_META, load_before="12.4", load_after="18.2", seconds="16",
                 load_later="31.5"), failed, {"main": (SENT, 0)})
        self.assertEqual((judge.INCONCLUSIVE, 31.5), (verdict, load))
        # A machine that stayed calm: the failure is a failure.
        verdict, _, _, load = self.verdict(
            dict(MIRROR_META, load_before="12.4", load_after="18.2", seconds="16",
                 load_later="16.0"), failed, {"main": (SENT, 0)})
        self.assertEqual((judge.FAIL, 18.2), (verdict, load))

    def test_two_readings_of_a_calm_machine_do_not_make_it_a_loaded_one(self):
        # Readings of runs on a calm machine, 10 to 13 s apart. Worked out from their
        # difference, the load in between came out at 21.5, 39.2, 23.5 and 23.1.
        failed = mirror_log(last=stats(720, 720, 700, skipped=20, played=1503))
        for before, after, seconds in (("9.02", "11.45", "13"), ("9.39", "13.96", "10"),
                                       ("10.44", "12.80", "12"), ("9.06", "11.22", "10")):
            verdict, _, _, load = self.verdict(
                dict(MIRROR_META, load_before=before, load_after=after, seconds=seconds),
                failed, {"main": (SENT, 0)})
            self.assertEqual((judge.FAIL, float(after)), (verdict, load))

    def test_a_loaded_machine_does_not_spoil_a_session_that_passes(self):
        verdict, _, _, _ = self.verdict(dict(MIRROR_META, load_after="35.2"), mirror_log(),
                                        {"main": (SENT, 0)})
        self.assertEqual(judge.PASS, verdict)

    def test_a_first_picture_that_comes_late_fails(self):
        # 5 s in, only 150 pictures shown: the first one came 2.5 s after streaming began.
        verdict, _, failures, _ = self.verdict(
            MIRROR_META, mirror_log(first=stats(300, 299, 150, played=625)),
            {"main": (SENT, 0)})
        self.assertEqual(judge.FAIL, verdict)
        self.assertEqual(["première image après 2515 ms (seuil 600)"], failures)

    def test_a_session_that_starts_late_and_catches_up_is_timed_by_its_latest_picture(self):
        # As 1080p60 starts on the emulator: twelve pictures handed over at once, the first
        # 127.9 ms past its deadline where the others are 32.2 ms ahead of theirs, then
        # none late. Counted from the pictures shown, the first one looks on time (98 ms).
        late_start = stats(300, 299, 295, overdue=12, played=625, latest="127.9")
        verdict, figures, failures, _ = self.verdict(
            MIRROR_META,
            mirror_log(first=late_start, last=stats(720, 720, 720, overdue=12, played=1503)),
            {"main": (SENT, 0)})
        self.assertEqual((judge.PASS, []), (verdict, failures))
        self.assertIn("en retard 12 au départ puis 0, 1re image ≤ 258 ms", figures[0])
        # Late by more than the threshold leaves, it fails, however many pictures were shown.
        verdict, _, failures, _ = self.verdict(
            MIRROR_META,
            mirror_log(first=stats(300, 299, 295, overdue=25, played=625, latest="580.0"),
                       last=stats(720, 720, 720, overdue=25, played=1503)),
            {"main": (SENT, 0)})
        self.assertEqual(judge.FAIL, verdict)
        self.assertEqual(["première image après 710 ms (seuil 600)"], failures)

    def test_a_session_late_for_its_first_five_seconds_fails(self):
        # Every picture of the first five seconds handed over 1.2 s past its deadline,
        # then none late: nothing of it is after the first measurement line.
        verdict, figures, failures, _ = self.verdict(
            MIRROR_META,
            mirror_log(first=stats(300, 299, 228, overdue=228, played=625, latest="1250.0",
                                   usual="1200.0"),
                       last=stats(720, 720, 720, overdue=228, played=1503)),
            {"main": (SENT, 0)})
        self.assertEqual(judge.FAIL, verdict)
        self.assertIn("en retard 228 au départ puis 0, 1re image ≤ 1265 ms", figures[0])
        self.assertEqual(["228 images en retard au départ, 3800 ms d'images (seuil 30 "
                          "images, 500 ms)",
                          "première image après 1265 ms (seuil 600)"], failures)
        # A start half a second long is the most that passes: 30 pictures at 60 a second,
        # 15 at 30.
        for fps, overdue, verdict in (("60", 30, judge.PASS), ("60", 31, judge.FAIL),
                                      ("30", 15, judge.PASS), ("30", 16, judge.FAIL)):
            first = stats(300, 299, 295 if fps == "60" else 148, overdue=overdue, played=625)
            self.assertEqual(verdict, self.verdict(
                dict(MIRROR_META, fps=fps),
                mirror_log(first=first, last=stats(720, 720, 720, overdue=overdue,
                                                   played=1503)),
                {"main": (SENT, 0)})[0], (fps, overdue))

    def test_sound_off_its_deadline_underruns_and_overdue_pictures_fail(self):
        verdict, _, failures, _ = self.verdict(
            MIRROR_META,
            mirror_log(last=stats(720, 720, 720, overdue=30, played=1503, underruns=2,
                                  error="-41.5", delay=180)),
            {"main": (SENT, 0)})
        self.assertEqual(judge.FAIL, verdict)
        # 420 pictures were sent after the first measurement line: 1 % of them is 5.
        self.assertEqual(["30 images en retard après le départ (seuil 5)",
                          "2 sous-alimentations (seuil 0)",
                          "écart du son -41.5 ms (seuil 8)",
                          "délai de lecture 180 ms (seuil 20)"], failures)

    def test_pictures_not_received_or_not_shown_fail(self):
        verdict, _, failures, _ = self.verdict(
            MIRROR_META, mirror_log(last=stats(700, 690, 680, played=1400)),
            {"main": (SENT, 0)})
        self.assertEqual(judge.FAIL, verdict)
        self.assertIn("700 images reçues pour 720 envoyées", failures)
        self.assertIn("10 images non décodées (seuil 2)", failures)
        self.assertIn("40 images ni montrées ni sautées (seuil 6)", failures)
        self.assertIn("103 trames de son non jouées (seuil 8)", failures)

    def test_a_sender_that_was_dropped_fails_whatever_the_receiver_logged(self):
        verdict, _, failures, _ = self.verdict(
            MIRROR_META, mirror_log(),
            {"main": ("Receiver: MoonCast\nThe receiver dropped the session\n", 1)})
        self.assertEqual(judge.FAIL, verdict)
        self.assertIn("session fermée par le récepteur", failures[0])

    def test_a_picture_stretched_over_the_screen_fails(self):
        # 32:9 belongs in a band 540 high; this one fills the screen.
        verdict, _, failures, _ = self.verdict(
            dict(MIRROR_META, sizes="1920x540", shots="a:1920x540"),
            mirror_log(size="1920x540"), {"main": (SENT, 0)},
            [("a", "1920x1080", "aaa", "1920:1080:0:0")])
        self.assertEqual(judge.FAIL, verdict)
        self.assertEqual(["image dans le cadre 1920:1080:0:0 au lieu de 1920:540:0:270 "
                          "(1920x540 sur un écran 1920x1080)"], failures)

    def test_a_picture_that_does_not_move_and_a_black_screen_fail(self):
        meta = dict(MIRROR_META, shots="a:1920x1080,b:1920x1080", moving="a,b")
        _, _, failures, _ = self.verdict(
            meta, mirror_log(), {"main": (SENT, 0)},
            [("a", "1920x1080", "same", "1920:1080:0:0"),
             ("b", "1920x1080", "same", "1920:1080:0:0")])
        self.assertEqual(["captures identiques : l'image ne bouge pas"], failures)
        _, _, failures, _ = self.verdict(
            meta, mirror_log(), {"main": (SENT, 0)},
            [("a", "1920x1080", "aaa", "none"), ("b", "1920x1080", "bbb", "1920:1080:0:0")])
        self.assertEqual(["capture a noire"], failures)

    def test_an_upright_picture_is_looked_for_in_the_middle(self):
        self.assertEqual((608, 1080, 656, 0), judge.letterbox((608, 1080), (1920, 1080)))
        self.assertEqual((1920, 884, 0, 98), judge.letterbox((1920, 884), (1920, 1080)))
        self.assertEqual((1440, 1080, 240, 0), judge.letterbox((3000, 2250), (1920, 1080)))

    def test_formats_announced_in_another_order_fail(self):
        log = app_log(("09.749", "Session opened by Turn (FakeSender1,1)"),
                      ("09.753", "Sender started streaming"),
                      ("09.760", "Screen format: 1920x884"),
                      ("14.751", stats(150, 150, 148)),
                      ("15.760", "Screen format: 498x1080"),
                      ("23.910", "Session ended: " + stats(420, 420, 420)))
        sent = ("Sent 420 pictures behind 3 announcements of a format (0 ahead of the window, "
                "the others at most 0.7 ms late), 0 audio frames (0 withheld, 0 "
                "synchronisations, at most 0.0 ms late), 8 timing answers\n")
        meta = dict(MIRROR_META, session="Turn", fps="30", audio="none",
                    sizes="1920x884,498x1080,1920x884")
        verdict, _, failures, _ = self.verdict(meta, log, {"main": (sent, 0)})
        self.assertEqual(judge.FAIL, verdict)
        self.assertEqual(["formats d'image annoncés 1920x884, 498x1080 au lieu de "
                          "1920x884, 498x1080, 1920x884"], failures)
        verdict, _, _, _ = self.verdict(dict(meta, sizes="1920x884,498x1080"), log,
                                        {"main": (sent, 0)})
        self.assertEqual(judge.PASS, verdict)

    # ---- Sound ------------------------------------------------------------------------

    def sound_only(self, last):
        return app_log(("09.749", "Session opened by S (FakeSender1,1)"),
                       ("09.752", "Audio stream: ALAC 44100 Hz, 2 ch, 352 samples per frame"),
                       ("09.753", "Sender started streaming"),
                       ("21.900", "Audio stream closed: 1503 frames, 0 recovered, 0 lost"),
                       ("21.910", "Session ended: " + last))

    def test_sound_alone_passes_without_a_picture(self):
        sent = "Sent 1503 audio frames (0 withheld, 0 sent again), 11 timing answers\n"
        meta = dict(MIRROR_META, session="S", sizes="", audio="ALAC")
        verdict, figures, failures, _ = self.verdict(
            meta, self.sound_only(stats(0, 0, 0, played=1503)), {"main": (sent, 0)})
        self.assertEqual((judge.PASS, []), (verdict, failures))
        self.assertEqual(2, len(figures))
        verdict, _, failures, _ = self.verdict(
            dict(meta, audio="PCM"), self.sound_only(stats(0, 0, 0, played=1503)),
            {"main": (sent, 0)})
        self.assertEqual(["son annoncé en ALAC au lieu de PCM"], failures)

    def test_frames_withheld_and_sent_again_must_not_be_lost(self):
        sent = "Sent 1503 audio frames (150 withheld, 150 sent again), 11 timing answers\n"
        meta = dict(MIRROR_META, session="S", sizes="", audio="ALAC", loss="resend")
        verdict, _, _, _ = self.verdict(
            meta, self.sound_only(stats(0, 0, 0, played=1503)), {"main": (sent, 0)})
        self.assertEqual(judge.PASS, verdict)
        verdict, _, failures, _ = self.verdict(
            meta, self.sound_only(stats(0, 0, 0, played=1503, lost=100)), {"main": (sent, 0)},
            mixer_state=mixer(powers=(-58.1,) * 12))
        self.assertEqual(judge.FAIL, verdict)
        self.assertEqual(["100 trames perdues malgré le renvoi (seuil 8)"], failures)

    def test_frames_withheld_for_good_are_counted_lost_and_nothing_else(self):
        sent = "Sent 1503 audio frames (150 withheld, 0 sent again), 11 timing answers\n"
        meta = dict(MIRROR_META, session="S", sizes="", audio="ALAC", loss="noresend")
        # As the application counts them: silence is played in the place of each frame
        # lost, and counted played.
        lossy = mixer(powers=(-58.2,) * 12)
        verdict, _, failures, _ = self.verdict(
            meta, self.sound_only(stats(0, 0, 0, played=1500, lost=149, delay=40)),
            {"main": (sent, 0)}, mixer_state=lossy)
        self.assertEqual((judge.PASS, []), (verdict, failures))
        # A receiver that hides the holes counts nothing lost.
        verdict, _, failures, _ = self.verdict(
            meta, self.sound_only(stats(0, 0, 0, played=1500, lost=0)), {"main": (sent, 0)})
        self.assertEqual(judge.FAIL, verdict)
        self.assertIn("0 trames perdues pour 150 retenues sans renvoi", failures)
        # 150 frames that arrived were never played: the 150 counted lost do not stand
        # for them.
        verdict, _, failures, _ = self.verdict(
            meta, self.sound_only(stats(0, 0, 0, played=1350, lost=150, delay=30)),
            {"main": (sent, 0)}, mixer_state=lossy)
        self.assertEqual((judge.FAIL, ["153 trames de son non jouées (seuil 8)"]),
                         (verdict, failures))

    # ---- What was in the frames played --------------------------------------------------

    def heard(self, **named):
        return self.verdict(MIRROR_META, mirror_log(), {"main": (SENT, 0)},
                            mixer_state=mixer(**named))

    def test_the_tone_that_was_sent_is_heard_at_its_power_every_second(self):
        # Amplitude 6000 of 32768 is -17.8 dB; the mixer played the track at -40 dB.
        self.assertAlmostEqual(-17.76, judge.sound_level.TONE_DB, places=2)
        verdict, figures, failures, _ = self.heard()
        self.assertEqual((judge.PASS, []), (verdict, failures))
        # The session's sound ran from 09.753 to 21.900: twelve whole seconds of it are in
        # the mixer's history, and the first and the last hold its edges.
        self.assertIn("niveau du son -57.8 à -57.8 dB sur 10 fenêtres de 1 s (tonalité "
                      "envoyée : -57.8)", figures)
        # The same tone through a track at another gain is the same sound.
        verdict, _, _, _ = self.heard(powers=(-29.9,) * 12, gain="-12")
        self.assertEqual(judge.PASS, verdict)

    def test_frames_decoded_into_noise_fail_though_every_one_was_played(self):
        # As the emulator played AAC-ELD frames replaced by random bytes: all of them
        # played on time, nothing lost, no underrun.
        noise = (-57.8, -54.6, -52.0, -51.8, -51.0, -54.4, -57.6, -53.3, -54.4, -55.1,
                 -69.1, -57.8)
        verdict, _, failures, _ = self.heard(powers=noise)
        self.assertEqual(judge.FAIL, verdict)
        self.assertEqual(["le son joué n'est pas la tonalité envoyée : 9 fenêtres sur 10 "
                          "hors de -57.8 ± 0.5 dB (de -69.1 à -51.0)"], failures)

    def test_silence_or_a_tone_at_another_level_fails(self):
        # Samples read with their bytes swapped, or a gain applied twice.
        _, _, failures, _ = self.heard(powers=(-45.3,) * 12)
        self.assertIn("10 fenêtres sur 10 hors de -57.8 ± 0.5 dB", failures[0])
        # Nothing mixed at all: the history has no window for the session.
        _, _, failures, _ = self.heard(powers=())
        self.assertEqual(["contenu du son non vérifié : 0 fenêtres de puissance pour 12 s "
                          "de son"], failures)
        # Sound for the first seconds only.
        _, _, failures, _ = self.heard(powers=(-57.8,) * 5)
        self.assertEqual(["contenu du son non vérifié : 3 fenêtres de puissance pour 12 s "
                          "de son"], failures)

    def test_frames_lost_for_good_leave_their_share_of_silence(self):
        # One frame in ten played as silence takes a tenth of the power away: 0.46 dB.
        sent = "Sent 1503 audio frames (150 withheld, 0 sent again), 11 timing answers\n"
        meta = dict(MIRROR_META, session="S", sizes="", audio="ALAC", loss="noresend")
        log = self.sound_only(stats(0, 0, 0, played=1500, lost=150, delay=30))
        verdict, figures, failures, _ = self.verdict(
            meta, log, {"main": (sent, 0)}, mixer_state=mixer(powers=(-58.2,) * 12))
        self.assertEqual((judge.PASS, []), (verdict, failures))
        self.assertIn("(tonalité envoyée : -58.2)", figures[-1])
        # A second with twice the silence the losses explain.
        holes = (-58.2,) * 5 + (-58.8,) + (-58.2,) * 6
        _, _, failures, _ = self.verdict(meta, log, {"main": (sent, 0)},
                                         mixer_state=mixer(powers=holes))
        self.assertIn("1 fenêtres sur 10 hors de -58.2 ± 0.5 dB (de -58.8 à -58.8)",
                      failures[0])

    def test_a_frame_that_could_not_be_decoded_fails_though_it_counts_as_played(self):
        log = mirror_log().replace(
            APP % ("14.751", ""),
            APP % ("12.000", "An audio frame could not be decoded\n")
            + APP % ("12.020", "An audio frame could not be decoded\n") + APP % ("14.751", ""))
        verdict, _, failures, _ = self.verdict(MIRROR_META, log, {"main": (SENT, 0)})
        self.assertEqual(judge.FAIL, verdict)
        self.assertEqual(["au moins 2 trames de son indécodables, jouées en silence"],
                         failures)

    def test_a_mixer_that_cannot_be_read_fails_unless_the_thresholds_say_not_to_look(self):
        for state, why in ((mixer(history=False), "1 fenêtres de puissance pour 12 s de son"),
                           (mixer(gain="-inf"), "gain de la piste de l'appli illisible"),
                           (mixer(pid=771), "le mélangeur ne dit rien d'une piste de "
                                            "l'appli pendant la session"),
                           ("", "pas de relevé du mélangeur")):
            verdict, _, failures, _ = self.verdict(MIRROR_META, mirror_log(),
                                                   {"main": (SENT, 0)}, mixer_state=state)
            self.assertEqual((judge.FAIL, ["contenu du son non vérifié : " + why]),
                             (verdict, failures))
        self.thresholds = dict(self.thresholds, **{"audio.level_check": 0})
        verdict, figures, _, _ = self.verdict(MIRROR_META, mirror_log(), {"main": (SENT, 0)},
                                              mixer_state="")
        self.assertEqual(judge.PASS, verdict)
        self.assertIn("contenu du son non vérifié (audio.level_check = 0)", figures)

    def test_the_mixer_is_read_as_the_emulator_prints_it(self):
        threads = judge.sound_level.read_dump(mixer(powers=(-57.8, -58.0, float("-inf"))))
        self.assertEqual(["AudioOut_D", "AudioOut_15"], [thread.name for thread in threads])
        self.assertEqual([(849.853, 1.0, -57.8), (850.853, 1.0, -58.0),
                          (851.853, 1.0, float("-inf"))],
                         [(round(time, 3), seconds, power)
                          for time, seconds, power in threads[0].windows()])
        self.assertEqual([(3866, None), (3866, -40.0)],
                         [(pid, gain) for _, pid, gain in threads[0].tracks])
        self.assertEqual([], threads[1].windows())

    # ---- The JVM receiver ---------------------------------------------------------------

    def jvm_log(self, lasted, closed="1503 frames, 0 recovered, 0 lost"):
        return ("11:55:10.053 Session opened by M (FakeSender1,1)\n"
                "11:55:10.059 Audio stream: PCM 44100 Hz, 2 ch, 352 samples per frame\n"
                "11:55:10.060 Sender started streaming\n"
                "11:55:10.065 Screen format: 1920x1080\n"
                "11:55:22.225 Audio stream closed: %s\n"
                "11:55:22.226 Session lasted 12.2 s: %s\n" % (closed, lasted))

    def test_the_jvm_receiver_is_judged_on_what_it_recorded(self):
        meta = dict(MIRROR_META, mode="jvm")
        verdict, figures, failures, _ = self.verdict(
            meta, self.jvm_log("720 video frames (1 key), 1503 audio frames (0 lost)"),
            {"main": (SENT, 0)})
        self.assertEqual((judge.PASS, []), (verdict, failures))
        self.assertEqual(["images 720/720, trames de son 1503/1503 (0 perdues, 0 renvoyées)"],
                         figures)
        verdict, _, failures, _ = self.verdict(
            meta, self.jvm_log("719 video frames (1 key), 1503 audio frames (2 lost)"),
            {"main": (SENT, 0)})
        self.assertEqual(judge.FAIL, verdict)
        self.assertEqual(["719 images reçues pour 720 envoyées",
                          "2 trames de son perdues (seuil 0)"], failures)

    def test_the_jvm_receiver_asks_again_for_what_was_withheld(self):
        sent = ("Sent 720 pictures, 1503 audio frames (150 withheld, 150 sent again), "
                "11 timing answers\n")
        meta = dict(MIRROR_META, mode="jvm", loss="resend")
        verdict, _, _, _ = self.verdict(
            meta, self.jvm_log("720 video frames (1 key), 1503 audio frames (0 lost)",
                               "1503 frames, 150 recovered, 0 lost"), {"main": (sent, 0)})
        self.assertEqual(judge.PASS, verdict)
        verdict, _, failures, _ = self.verdict(
            meta, self.jvm_log("720 video frames (1 key), 1503 audio frames (0 lost)",
                               "1503 frames, 20 recovered, 0 lost"), {"main": (sent, 0)})
        self.assertEqual(["20 trames récupérées pour 150 retenues"], failures)

    # ---- Several sessions ---------------------------------------------------------------

    def test_three_sessions_in_a_row_are_each_judged(self):
        log = "".join(mirror_log(name) for name in ("R1", "R2", "R3"))
        meta = dict(MIRROR_META, kind="reconnect", sessions="R1,R2,R3", pid_before="3866",
                    pid_after="3866")
        senders = {name: (SENT, 0) for name in ("R1", "R2", "R3")}
        verdict, figures, failures, _ = self.verdict(meta, log, senders)
        self.assertEqual((judge.PASS, []), (verdict, failures))
        self.assertEqual(10, len(figures))
        # The second never opened; and the application was started again meanwhile.
        log = mirror_log("R1") + mirror_log("R3")
        verdict, _, failures, _ = self.verdict(dict(meta, pid_after="4021"), log, senders)
        self.assertEqual(judge.FAIL, verdict)
        self.assertEqual(["session 2 : aucune session ne correspond au scénario",
                          "le processus de l'appli a changé (3866 puis 4021)"], failures)

    def test_a_takeover_needs_the_first_sender_dropped_and_the_second_whole(self):
        log = (app_log(("01.000", "Session opened by First (FakeSender1,1)"),
                       ("01.010", "Screen format: 1280x720"),
                       ("06.000", "A new sender takes over the screen"),
                       ("06.010", "Session ended: " + stats(300, 300, 298)))
               + mirror_log("Second", "1920x540"))
        meta = dict(MIRROR_META, kind="takeover", first="First", second="Second",
                    sizes="1920x540")
        dropped = ("Receiver: MoonCast\nThe receiver dropped the session\n", 1)
        verdict, _, failures, _ = self.verdict(meta, log, {"first": dropped,
                                                           "second": (SENT, 0)})
        self.assertEqual((judge.PASS, []), (verdict, failures))
        verdict, _, failures, _ = self.verdict(meta, log, {"first": (SENT, 0),
                                                           "second": (SENT, 0)})
        self.assertEqual(["le premier émetteur n'a pas vu sa session fermée (code 0)"],
                         failures)

    # ---- A video by its address ---------------------------------------------------------

    PLAYED = ("Receiver: {deviceid=42}\nt+1 s: position 0.5 of 20.0, rate 1.0, ready true\n"
              "event: video loading\nevent: video playing\n"
              "t+2 s: position 1.5 of 20.0, rate 1.0, ready true\n"
              "t+3 s: position 2.5 of 20.0, rate 1.0, ready true\n"
              "t+4 s: position 3.5 of 20.0, rate 1.0, ready true\n")
    LINK_META = {"kind": "link", "mode": "app", "expect": "video", "size": "1280x720",
                 "load_before": "9.0", "load_after": "9.0"}

    def player_log(self, screen="drawn", first=True, size="1280x720"):
        measures = "state=PLAYING position=%s s duration=20.000 s video=%s buffered=0%% screen=%s"
        entries = [("01.000", "Player: opening http://192.168.7.52:8672/clip.mp4 from 0.0 s"),
                   ("02.100", "Player: loaded in 1100 ms, duration 20.000 s, starts at 0.000 s"),
                   ("02.101", "Player: " + measures % ("0.000", size, "none yet"))]
        if first:
            entries.append(("02.300", "Player: first picture drawn 1300 ms after the "
                            "request, " + measures % ("0.100", size, "drawn")))
        entries += [("04.000", "Player: " + measures % ("1.900", size, screen)),
                    ("06.000", "Player: " + measures % ("3.900", size, screen)),
                    ("06.500", "Session 8953177c stopped its video")]
        return app_log(*entries)

    def test_a_video_that_loads_draws_and_advances_passes(self):
        verdict, figures, failures, _ = self.verdict(
            self.LINK_META, self.player_log(), {"main": (self.PLAYED, 0)})
        self.assertEqual((judge.PASS, []), (verdict, failures))
        self.assertEqual(["chargé en 1100 ms", "1re image à 1300 ms", "vidéo 1280x720",
                          "position lue par l'émetteur +3.0 s en 3 s"], figures)

    def test_a_black_screen_told_as_playback_fails(self):
        verdict, _, failures, _ = self.verdict(
            self.LINK_META, self.player_log(screen="none yet", first=False),
            {"main": (self.PLAYED, 0)})
        self.assertEqual(judge.FAIL, verdict)
        self.assertIn("écran noir annoncé comme lecture (state=PLAYING, screen=none yet "
                      "3.9 s après le début de la lecture)", failures)
        # The same for a video that may fail: a failure nobody told is not an error given.
        verdict, _, failures, _ = self.verdict(
            dict(self.LINK_META, expect="any"),
            self.player_log(screen="none yet", first=False), {"main": (self.PLAYED, 0)})
        self.assertEqual(judge.FAIL, verdict)
        self.assertIn("ni image ni erreur rendue à l'émetteur (événements reçus : loading, "
                      "playing)", failures)

    def test_a_video_the_decoder_refuses_passes_when_its_sender_is_told(self):
        log = app_log(
            ("18.461", "Player: opening http://192.168.7.52:8672/odd.mp4 from 0.0 s"),
            ("19.163", "Player: loaded in 701 ms, duration 8.000 s, starts at 0.000 s"),
            ("19.164", "Player: state=PLAYING position=0.000 s duration=8.000 s "
                       "video=853x480 buffered=0% screen=none yet"),
            ("19.164", "Event for session f1d6: {category=video, sessionID=2, state=playing}"),
            ("19.169", "Player: http://192.168.7.52:8672/odd.mp4 from 0.0 s at rate 1.0 "
                       "cannot be played: its pictures cannot be decoded (player info 805, "
                       "-2147483648)"),
            ("19.193", "Event for session f1d6: {category=video, sessionID=2, "
                       "state=stopped, reason=error}"))
        sender = ("t+1 s: position null of null, rate null, ready false\n"
                  "event: video loading\nevent: video playing\nevent: video stopped (error)\n"
                  "t+2 s: position null of null, rate null, ready false\n")
        meta = dict(self.LINK_META, expect="any", size="853x480")
        verdict, figures, failures, _ = self.verdict(meta, log, {"main": (sender, 0)})
        self.assertEqual((judge.PASS, []), (verdict, failures))
        self.assertEqual(["pas d'image : its pictures cannot be decoded (player info 805, "
                          "-2147483648)",
                          "erreur rendue à l'émetteur 29 ms après « playing »"], figures)
        # The same failure for a video that must play is a failure of the scenario.
        verdict, _, failures, _ = self.verdict(dict(meta, expect="video"), log,
                                               {"main": (sender, 0)})
        self.assertEqual(judge.FAIL, verdict)

    def test_a_video_whose_position_stands_still_fails(self):
        stuck = self.PLAYED.replace("position 1.5", "position 0.5") \
            .replace("position 2.5", "position 0.5").replace("position 3.5", "position 0.6")
        verdict, _, failures, _ = self.verdict(self.LINK_META, self.player_log(),
                                               {"main": (stuck, 0)})
        self.assertEqual(judge.FAIL, verdict)
        self.assertEqual(["la position n'avance que de 0.1 s en 3 s (seuil 0.9 s par "
                          "seconde)"], failures)

    def test_the_thresholds_shipped_catch_a_receiver_that_got_several_times_worse(self):
        # Each figure is some five times the worst a calm run of the matrix gave.
        late = self.player_log().replace("loaded in 1100 ms", "loaded in 4900 ms") \
            .replace("drawn 1300 ms after", "drawn 5900 ms after")
        _, _, failures, _ = self.verdict(self.LINK_META, late, {"main": (self.PLAYED, 0)})
        self.assertEqual(["chargement en 4900 ms (seuil 2000)",
                          "première image après 5900 ms (seuil 2500)"], failures)
        # A video that plays at 0.63 times its speed, and one that plays at 1.3 times.
        for position, failure in (("2.4", "la position n'avance que de 1.9 s en 3 s (seuil "
                                          "0.9 s par seconde)"),
                                  ("4.4", "la position avance de 3.9 s en 3 s (seuil 1.1 s "
                                          "par seconde)")):
            read = self.PLAYED.replace("position 3.5", "position " + position) \
                .replace("position 2.5", "position 1.6")
            _, _, failures, _ = self.verdict(self.LINK_META, self.player_log(),
                                             {"main": (read, 0)})
            self.assertEqual([failure], failures)
        # Sound 14 ms off its deadline, and pictures and sound delayed by 95 ms.
        _, _, failures, _ = self.verdict(
            MIRROR_META, mirror_log(last=stats(720, 720, 720, played=1503, error="14.0",
                                               delay=95)), {"main": (SENT, 0)})
        self.assertEqual(["écart du son 14.0 ms (seuil 8)",
                          "délai de lecture 95 ms (seuil 20)"], failures)
        # One frame in a hundred never played.
        _, _, failures, _ = self.verdict(
            MIRROR_META, mirror_log(last=stats(720, 720, 720, played=1488)),
            {"main": (SENT, 0)})
        self.assertEqual(["15 trames de son non jouées (seuil 8)"],
                         failures)

    def test_a_sound_by_its_address_must_show_that_it_plays(self):
        log = self.player_log(screen="sound only", first=False, size="0x0").replace(
            APP % ("04.000", ""), APP % ("02.200", "Player: a sound without pictures, x\n")
            + APP % ("04.000", ""))
        meta = dict(self.LINK_META, expect="sound")
        verdict, _, failures, _ = self.verdict(meta, log, {"main": (self.PLAYED, 0)})
        self.assertEqual((judge.PASS, []), (verdict, failures))
        verdict, _, failures, _ = self.verdict(
            meta, self.player_log(screen="none yet", first=False, size="0x0"),
            {"main": (self.PLAYED, 0)})
        self.assertEqual(judge.FAIL, verdict)
        self.assertIn("le récepteur n'a pas reconnu un son sans image", failures)

    def test_a_photo_is_looked_for_where_its_own_proportions_put_it(self):
        shown = "Photo: 349295 bytes of image/jpeg, key photo.jpg shown as 1500x1125 in a "
        log = app_log(("01.000", shown + "frame of 1440x1080"), ("07.000", "Photo: cleared"))
        meta = {"kind": "photo", "mode": "app", "photo": "3000x2250", "load_before": "9.0",
                "load_after": "9.0"}
        sender = {"main": ("Photo sent: 349295 bytes\n", 0)}
        verdict, figures, failures, _ = self.verdict(
            meta, log, sender, [("photo", "1920x1080", "abc", "1440:1080:240:0")])
        self.assertEqual((judge.PASS, []), (verdict, failures))
        self.assertEqual(["photo montrée en 1500x1125 dans un cadre de 1440x1080",
                          "photo envoyée en 3000x2250", "cadre 1440:1080:240:0"], figures)
        # A receiver that stretches the photo over the screen, and says so, is not right.
        stretched = app_log(("01.000", shown + "frame of 1920x1080"),
                            ("07.000", "Photo: cleared"))
        verdict, _, failures, _ = self.verdict(
            meta, stretched, sender, [("photo", "1920x1080", "abc", "1920:1080:0:0")])
        self.assertEqual(judge.FAIL, verdict)
        self.assertEqual(["image dans le cadre 1920:1080:0:0 au lieu de 1440:1080:240:0 "
                          "(3000x2250 sur un écran 1920x1080)"], failures)
        # Without the size of the photo sent there is nothing to hold the screen to.
        del meta["photo"]
        verdict, _, failures, _ = self.verdict(
            meta, log, sender, [("photo", "1920x1080", "abc", "1440:1080:240:0")])
        self.assertEqual((judge.FAIL, ["taille de la photo envoyée inconnue : «  »"]),
                         (verdict, failures))

    # ---- Mirroring, a video, mirroring again ----------------------------------------------

    def chain(self, back="A session takes the sound from the video of session 3608",
              anonymous=False):
        first = "Session opened" if anonymous else "Session opened by ChainA (FakeSender1,1)"
        last = "Session opened" if anonymous else "Session opened by ChainC (FakeSender1,1)"
        entries = [
            "12:07:56.891 " + first,
            "12:07:56.900 Screen format: 1280x720",
            "12:08:01.097 A media request takes the screen from mirroring",
            "12:08:01.098 Session lasted 4.2 s: 252 video frames (1 key), 527 audio frames (0 lost)",
            "12:08:01.098 Playback sink: play http://192.0.2.10:8672/clip.mp4",
            "12:08:04.355 " + back,
            "12:08:04.355 " + last,
            "12:08:04.358 Audio stream: PCM 44100 Hz, 2 ch, 352 samples per frame",
            "12:08:04.365 Screen format: 1920x540",
            "12:08:12.526 Audio stream closed: 1503 frames, 0 recovered, 0 lost",
            "12:08:12.528 Session lasted 8.2 s: 720 video frames (1 key), 1503 audio frames (0 lost)",
        ]
        return "\n".join(entry for entry in entries if not entry.endswith(" ")) + "\n"

    CHAIN_META = dict(MIRROR_META, kind="chain", mode="jvm", first="ChainA", last="ChainC",
                      sizes="1920x540")
    CHAIN_SENDERS = {
        "first": ("The receiver dropped the session: java.net.SocketException\n", 1),
        "video": ("event: video loading\nevent: video playing\nevent: video stopped\n", 0),
        "last": (SENT, 0)}

    def test_mirroring_a_video_and_mirroring_again_each_take_the_screen(self):
        verdict, figures, failures, _ = self.verdict(self.CHAIN_META, self.chain(),
                                                     self.CHAIN_SENDERS)
        self.assertEqual((judge.PASS, []), (verdict, failures))
        self.assertIn("vidéo : événements loading, playing, stopped", figures)
        # A session without sound takes the screen when it sets its screen stream up.
        verdict, _, _, _ = self.verdict(
            self.CHAIN_META,
            self.chain("Mirroring takes the screen from the video of session 3608"),
            self.CHAIN_SENDERS)
        self.assertEqual(judge.PASS, verdict)

    def test_a_video_that_plays_on_under_the_second_mirroring_fails(self):
        senders = dict(self.CHAIN_SENDERS,
                       video=("event: video loading\nevent: video playing\n", 0))
        verdict, _, failures, _ = self.verdict(self.CHAIN_META, self.chain(" "), senders)
        self.assertEqual(judge.FAIL, verdict)
        self.assertEqual(["la recopie n'a pas repris l'écran à la vidéo",
                          "l'émetteur de la vidéo n'a pas reçu stopped"], failures)

    def test_anonymous_sessions_follow_the_chain_order(self):
        log = self.chain(anonymous=True)
        verdict, _, failures, _ = self.verdict(self.CHAIN_META, log, self.CHAIN_SENDERS)
        self.assertEqual((judge.PASS, []), (verdict, failures))

        log += "12:08:13.000 Session opened\n"
        verdict, _, failures, _ = self.verdict(self.CHAIN_META, log, self.CHAIN_SENDERS)
        self.assertEqual(judge.FAIL, verdict)
        self.assertTrue(failures)

    def test_a_first_mirroring_that_survives_the_video_fails(self):
        senders = dict(self.CHAIN_SENDERS, first=(SENT, 0))
        verdict, _, failures, _ = self.verdict(self.CHAIN_META, self.chain(), senders)
        self.assertEqual(judge.FAIL, verdict)
        self.assertEqual(["le premier émetteur n'a pas vu sa session fermée (code 0)"],
                         failures)

    # ---- The table ----------------------------------------------------------------------

    def test_the_table_and_its_status_follow_the_rows(self):
        run = self.root.name
        clean = self.scenario(MIRROR_META, mirror_log(), {"main": (SENT, 0)}, name="one")
        judge.write_row(clean, self.thresholds)
        skipped = self.scenario({"id": "sound-aac", "title": "son AAC",
                                 "skipped": "pas d'encodeur"}, name="two")
        judge.write_row(skipped, self.thresholds)
        with open(os.path.join(run, "order.txt"), "w") as order:
            order.write("one\ntwo\n")
        text, status = judge.table(run)
        self.assertEqual(0, status)
        self.assertIn("| recopie 16:9 | réussi | images reçues", text)
        self.assertIn("| son AAC | non joué | pas d'encodeur |", text)
        self.assertIn("2 scénarios : 1 réussis, 0 en échec, 0 non concluants, 1 non joués.", text)

        loaded = self.scenario(
            dict(MIRROR_META, load_after="35.2"),
            mirror_log(last=stats(720, 720, 700, skipped=20, played=1503)),
            {"main": (SENT, 0)}, name="three")
        judge.write_row(loaded, self.thresholds)
        with open(os.path.join(run, "order.txt"), "a") as order:
            order.write("three\n")
        text, status = judge.table(run)
        self.assertEqual(2, status)
        self.assertIn("| non concluant (machine chargée) |", text)
        self.assertIn("**hors seuil : 20 images sautées (seuil 8)** ; charge 35.2 |", text)

        # A scenario that left no row was not judged: that is a failure, not a pass.
        with open(os.path.join(run, "order.txt"), "a") as order:
            order.write("four\n")
        text, status = judge.table(run)
        self.assertEqual(1, status)
        self.assertIn("| four | ÉCHEC | **hors seuil : scénario non jugé** |", text)

    def test_an_empty_run_is_not_a_success(self):
        self.assertEqual(1, judge.table(self.root.name)[1])

    def test_a_scenario_that_waited_in_vain_fails(self):
        verdict, _, failures, _ = self.verdict(
            dict(MIRROR_META, timeouts="Screen format"), mirror_log(), {"main": (SENT, 0)})
        self.assertEqual(judge.FAIL, verdict)
        self.assertEqual(["attente dépassée : Screen format"], failures)

    def test_a_threshold_left_out_is_refused(self):
        path = os.path.join(self.root.name, "short.conf")
        with open(THRESHOLDS, encoding="utf-8") as full, open(path, "w") as short:
            short.write("".join(line for line in full if not line.startswith("load_limit")))
        with self.assertRaises(judge.ThresholdError) as refused:
            judge.read_thresholds(path)
        self.assertIn("load_limit", str(refused.exception))


if __name__ == "__main__":
    unittest.main()
