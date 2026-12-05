#!/usr/bin/env python3
"""Tests of the "formats" family: python3 -m unittest bench/matrix/test_formats.py

The judge (judge_formats.py) on the files a scenario leaves, with lines as the receiver
and the test sender really print them; the list of the family (formats.conf); the reading
of the mixer for what the player of the platform plays (sound_level.played_level); and the
media themselves, made once with the ffmpeg of this machine (FormatsMediaTest).
"""
import os
import re
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import judge  # noqa: E402
import sound_level  # noqa: E402

THRESHOLDS = os.path.join(HERE, "thresholds.conf")
APP = "11-15 00:14:%s I/MoonCast( 3866): %s"


def app_log(*entries):
    """Lines of the application's log; each entry is ("SS.mmm", message)."""
    return "\n".join(APP % entry for entry in entries) + "\n"


def mixer(powers=(-57.8,) * 12, pid=3866, history=True, port="-40", client="0"):
    """The state of the device's mixer after a video played from 00:14:10.6 to 00:14:17.7,
    as dumpsys prints it: the power of each second from 00:14:09.853 on, and the track
    the player of the platform had for the application `pid`. The gain the mixer last
    gave that track is "-inf": it is written when the track is taken away."""
    rows = []
    for at in range(0, len(powers), 10):
        rows.append("       11-15 00:14:%02d.853: %s %s%s" % (
            9 + at, "[ " if at == 0 else "  ",
            "  ".join("%.1f" % power for power in powers[at:at + 10]),
            " ] sum(2.1)" if at + 10 >= len(powers) else ""))
    track = ("          72     no   %5d/  10092     177      32 %%s  0x600 00000001 00000003  "
             "44100  3   1  3  -inf  %5s  %5s     0        %5s      false" % (
                 pid, client, client, port))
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
        "   11-15 00:14:09.249 AT::add       (0xb400007bf8b8e678)" + track % "A",
        "   11-15 00:14:17.731 AT::remove    (0xb400007bf8b8e678)" + track % "T",
        "Output thread 0xb400007c2650c770, name AudioOut_15, tid 613, type 0 (MIXER):",
        "      Signal power history: (none)",
        "  Local log:", ""])


SESSION = "a0ae17f1-d793-4c91-956a-9ab061f65765"
META = {"kind": "format", "mode": "app", "content": "video", "size": "1280x720",
        "handed": "web", "front": "tv.mooncast.receiver/.MainActivity", "load_before": "8.0",
        "load_after": "8.2", "id": "fmt-mp4", "title": "format : MP4"}
SHOTS = [("a", "1920x1080", "aaa", "1920:1080:0:0"), ("b", "1920x1080", "bbb", "1920:1080:0:0")]


def measure(state, position, size, screen, duration="12.000 s"):
    return "state=%s position=%s s duration=%s video=%s buffered=0%% screen=%s" % (
        state, position, duration, size, screen)


def asked():
    return [("09.100", "Media request POST /play (232 bytes, application/x-apple-binary-plist)"
             " session " + SESSION),
            ("09.103", "Player: " + measure("LOADING", "0.000", "0x0", "none yet", "unknown")),
            ("09.104", "Event for session %s: {category=video, sessionID=4, state=loading}"
             % SESSION)]


def played(size="1280x720", screen="drawn", picture=True, sound=False, stop=True):
    """The log of a video (or with `sound`, of a sound) that played from 10.604 on."""
    shown = "sound only" if sound else screen
    lines = asked() + [
        ("09.180", "Player: loaded in 80 ms, duration 12.000 s, starts at 0.000 s"),
        ("10.604", "Player: " + measure("PLAYING", "0.000", size,
                                        "sound only" if sound else "none yet")),
        ("10.605", "Event for session %s: {category=video, sessionID=4, state=playing}"
         % SESSION)]
    if sound:
        lines.append(("10.606", "Player: a sound without pictures, "
                      + measure("PLAYING", "0.000", size, "sound only")))
    elif picture:
        lines.append(("10.680", "Player: first picture drawn 1580 ms after the request, "
                      + measure("PLAYING", "0.050", size, "drawn")))
    for second in (12, 14, 16):
        lines.append(("%d.610" % second,
                      "Player: " + measure("PLAYING", "%d.000" % (second - 10), size, shown)))
    if stop:
        lines += [("17.700", "Media request POST /stop (0 bytes, null) session " + SESSION),
                  ("17.701", "Session %s stopped its video" % SESSION)]
    return app_log(*lines)


