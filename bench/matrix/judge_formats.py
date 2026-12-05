"""Judges one scenario of the "formats" family: a video or a sound of one format handed
over by its address (bench/matrix/formats.conf, scenarios.sh).

What became of it is one of three things:

  played            its sender was told "playing" and reads a position that advances at
                    the speed of the video; when it has pictures one was drawn, the
                    screenshots hold it in the frame its proportions give it and differ;
                    its sound, the tone every medium of the family carries, came out of
                    the device's mixer at the tone's power every second
  refused cleanly   the player said why it cannot play it, its sender was told so within
                    "format.refusal_ms_max" of its request, and the media screen closed
  a defect          anything else: a black screen, a wait without an end, playback told
                    to the sender without a picture or without a sound, an error that
                    came late or left the media screen up

The first passes, the third fails. The second is the verdict "refused": what a device
refuses is a fact about the device and fails nothing, unless formats.conf says what must
become of that format (check_expected): one that every device plays, or that the same
run played by its web address, and that is refused is one the application refuses.

meta: content (video or sound), size (of the pictures as they are to be shown), front
(the activity in front once the scenario was over), expected (of formats.conf: played,
refused, device, or like: and the scenario it must fare like).
"""
import os
import re

import sound_level

MEDIA_SCREEN = "MediaActivity"


def first(scenario, pattern):
    """(time, match) of the first line of the receiver's log that matches, or None."""
    for time, message in scenario.lines:
        found = re.search(pattern, message)
        if found:
            return time, found
    return None


def check_screen_closed(report, scenario):
    front = scenario.meta.get("front", "")
    if not front:
        report.fail("écran en avant à la fin illisible : fermeture de l'écran non vérifiée")
    else:
        report.check(MEDIA_SCREEN not in front,
                     "l'écran de lecture est resté en avant à la fin (%s)" % front)


def check_expected(report, scenario, judge, outcome):
    """What became of the format, "played" or "refused", against what formats.conf says
    must become of it on any device."""
    expected = scenario.meta.get("expected", "device")
    if expected.startswith("like:"):
        # As the same medium fared by its web address, in the same run.
        other = expected[len("like:"):]
        try:
            with open(os.path.join(os.path.dirname(os.path.abspath(scenario.directory)),
                                   other, "row.tsv"), encoding="utf-8") as row:
                fared = row.read().rstrip("\n").split("\t")[2]
        except (OSError, IndexError):
            report.figure("non comparé à %s, qui n'est pas de ce passage" % other)
            return
        report.check(outcome != "refused" or fared != judge.PASS,
                     "refusé alors que le même média est lu par son adresse web (%s)" % other)
    elif outcome == "refused":
        report.check(expected != "played",
                     "refusé alors que tout appareil lit ce format (formats.conf)")
    else:
        report.check(expected != "refused", "lu alors qu'il n'y a là aucun média")


def check_sound(report, th, scenario, judge, start, end):
    """The tone came out of the mixer from `start` to `end`, at its power every second."""
    # A receiver that plays a video on without the sound its player cannot decode says so
    # in its log (the application did until it gave such a video up).
    silenced = first(scenario, r"Player: the sound of .* cannot be decoded \((.*)\)")
    if silenced:
        # The player says so itself: no load of the machine makes a decoder that is not
        # there.
        report.certain = True
        report.fail("le son n'est pas décodé (%s) : lecture annoncée sans son"
                    % silenced[1].group(1))
        return
    if not th["audio.level_check"]:
        report.figure("contenu du son non vérifié")
        return
    heard = sound_level.played_level(scenario.mixer, scenario.pid, start, end)
    if heard.unreadable:
        report.fail("contenu du son non vérifié : %s" % heard.unreadable)
        return
    if not heard.powers:
        report.fail("aucun son n'est sorti du mélangeur pendant la lecture")
        return
    tolerance = th["format.level_tolerance_db"]
    report.figure("son de %s à %s dB sur %d s (tonalité attendue à %.1f)" % (
        judge.number(min(heard.powers)), judge.number(max(heard.powers)),
        len(heard.powers), heard.expected))
    off = [power for power in heard.powers if abs(power - heard.expected) > tolerance]
    report.check(not off,
                 "le son joué n'est pas la tonalité envoyée : %d s sur %d hors de %.1f ± %s dB"
                 " (de %s à %s)" % (len(off), len(heard.powers), heard.expected,
                                   judge.number(tolerance),
                                   judge.number(min(off)) if off else "",
                                   judge.number(max(off)) if off else ""))


