package tv.mooncast.receiver.harness;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Hands a video address or a photo to a receiver from the command line, to try a receiver
 * (the harness, or the Android application) without a phone:
 *
 * <pre>PlaybackSenderMain HOST PORT play URL [options]
 *PlaybackSenderMain HOST PORT photo FILE [options]</pre>
 *
 * It prints each event the receiver pushes and, for a video, the state it reads every
 * second, then stops what it showed.
 */
public final class PlaybackSenderMain {
    private static final String USAGE = String.join("\n",
            "Usage: PlaybackSenderMain HOST PORT play URL [options]",
            "       PlaybackSenderMain HOST PORT photo FILE [options]",
            "  --for SECONDS         how long to leave it on screen (default 10)",
            "  --wait-start SECONDS  count the seconds of --for from the first reading that",
            "                        finds the video playing, waited for this long at the most,",
            "                        and leave as soon as the receiver says the video is over:",
            "                        for a video that may take long to start, or never start",
            "  --start SECONDS       where the video starts (default 0)",
            "  --seek-after S:POS    after S seconds, move the video to POS seconds",
            "  --pause-after S       after S seconds, pause the video for two seconds",
            "  --as-iphone           hand the video over as an iPhone does: its play request, its",
            "                        properties and its speed, then a reading of the state at once",
            "  --muted-page          with --as-iphone, as for a video the page played without",
            "                        sound: muted, then the property that takes the silence off",
            "  --media-type TYPE     with --as-iphone: file (default) or streaming",
            "  --through-sender      URL is a live-stream playlist, media or master: hand it over",
            "                        under an address only this sender reads (mlhls://localhost/...)",
            "                        and give its playlists when the receiver asks for them on the",
            "                        channel of events; the segments, their header and their key",
            "                        keep their web addresses",
            "  --segments-too        with --through-sender: the segments, their header and their",
            "                        key as well are given by this sender, each when the receiver",
            "                        asks for it",
            "  --segments-redirected with --through-sender: the segments, their header and their",
            "                        key as well are named by addresses only this sender reads,",
            "                        and for each it answers 302 with its web address. That is",
            "                        what the application YouTube was measured to do from an",
            "                        iPhone on 15 November 2026 (playlists given, pieces answered",
            "                        302): of all these options, --through-sender",
            "                        --segments-redirected is the one that resembles it",
            "  --sender-says WHAT    with --through-sender, what is answered for the media",
            "                        playlist: protected (it names a key of protected content),",
            "                        no (a refusal), nothing (no answer at all), huge (31 MB of",
            "                        short lines, more than a receiver has to read), full (the",
            "                        playlist with lines of comment up to 4 MB exactly, the",
            "                        largest the app of the receiver reads) or elsewhere (302",
            "                        with the web address of the playlist, which no real",
            "                        sender was seen to answer for one)",
            "  --one-behind          with --through-sender: once two resources were asked for at",
            "                        the same time, or one was asked for before the answer to",
            "                        the event of a state just before it (such an answer takes",
            "                        30 ms here), deal with each event of the receiver only when",
            "                        the next one arrives, for good. That is what an iPhone was",
            "                        measured to do on 16 and 17 November 2026, its video",
            "                        failing ten seconds after the receiver had nothing more to",
            "                        say",
            "  --ahead N             with photo: once it is shown, give FILE N more times for the",
            "                        receiver to keep, as the photos a swipe would show next",
            "  --next-after S        with --ahead: after S seconds, ask for the first of them by",
            "                        its key, and send it when the receiver says it is gone",
            "  --no-stop             leave without stopping what is shown",
            "  --device ID           the device the sender says it is in every request, six",
            "                        bytes written as 02:00:00:00:0B:01, as an iPhone says it",
            "  --identity FILE       the key of a sender that paired by the code with",
            "                        FakeSenderMain --pair-code-file F --identity FILE: each",
            "                        connection says it is that sender (pair-verify) before",
            "                        its first request, as where the code is required",
            "  --session             open a session without a stream first, on a connection of",
            "                        its own, and read its volume, as an iPhone does before it",
            "                        hands a video over; without --device it says it is",
            "                        02:00:00:00:0B:01",
            "  --volume-before DB    set this volume on that session before the video is handed",
            "                        over",
            "  --volumes LIST        set these volumes on that session, in decibels and separated",
            "                        by commas, one a second while the video is there: what the",
            "                        volume keys of an iPhone send (-1.875 a step, -144 for none)",
            "  --volumes-after S     the first of them S seconds after the hand-over (default 3)",
            "  --select-first WHAT   with --as-iphone, the tracks chosen right after the play",
            "                        request, as an iPhone does at each video: off, auto,",
            "                        sub:TAG[:NAME], cc:TAG[:NAME], translated:INTO:FROM or",
            "                        sound:TAG[:NAME] (TAG as en or fr-FR)",
            "  --select-after S:WHAT after S seconds, choose the tracks WHAT, or send a body that is",
            "                        no property list for broken, three times as an iPhone says a",
            "                        choice, then read the property enableTrack; may be repeated");