def refused(told_at="10.640", why="its pictures cannot be decoded (player info 805, "
            "-2147483648)", playing_at="10.604"):
    lines = asked() + [
        ("09.180", "Player: loaded in 80 ms, duration 12.000 s, starts at 0.000 s")]
    if playing_at:
        lines += [(playing_at, "Player: " + measure("PLAYING", "0.000", "853x480", "none yet")),
                  (playing_at, "Event for session %s: {category=video, sessionID=4, "
                   "state=playing}" % SESSION)]
    lines += [(told_at, "Player: http://192.168.7.52:8672/formats/odd.mp4 from 0.0 s at rate "
               "1.0 cannot be played: " + why),
              (told_at, "Event for session %s: {category=video, sessionID=4, state=stopped, "
               "reason=error}" % SESSION)]
    return app_log(*lines)


SENDER_PLAYED = "\n".join(
    ["Receiver: {model=AppleTV-MoonCast}",
     "t+1 s: position 0.0 of null, rate 0.0, ready false", "event: video loading",
     "t+2 s: position 0.4 of 12.0, rate 1.0, ready true", "event: video playing"]
    + ["t+%d s: position %.1f of 12.0, rate 1.0, ready true" % (second, second - 1.6)
       for second in range(3, 8)]) + "\n"
SENDER_REFUSED = ("Receiver: {model=AppleTV-MoonCast}\n"
                  "t+1 s: position 0.0 of null, rate 0.0, ready false\nevent: video loading\n"
                  "t+2 s: position null of null, rate null, ready false\n"
                  "event: video playing\nevent: video stopped (error)\n")
SENDER_WAITED = ("Receiver: {model=AppleTV-MoonCast}\n" + "".join(
    "t+%d s: position 0.0 of null, rate 0.0, ready false\n" % second
    for second in range(1, 46)) + "event: video loading\n"
    "never started: neither playing nor over after 45 s\n")
MIXER = mixer()