def judge_format(scenario, th, report, judge):
    """`judge` is the module judge.py, for what it shares with the other kinds."""
    sender = scenario.sender("main")
    content = scenario.meta.get("content", "video")
    if sender.status != 0:
        report.fail("l'émetteur s'est arrêté sur un échec (code %s)" % sender.status)
        return
    asked = first(scenario, r"^Media request POST /play ")
    loaded = first(scenario, r"Player: loaded in (\d+) ms")
    picture = first(scenario, r"Player: first picture drawn (\d+) ms after the request")
    sound_only = first(scenario, r"Player: a sound without pictures")
    error = first(scenario, r"Player: .* cannot be played: (.*)$")
    told_playing = first(scenario, r"Event for session .*state=playing")
    told_error = first(scenario, r"Event for session .*state=stopped, reason=error")
    measures = [(time, judge.MEASURES.search(message).groups())
                for time, message in scenario.lines if judge.MEASURES.search(message)]
    playing = [(time, groups) for time, groups in measures if groups[0] == "PLAYING"]

    if error:
        report.outcome = "refused"
        report.figure("refusé : %s" % error[1].group(1))
        if not report.check(told_error is not None and sender.saw("stopped", "error"),
                            "erreur du lecteur non rendue à l'émetteur (événements reçus : %s)"
                            % ", ".join(event[1] for event in sender.events)):
            return
        if asked is not None:
            waited = judge.elapsed(asked[0], told_error[0]) * 1000
            report.figure("erreur rendue à l'émetteur %.0f ms après la demande" % waited)
            report.check(waited <= th["format.refusal_ms_max"],
                         "erreur rendue %.0f ms après la demande (seuil %s)"
                         % (waited, judge.number(th["format.refusal_ms_max"])))
        if told_playing is not None and told_playing[0] != told_error[0]:
            before = judge.elapsed(told_playing[0], told_error[0]) * 1000
            # Told "playing" first: bounded as the black screen of a video that plays is.
            report.figure("« playing » dit %.0f ms avant" % before)
            report.check(before <= 2000,
                         "lecture annoncée %.0f ms avant l'erreur, sans image ni son" % before)
        report.check(not sender.readings or sender.readings[-1][2] != 1.0,
                     "l'émetteur lit encore une lecture en cours après l'erreur")
        check_screen_closed(report, scenario)
        check_expected(report, scenario, judge, "refused")
        return

    if not sender.saw("playing") or not playing:
        report.fail("ni lecture ni erreur rendue à l'émetteur (événements reçus : %s)"
                    % (", ".join(event[1] for event in sender.events) or "aucun"))
        return
    report.figure("lu")
    if report.check(loaded is not None, "pas de ligne de chargement"):
        report.figure("chargé en %s ms" % loaded[1].group(1))
    # Never a black screen told as playback: what says it plays has drawn a picture, or
    # shows that it is a sound, within two seconds.
    for time, groups in playing:
        if groups[3] == "none yet" and judge.elapsed(playing[0][0], time) > 2.0:
            report.fail("écran noir annoncé comme lecture (state=PLAYING, screen=none yet "
                        "%.1f s après le début de la lecture)"
                        % judge.elapsed(playing[0][0], time))
            break
    last = playing[-1][1]
    if content == "sound":
        report.check(sound_only is not None, "le récepteur n'a pas reconnu un son sans image")
        report.check(last[3] == "sound only",
                     "l'écran ne montre pas qu'un son joue (écran « %s »)" % last[3])
    elif sound_only is not None and picture is None:
        report.fail("lu comme un son sans image : les images ne sont pas jouées")
    else:
        if report.check(picture is not None, "aucune image dessinée"):
            report.figure("1re image à %s ms" % picture[1].group(1))
            report.check(int(picture[1].group(1)) <= th["format.first_picture_ms_max"],
                         "première image après %s ms (seuil %s)" % (
                             picture[1].group(1),
                             judge.number(th["format.first_picture_ms_max"])))
        wanted = scenario.meta.get("size", "")
        report.figure("vidéo %s" % last[2])
        report.check(last[2] == wanted, "vidéo annoncée en %s au lieu de %s" % (last[2], wanted))
        report.check(last[3] == "drawn", "écran « %s » en fin de lecture" % last[3])
        judge.check_shots(report, scenario, th["mirror.box_tolerance_px"])
    judge.check_advance(report, th, sender)
    stopped = scenario.said(r"stopped its video$")
    report.check(stopped is not None, "l'arrêt demandé par l'émetteur n'a pas arrêté la vidéo")
    check_sound(report, th, scenario, judge, playing[0][0],
                stopped if stopped is not None else playing[-1][0])
    check_screen_closed(report, scenario)
    check_expected(report, scenario, judge, "played")