    private PlaybackSenderMain() {}

    public static void main(String[] args) throws Exception {
        if (args.length < 4 || !(args[2].equals("play") || args[2].equals("photo"))) {
            System.err.println(USAGE);
            System.exit(2);
        }
        double seconds = 10;
        double start = 0;
        double seekAfter = -1;
        double seekTo = 0;
        double pauseAfter = -1;
        double waitStart = -1;
        boolean stop = true;
        int ahead = 0;
        double nextAfter = -1;
        boolean asIphone = false;
        boolean mutedPage = false;
        String mediaType = "file";
        boolean throughSender = false;
        SenderOrigin.Pieces pieces = SenderOrigin.Pieces.ON_THE_WEB;
        SenderOrigin.Says says = SenderOrigin.Says.PLAYLIST;
        boolean oneBehind = false;
        boolean session = false;
        Double volumeBefore = null;
        double[] volumes = {};
        int volumesAfter = 3;
        String selectFirst = null;
        Map<Integer, List<String>> selectAfter = new TreeMap<>();
        FakeSender.Options options = new FakeSender.Options();
        for (int i = 4; i < args.length; i++) {
            switch (args[i]) {
                case "--for": seconds = Double.parseDouble(args[++i]); break;
                case "--start": start = Double.parseDouble(args[++i]); break;
                case "--seek-after": {
                    String[] parts = args[++i].split(":");
                    seekAfter = Double.parseDouble(parts[0]);
                    seekTo = Double.parseDouble(parts[1]);
                    break;
                }
                case "--pause-after": pauseAfter = Double.parseDouble(args[++i]); break;
                case "--wait-start": waitStart = Double.parseDouble(args[++i]); break;
                case "--as-iphone": asIphone = true; break;
                case "--muted-page": mutedPage = true; break;
                case "--media-type": mediaType = args[++i]; break;
                case "--through-sender": throughSender = true; break;
                case "--segments-too": pieces = SenderOrigin.Pieces.GIVEN; break;
                case "--segments-redirected": pieces = SenderOrigin.Pieces.ELSEWHERE; break;
                case "--sender-says":
                    says = SenderOrigin.Says.valueOf(args[++i].toUpperCase(Locale.ROOT));
                    break;
                case "--one-behind": oneBehind = true; break;
                case "--ahead": ahead = Integer.parseInt(args[++i]); break;
                case "--next-after": nextAfter = Double.parseDouble(args[++i]); break;
                case "--no-stop": stop = false; break;
                case "--device": options.device(args[++i]); break;
                case "--identity":
                    // A sender that paired by the code: it never asks for pair-setup.
                    options.identity(FakeSenderMain.identitySeed(new File(args[++i])))
                            .pairSetup(false);
                    break;
                case "--session": session = true; break;
                case "--volume-before": volumeBefore = Double.parseDouble(args[++i]); break;
                case "--volumes": volumes = VolumeList.decibels(args[++i]); break;
                case "--volumes-after": volumesAfter = Integer.parseInt(args[++i]); break;
                case "--select-first": selectFirst = args[++i]; break;
                case "--select-after": {
                    String[] parts = args[++i].split(":", 2);
                    selectAfter.computeIfAbsent(Integer.parseInt(parts[0]),
                            second -> new ArrayList<>()).add(parts[1]);
                    break;
                }
                default:
                    System.err.println("Unknown option " + args[i] + "\n" + USAGE);
                    System.exit(2);
            }
        }
        if (selectFirst != null && (!asIphone || selectFirst.equals(SenderSelections.BROKEN))) {
            System.err.println("--select-first goes with --as-iphone, and is no broken body\n"
                    + USAGE);
            System.exit(2);
        }
        session |= volumeBefore != null || volumes.length > 0;
        if (session && options.device == null) options.device(MirroredHandOver.DEFAULT_DEVICE);
        try (FakeSender device = new FakeSender(args[0], Integer.parseInt(args[1]), options)) {
            if (session) {
                device.connect();
                device.info();
                device.pair();
                device.setupSession();
                System.out.println("session: open, the receiver says "
                        + device.readVolume().trim());
                device.record();
                if (volumeBefore != null) {
                    device.setVolume(volumeBefore);
                    System.out.println("session: volume " + volumeBefore
                            + " dB set before the video");
                }
            }
            PlaybackSender sender = device.playback();
            // An iPhone does not ask for this description; a Mac does.
            if (!asIphone) System.out.println("Receiver: " + sender.serverInfo());
            sender.openEvents();
            int printed = 0;
            if (args[2].equals("photo")) {
                File file = new File(args[3]);
                byte[] image = Files.readAllBytes(file.toPath());
                sender.photo(image, file.getName(), "Dissolve");
                System.out.println("Photo sent: " + file.length() + " bytes");
                for (int next = 1; next <= ahead; next++) {
                    int status = sender.photo(image, "ahead-" + next, null, "cacheOnly").status();
                    System.out.println("Photo ahead-" + next + " given to keep: " + status);
                }
                if (ahead > 0 && nextAfter >= 0 && nextAfter < seconds) {
                    Thread.sleep((long) (nextAfter * 1000));
                    showNext(sender, image);
                    Thread.sleep((long) ((seconds - nextAfter) * 1000));
                } else {
                    Thread.sleep((long) (seconds * 1000));
                }
            } else {
                String address = args[3];
                if (throughSender) {
                    SenderOrigin origin = new SenderOrigin(address, pieces, says);
                    sender.answerResources(origin);
                    sender.fallBehindWhenAskedTwoAtOnce(oneBehind);
                    address = origin.address();
                    System.out.println("Handing over " + address + " for " + args[3]);
                }
                if (selectFirst != null) {
                    sender.selectAtHandOver(SenderSelections.of(selectFirst));
                }
                if (asIphone) {
                    sender.handOverAsIphone(address, 0, start, mediaType, mutedPage);
                } else {
                    sender.play(address, 0, start);
                }
                // What the iPhone did after each state it read points to a first reading
                // within 0.14 s of its play request, and one every second from there.
                if (asIphone) printState(sender, "t+0 s");
                printed = printEvents(sender, printed);
                // Without --wait-start every second counts. With it, those of the readings
                // that find the video playing do, once it has started in time.
                int played = 0;
                for (int second = 1; waitStart < 0 ? second <= seconds
                        : played < seconds && (played > 0 || second <= waitStart); second++) {
                    Thread.sleep(1000);
                    int step = second - volumesAfter;
                    if (step >= 0 && step < volumes.length) {
                        device.setVolume(volumes[step]);
                        System.out.println("t+" + second + " s: volume " + volumes[step]
                                + " dB set on the session");
                    }
                    if (second == (int) seekAfter) sender.scrub(seekTo);
                    for (String what : selectAfter.getOrDefault(second, List.of())) {
                        System.out.println("selection sent at t+" + second + " s: " + what
                                + " -> " + SenderSelections.send(sender, what, 3));
                    }
                    if (second == (int) pauseAfter) sender.rate(0);
                    if (pauseAfter >= 0 && second == (int) pauseAfter + 2) sender.rate(1);
                    if (printState(sender, "t+" + second + " s")) played++;
                    printed = printEvents(sender, printed);
                    if (waitStart >= 0 && isOver(sender)) break;
                }
                if (waitStart >= 0 && played == 0 && !isOver(sender)) {
                    System.out.println("never started: neither playing nor over after "
                            + (int) waitStart + " s");
                }
                for (String asked : sender.resourceRequests()) {
                    System.out.println("resource asked: " + asked);
                }
            }
            if (stop) sender.stop();
            printEvents(sender, printed);
        }
    }