class FormatsJudgeTest(unittest.TestCase):
    def setUp(self):
        self.root = tempfile.TemporaryDirectory()
        self.addCleanup(self.root.cleanup)
        self.thresholds = judge.read_thresholds(THRESHOLDS)

    def scenario(self, meta, receiver, senders, shots=None, name="scenario",
                 mixer_state=MIXER):
        directory = os.path.join(self.root.name, name)
        os.makedirs(directory, exist_ok=True)
        files = {"meta.txt": "".join("%s=%s\n" % item for item in meta.items()),
                 "receiver.log": receiver, "audio-flinger.txt": mixer_state}
        for sender, (text, status) in senders.items():
            files["sender-%s.log" % sender] = text
            files["sender-%s.exit" % sender] = "%d\n" % status
        if shots:
            files["shots.tsv"] = "".join("\t".join(shot) + "\n" for shot in shots)
        for file, text in files.items():
            with open(os.path.join(directory, file), "w", encoding="utf-8") as out:
                out.write(text)
        return directory

    def verdict(self, *arguments, **named):
        return judge.judge(self.scenario(*arguments, **named), self.thresholds)

    def judged(self, meta=None, receiver=None, sender=SENDER_PLAYED, shots=SHOTS,
               mixer_state=MIXER, name="scenario", **changed):
        meta = dict(META, shots="a:%s,b:%s" % ((changed.get("size") or META["size"],) * 2),
                    moving="a,b") if meta is None else meta
        meta = dict(meta, **changed)
        return self.verdict(meta, played() if receiver is None else receiver,
                            {"main": (sender, 0)}, shots, name=name,
                            mixer_state=mixer_state)

    def test_a_video_that_is_seen_heard_and_advances_is_played(self):
        verdict, figures, failures, _ = self.judged()
        self.assertEqual((judge.PASS, []), (verdict, failures))
        text = " ; ".join(figures)
        self.assertTrue(text.startswith("lu ; chargé en 80 ms ; 1re image à 1580 ms ; "
                                        "vidéo 1280x720"), text)
        self.assertIn("position lue par l'émetteur +5.0 s en 5 s", text)
        self.assertIn("son de -57.8 à -57.8 dB sur 4 s (tonalité attendue à -57.8)", text)

    def test_what_the_device_cannot_play_and_says_so_is_refused_cleanly(self):
        verdict, figures, failures, _ = self.judged(
            dict(META, size="853x480"), refused(), SENDER_REFUSED, shots=None)
        self.assertEqual((judge.REFUSED, []), (verdict, failures))
        self.assertEqual(["refusé : its pictures cannot be decoded (player info 805, "
                          "-2147483648)",
                          "erreur rendue à l'émetteur 1540 ms après la demande",
                          "« playing » dit 36 ms avant"], figures)

    def test_a_format_every_device_plays_and_that_is_refused_is_a_defect(self):
        # The playlist under an address that does not say it is one, as the application
        # refused it before its relay gave it to the player: said cleanly, in 65 ms.
        log = refused(told_at="09.165", why="player error 1 (-2147483648)", playing_at=None)
        verdict, figures, failures, _ = self.judged(
            dict(META, expected="played"), log, SENDER_REFUSED, shots=None)
        self.assertEqual(judge.FAIL, verdict)
        self.assertEqual(["refusé alors que tout appareil lit ce format (formats.conf)"],
                         failures)
        self.assertEqual("refusé : player error 1 (-2147483648)", figures[0])
        # What the decoders of the device decide is refused cleanly, as before.
        for expected in ("device", "refused"):
            verdict, _, failures, _ = self.judged(
                dict(META, expected=expected), log, SENDER_REFUSED, shots=None)
            self.assertEqual((judge.REFUSED, []), (verdict, failures))

    def test_what_is_no_medium_and_is_played_is_a_defect(self):
        verdict, _, failures, _ = self.judged(expected="refused")
        self.assertEqual(judge.FAIL, verdict)
        self.assertEqual(["lu alors qu'il n'y a là aucun média"], failures)
        for expected in ("played", "device"):
            self.assertEqual(judge.PASS, self.judged(expected=expected)[0])

    def test_a_format_fares_through_its_sender_as_it_did_by_its_web_address(self):
        through = dict(META, id="fmt-relay-range", handed="sender",
                       expected="like:fmt-hls-range")
        # Alone in its run it is compared with nothing.
        verdict, figures, failures, _ = self.judged(
            through, refused(), SENDER_REFUSED, shots=None, name="fmt-relay-range")
        self.assertEqual((judge.REFUSED, []), (verdict, failures))
        self.assertEqual("non comparé à fmt-hls-range, qui n'est pas de ce passage",
                         figures[-1])
        # Refused by its web address as well: the device decides.
        judge.write_row(self.scenario(dict(META, id="fmt-hls-range"), refused(),
                                      {"main": (SENDER_REFUSED, 0)}, name="fmt-hls-range"),
                        self.thresholds)
        verdict, _, failures, _ = self.judged(
            through, refused(), SENDER_REFUSED, shots=None, name="fmt-relay-range")
        self.assertEqual((judge.REFUSED, []), (verdict, failures))
        # Played by its web address: the relay of the application is what refuses it.
        judge.write_row(self.scenario(
            dict(META, id="fmt-hls-range", shots="a:1280x720,b:1280x720", moving="a,b"),
            played(), {"main": (SENDER_PLAYED, 0)}, SHOTS, name="fmt-hls-range"),
            self.thresholds)
        verdict, _, failures, _ = self.judged(
            through, refused(), SENDER_REFUSED, shots=None, name="fmt-relay-range")
        self.assertEqual(judge.FAIL, verdict)
        self.assertEqual(["refusé alors que le même média est lu par son adresse web "
                          "(fmt-hls-range)"], failures)
        self.assertEqual(judge.PASS, self.judged(
            dict(through, shots="a:1280x720,b:1280x720", moving="a,b"),
            name="fmt-relay-range")[0])

    def test_an_error_that_comes_after_a_long_wait_is_not_a_clean_refusal(self):
        verdict, _, failures, _ = self.judged(
            META, refused(told_at="39.110", why="not loaded within 30 s", playing_at=None),
            SENDER_REFUSED, shots=None)
        self.assertEqual(judge.FAIL, verdict)
        self.assertEqual(["erreur rendue 30010 ms après la demande (seuil 5000)"], failures)

    def test_an_error_the_sender_never_hears_of_is_a_defect(self):
        log = refused().replace("state=stopped, reason=error", "state=stopped")
        verdict, _, failures, _ = self.judged(META, log, SENDER_REFUSED.replace(
            "event: video stopped (error)\n", ""), shots=None)
        self.assertEqual(judge.FAIL, verdict)
        self.assertIn("erreur du lecteur non rendue à l'émetteur", failures[0])

    def test_playback_told_for_seconds_before_the_error_is_a_defect(self):
        verdict, _, failures, _ = self.judged(
            META, refused(told_at="13.900", playing_at="10.604"), SENDER_REFUSED, shots=None)
        self.assertEqual(judge.FAIL, verdict)
        self.assertEqual(["lecture annoncée 3296 ms avant l'erreur, sans image ni son"],
                         failures)

    def test_a_sender_that_still_reads_playback_after_the_error_is_a_defect(self):
        # The error was told, in time, and the screen closed; but what the sender reads
        # of the receiver afterwards is still a video that plays.
        still = SENDER_REFUSED + "t+3 s: position 1.4 of 12.0, rate 1.0, ready true\n"
        verdict, _, failures, _ = self.judged(
            dict(META, size="853x480"), refused(), still, shots=None)
        self.assertEqual(judge.FAIL, verdict)
        self.assertEqual(["l'émetteur lit encore une lecture en cours après l'erreur"],
                         failures)
        # A last reading that finds nothing playing is what a refusal leaves.
        over = SENDER_REFUSED + "t+3 s: position null of null, rate 0.0, ready false\n"
        verdict, _, failures, _ = self.judged(
            dict(META, size="853x480"), refused(), over, shots=None)
        self.assertEqual((judge.REFUSED, []), (verdict, failures))

    def test_a_wait_without_an_end_is_a_defect(self):
        verdict, _, failures, _ = self.judged(
            dict(META, timeouts="Player: first picture drawn"), app_log(*asked()),
            SENDER_WAITED, shots=None)
        self.assertEqual(judge.FAIL, verdict)
        self.assertEqual(["attente dépassée : Player: first picture drawn",
                          "ni lecture ni erreur rendue à l'émetteur (événements reçus : "
                          "loading)"], failures)

    def test_a_black_screen_told_as_playback_is_a_defect(self):
        verdict, _, failures, _ = self.judged(
            META, played(screen="none yet", picture=False), shots=None)
        self.assertEqual(judge.FAIL, verdict)
        self.assertIn("écran noir annoncé comme lecture (state=PLAYING, screen=none yet "
                      "2.0 s après le début de la lecture)", failures)
        self.assertIn("aucune image dessinée", failures)

    def test_pictures_shown_in_another_shape_than_theirs_are_a_defect(self):
        # A video turned a quarter by its metadata, played lying down all the same.
        verdict, _, failures, _ = self.judged(size="720x1280")
        self.assertEqual(judge.FAIL, verdict)
        box = ("image dans le cadre 1920:1080:0:0 au lieu de 607:1080:656:0 (720x1280 sur "
               "un écran 1920x1080)")
        self.assertEqual(["vidéo annoncée en 1280x720 au lieu de 720x1280", box, box],
                         failures)

    def test_a_video_played_as_a_sound_is_a_defect(self):
        verdict, _, failures, _ = self.judged(META, played(size="0x0", sound=True),
                                              shots=None)
        self.assertEqual(judge.FAIL, verdict)
        self.assertEqual(["lu comme un son sans image : les images ne sont pas jouées"],
                         failures)

    def test_a_sound_is_played_when_the_screen_says_so_and_the_tone_is_heard(self):
        verdict, figures, failures, _ = self.judged(
            dict(META, content="sound", size="0x0"), played(size="0x0", sound=True),
            shots=None)
        self.assertEqual((judge.PASS, []), (verdict, failures))
        self.assertNotIn("1re image", " ; ".join(figures))

    def test_playback_without_a_sound_is_a_defect(self):
        silent = mixer(history=False)
        verdict, _, failures, _ = self.judged(mixer_state=silent)
        self.assertEqual(judge.FAIL, verdict)
        self.assertEqual(["aucun son n'est sorti du mélangeur pendant la lecture"], failures)

    def test_a_sound_that_is_not_the_tone_is_a_defect(self):
        noise = mixer(powers=(-57.8, -57.8, -46.5, -60.0, -57.8, -57.8, -57.8,
                                           -57.8, -57.8, -57.8, -57.8, -57.8))
        verdict, _, failures, _ = self.judged(mixer_state=noise)
        self.assertEqual(judge.FAIL, verdict)
        self.assertEqual(["le son joué n'est pas la tonalité envoyée : 2 s sur 4 hors de "
                          "-57.8 ± 0.3 dB (de -60 à -46.5)"], failures)

    def test_a_tone_with_a_part_of_each_second_missing_is_a_defect(self):
        # A tenth of each second played as silence: what the mixer gave out for a sound
        # that lost one frame in ten. A quarter: 1.25 dB under the tone.
        for power in (-58.3, -59.0):
            holes = mixer(powers=(power,) * 12)
            verdict, _, failures, _ = self.judged(mixer_state=holes)
            self.assertEqual(judge.FAIL, verdict, power)
            self.assertEqual(["le son joué n'est pas la tonalité envoyée : 4 s sur 4 hors "
                              "de -57.8 ± 0.3 dB (de %g à %g)" % (power, power)], failures)
        # What the mixer of the bench gave out for the format furthest from the tone.
        self.assertEqual(judge.PASS, self.judged(mixer_state=mixer(powers=(-57.9,) * 12))[0])

    def test_a_sound_the_player_says_it_cannot_decode_is_a_defect(self):
        log = played() + app_log(("10.700", "Player: the sound of http://192.168.7.52:8672/"
                                  "formats/ac3.mp4 from 0.0 s at rate 1.0 cannot be decoded "
                                  "(player info 804, -1010); the pictures play on without it"))
        verdict, _, failures, _ = self.judged(receiver=log)
        self.assertEqual(judge.FAIL, verdict)
        self.assertEqual(["le son n'est pas décodé (player info 804, -1010) : lecture "
                          "annoncée sans son"], failures)
        # Whatever the load of the machine: a decoder that is not there is not late.
        verdict, _, _, _ = self.judged(receiver=log, load_after="55.0")
        self.assertEqual(judge.FAIL, verdict)
        verdict, _, _, _ = self.judged(receiver=played(stop=False), load_after="55.0")
        self.assertEqual(judge.INCONCLUSIVE, verdict)

    def test_a_mixer_that_cannot_be_read_fails_unless_the_thresholds_say_not_to_look(self):
        verdict, _, failures, _ = self.judged(mixer_state="")
        self.assertEqual(judge.FAIL, verdict)
        self.assertEqual(["contenu du son non vérifié : pas de relevé du mélangeur"], failures)
        self.thresholds = dict(self.thresholds, **{"audio.level_check": 0})
        verdict, figures, failures, _ = self.judged(mixer_state="")
        self.assertEqual((judge.PASS, []), (verdict, failures))
        self.assertIn("contenu du son non vérifié", figures)

    def test_a_media_screen_left_in_front_is_a_defect_played_or_refused(self):
        left = "tv.mooncast.receiver/.MediaActivity"
        verdict, _, failures, _ = self.judged(front=left)
        self.assertEqual(judge.FAIL, verdict)
        self.assertEqual(["l'écran de lecture est resté en avant à la fin (%s)" % left],
                         failures)
        verdict, _, failures, _ = self.judged(
            dict(META, front=left), refused(), SENDER_REFUSED, shots=None)
        self.assertEqual(judge.FAIL, verdict)
        self.assertEqual(["l'écran de lecture est resté en avant à la fin (%s)" % left],
                         failures)
        verdict, _, failures, _ = self.judged(front="")
        self.assertEqual(["écran en avant à la fin illisible : fermeture de l'écran non "
                          "vérifiée"], failures)

    def test_a_stop_that_does_not_stop_the_video_is_a_defect(self):
        verdict, _, failures, _ = self.judged(receiver=played(stop=False))
        self.assertEqual(judge.FAIL, verdict)
        self.assertEqual(["l'arrêt demandé par l'émetteur n'a pas arrêté la vidéo"], failures)

    def test_the_table_counts_what_was_refused_and_fails_nothing_for_it(self):
        run = self.root.name
        rows = {"fmt-mp4": (dict(META, shots="a:1280x720,b:1280x720", moving="a,b"), played(),
                            SENDER_PLAYED, SHOTS),
                "fmt-odd": (dict(META, id="fmt-odd", title="format : largeur impaire"),
                            refused(), SENDER_REFUSED, None)}
        for name, (meta, log, sender, shots) in rows.items():
            judge.write_row(self.scenario(meta, log, {"main": (sender, 0)}, shots, name=name,
                                          mixer_state=MIXER), self.thresholds)
        with open(os.path.join(run, "order.txt"), "w", encoding="utf-8") as order:
            order.write("fmt-mp4\nfmt-odd\n")
        text, status = judge.table(run)
        self.assertEqual(0, status)
        self.assertIn("| format : largeur impaire | refusé proprement | refusé : its pictures",
                      text)
        self.assertIn("2 scénarios : 1 réussis, 0 en échec, 0 non concluants, 0 non joués, "
                      "1 refusés proprement.", text)
        # A format the application refuses and every device plays fails the run.
        judge.write_row(self.scenario(
            dict(META, id="fmt-odd", title="format : HLS", expected="played"), refused(),
            {"main": (SENDER_REFUSED, 0)}, None, name="fmt-odd", mixer_state=MIXER),
            self.thresholds)
        text, status = judge.table(run)
        self.assertEqual(1, status)
        self.assertIn("2 scénarios : 1 réussis, 1 en échec, 0 non concluants, 0 non joués.",
                      text)