    /**
     * Asks for the first photo given ahead by its key, as a swipe does; a receiver that
     * no longer keeps it says so, and is sent the photo itself.
     */
    private static void showNext(PlaybackSender sender, byte[] image) throws Exception {
        int status = sender.photo(null, "ahead-1", "SlideLeft", "displayCached").status();
        System.out.println("Photo ahead-1 asked for by its key: " + status);
        if (status == 412) {
            sender.photo(image, "ahead-1", "SlideLeft");
            System.out.println("Photo ahead-1 sent again: shown");
        }
    }

    /** Prints the state read now; true when it is that of a video that plays. */
    private static boolean printState(PlaybackSender sender, String when) throws Exception {
        Map<String, Object> info = sender.playbackInfo();
        System.out.println(when + ": position " + info.get("position") + " of "
                + info.get("duration") + ", rate " + info.get("rate") + ", ready "
                + info.get("readyToPlay"));
        return Boolean.TRUE.equals(info.get("readyToPlay"))
                && info.get("rate") instanceof Number
                && ((Number) info.get("rate")).doubleValue() > 0;
    }

    /** True once the receiver said that the video is stopped: ended, failed or taken away. */
    private static boolean isOver(PlaybackSender sender) {
        for (Map<String, Object> event : sender.events()) {
            if ("stopped".equals(event.get("state"))) return true;
        }
        return false;
    }

    private static int printEvents(PlaybackSender sender, int from) {
        java.util.List<Map<String, Object>> events = sender.events();
        for (int i = from; i < events.size(); i++) {
            // A request for a resource tells no state of the video.
            if (PlaybackSender.asksResource(events.get(i))) continue;
            System.out.println("event: " + events.get(i).get("category") + " "
                    + events.get(i).get("state")
                    + (events.get(i).get("reason") == null ? "" : " (" + events.get(i).get("reason")
                            + ")"));
        }
        return events.size();
    }
}