class PlayedLevelTest(unittest.TestCase):
    def test_the_volume_of_a_track_of_the_player_is_that_of_its_output_and_of_the_app(self):
        # A video that played from 10.6 to 17.7: six whole seconds of the mixer lie in
        # between, of which the first and the last hold the edges of the sound.
        heard = sound_level.played_level(MIXER, 3866, 14 * 60 + 10.6, 14 * 60 + 17.7)
        self.assertIsNone(heard.unreadable)
        self.assertEqual(-40, heard.gain)
        self.assertAlmostEqual(-57.76, heard.expected, places=2)
        self.assertEqual([-57.8] * 4, heard.powers)

    def test_a_track_of_another_application_is_not_this_one(self):
        heard = sound_level.played_level(MIXER, 1234, 14 * 60 + 10.6, 14 * 60 + 17.7)
        self.assertEqual("le mélangeur ne dit rien d'une piste de l'appli pendant la lecture",
                         heard.unreadable)

    def test_a_mixer_without_the_volume_of_its_outputs_cannot_be_read(self):
        older = MIXER.replace("PortVol dB", "Pan       ")
        heard = sound_level.played_level(older, 3866, 14 * 60 + 10.6, 14 * 60 + 17.7)
        self.assertEqual("volume de la piste de l'appli illisible", heard.unreadable)


class FamilyListTest(unittest.TestCase):
    def lines(self):
        with open(os.path.join(HERE, "formats.conf"), encoding="utf-8") as conf:
            return [line.rstrip("\n").split("|") for line in conf
                    if line.strip() and not line.startswith("#")]

    def test_every_line_says_what_is_played_and_what_is_expected_of_it(self):
        lines = self.lines()
        self.assertEqual(len(lines), len({line[0] for line in lines}))
        for line in lines:
            self.assertEqual(7, len(line), line)
            identifier, file, content, size, handed, expected, title = line
            self.assertRegex(identifier, r"^fmt-[a-z0-9-]+$")
            self.assertIn(content, ("video", "sound"))
            self.assertRegex(size, r"^\d+x\d+$")
            self.assertEqual(content == "sound", size == "0x0", line)
            self.assertIn(handed, ("web", "sender", "sender-all"))
            self.assertTrue(title.startswith("format : "), line)
            # Only a playlist can be read through its sender.
            self.assertTrue(handed == "web" or file.endswith(".m3u8"), line)
            # What must become of it: said outright, or the same medium by its web
            # address, played earlier in the run.
            if expected.startswith("like:"):
                earlier = [other for other in lines[:lines.index(line)]
                           if other[0] == expected[len("like:"):]]
                self.assertEqual([(file, "web")], [(other[1], other[4]) for other in earlier],
                                 line)
                self.assertNotEqual("web", handed, line)
            else:
                self.assertIn(expected, ("played", "refused", "device"), line)
        # What is no medium must be refused, and nothing else must.
        self.assertEqual(["fmt-garbage", "fmt-page", "fmt-missing"],
                         [line[0] for line in lines if line[5] == "refused"])

    def test_the_family_named_in_the_environment_is_the_one_listed(self):
        def listed(family):
            env = dict(os.environ)
            env.pop("MATRIX_FAMILY", None)
            if family:
                env["MATRIX_FAMILY"] = family
            done = subprocess.run(["bash", os.path.join(HERE, "..", "matrix.sh"), "--list"],
                                  env=env, capture_output=True, text=True)
            return done.returncode, [line.split()[0] for line in done.stdout.splitlines()]

        formats = [line[0] for line in self.lines()]
        status, base = listed(None)
        self.assertEqual(0, status)
        self.assertIn("link-mp4", base)
        self.assertFalse(set(base) & set(formats))
        self.assertEqual((0, formats), listed("formats"))
        self.assertEqual((0, base + formats), listed("all"))
        self.assertEqual((3, []), listed("no-such-family"))


class FormatsMediaTest(unittest.TestCase):
    """The media are made for real, with the ffmpeg of this machine: about 15 s."""

    FFMPEG = os.environ.get("BENCH_FFMPEG", "/opt/homebrew/bin/ffmpeg")

    @unittest.skipUnless(os.access(FFMPEG, os.X_OK), "no ffmpeg on this machine")
    def test_the_bench_makes_every_file_the_family_names(self):
        with tempfile.TemporaryDirectory() as home:
            env = dict(os.environ, BENCH_HOME=home)
            media = os.path.join(home, "avd", "run", "media")
            script = os.path.join(HERE, "..", "emulator", "media.sh")
            plain = subprocess.run(["bash", script], env=env, capture_output=True, text=True)
            self.assertEqual(0, plain.returncode, plain.stderr)
            self.assertFalse(os.path.exists(os.path.join(media, "formats")))
            made = subprocess.run(["bash", script, "--formats"], env=env, capture_output=True,
                                  text=True)
            self.assertEqual(0, made.returncode, made.stderr)
            self.assertNotIn("Not made", made.stderr)
            for line in FamilyListTest.lines(self):
                file = line[1].split("?")[0]
                if file == "missing.mp4":
                    self.assertFalse(os.path.exists(os.path.join(media, "formats", file)))
                    continue
                # A stream without an end is made by the media server from "vod.m3u8".
                if os.path.basename(file) == "live.m3u8":
                    file = os.path.join(os.path.dirname(file), "vod.m3u8")
                # A link that leads elsewhere is a note beside its name, and leads to
                # a file that is there.
                if os.path.dirname(file) == "hls-go":
                    file += ".redirect"
                    with open(os.path.join(media, "formats", file)) as note:
                        led = os.path.join(media, "formats", "hls-go", note.read().strip())
                    self.assertTrue(os.path.isfile(led), led)
                path = os.path.join(media, "formats", file)
                self.assertTrue(os.path.isfile(path) and os.path.getsize(path) > 0, file)
            # The index of the whole file where each name says it is.
            def at(name, mark):
                with open(os.path.join(media, "formats", name), "rb") as source:
                    return source.read().find(mark)
            self.assertLess(at("main.mp4", b"moov"), at("main.mp4", b"mdat"))
            self.assertGreater(at("moov-end.mp4", b"moov"), at("moov-end.mp4", b"mdat"))
            self.assertGreater(at("frag.mp4", b"moof"), 0)
            self.assertEqual(-1, at("main.mp4", b"moof"))
            # Every sound holds the tone at its power: the judge knows no other level,
            # and an encoder that writes it lower would pass for a sound with holes.
            sounds = [line[1] for line in FamilyListTest.lines(self) if line[2] == "sound"]
            self.assertIn("tone.mp3", sounds)
            for file in sounds + ["main.mp4", "ac3.mp4", "eac3.mp4", "ima4.mov", "mjpeg.mov"]:
                level = self.level(os.path.join(media, "formats", file))
                self.assertAlmostEqual(sound_level.TONE_DB, level, delta=0.15, msg=file)

    def level(self, path):
        """The power of the sound of the file at `path` from its 2nd to its 11th second,
        dB: ffmpeg decodes it and writes nothing."""
        done = subprocess.run(
            [self.FFMPEG, "-hide_banner", "-nostdin", "-i", path, "-vn", "-af",
             "atrim=start=1:end=11,astats=metadata=0:measure_overall=RMS_level:"
             "measure_perchannel=none", "-f", "null", "-"], capture_output=True, text=True)
        found = re.findall(r"RMS level dB: (-?[\d.]+)", done.stderr)
        self.assertTrue(found, done.stderr[-400:])
        return float(found[-1])


if __name__ == "__main__":
    unittest.main()
