package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.AirPlayReceiver;
import tv.mooncast.receiver.airplay.MediaSelection;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.ReceiverConfig;
import tv.mooncast.receiver.airplay.ReceiverIdentity;
import tv.mooncast.receiver.airplay.ReceiverLog;

/** The sink of a trial with a real sender keeps what it was asked and answers as a player. */
public final class LoggingPlaybackSinkTest {
    @Rule public final Timeout limit = Timeout.seconds(30);
    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    private AirPlayReceiver receiver;
    private FakeSender device;

    @After public void stop() {
        if (device != null) device.close();
        if (receiver != null) receiver.close();
    }

    @Test public void itWritesDownTheRequestsKeepsThePhotosAndPlaysAsAClock() throws Exception {
        File out = folder.newFolder("out");
        receiver = new AirPlayReceiver(ReceiverConfig
                .builder("Trial", ReceiverIdentity.generate())
                .bindAddress(java.net.InetAddress.getLoopbackAddress()).controlPort(0)
                .mediaPlayback(true).build(), new CollectingSink(),
                new LoggingPlaybackSink(out, ReceiverLog.NONE, 2.0, 0));
        receiver.start();
        device = new FakeSender("127.0.0.1", receiver.port(), new FakeSender.Options());
        PlaybackSender sender = device.playback();
        sender.openEvents();

        sender.play("http://media.example/clock.mp4", 0.5, -1);
        Map<String, Object> info = sender.playbackInfo();
        assertEquals(2.0, info.get("duration"));
        assertEquals(true, info.get("readyToPlay"));
        double position = (Double) info.get("position");
        assertTrue("starts at the share asked for: " + position, position >= 1.0 && position < 1.9);
        sender.rate(0);
        double paused = (Double) sender.playbackInfo().get("position");
        Thread.sleep(50);
        assertEquals("a paused clock stands still", paused,
                (Double) sender.playbackInfo().get("position"), 0);
        sender.scrub(0.25);
        assertEquals(0.25, (Double) sender.playbackInfo().get("position"), 0);
        sender.scrub(1.9);
        sender.rate(1);
        // The sink sees the end when it is next asked where the video is, as a sender does.
        Thread.sleep(150);
        sender.playbackInfo();
        Map<String, Object> ended = sender.awaitEvent(
                event -> "ended".equals(event.get("reason")), 5_000);
        assertTrue(String.valueOf(sender.events()), ended != null);
        assertEquals(List.of("loading", "playing", "paused", "playing", "stopped"),
                PlaybackTest.states(sender));
        assertEquals(Map.of("readyToPlay", false), sender.playbackInfo());

        byte[] image = {(byte) 0xff, (byte) 0xd8, 3, 4, 5};
        sender.photo(image, "holiday", "Dissolve");
        sender.stop();
        File directory = new File(out, "playback");
        assertArrayEquals(image, Files.readAllBytes(new File(directory, "photo-0001.jpg").toPath()));
        String journal = new String(Files.readAllBytes(
                new File(directory, "requests.log").toPath()), StandardCharsets.UTF_8);
        for (String expected : new String[] {"play video request",
                "start share 0.5", "seek to 0.250 s", "rate 0.000", "the video reached its end",
                "photo 5 bytes written to ",
                "photo cleared"}) {
            assertTrue(expected + " missing from\n" + journal, journal.contains(expected));
        }
        assertFalse("Photo journal disclosed the asset key", journal.contains("holiday"));
        assertFalse(journal, journal.contains("stop at"));
    }

    @Test public void playbackJournalsOmitTheHost() throws Exception {
        String host = "fixture-source.example.test";
        String journals = playbackJournals("http://" + host + "/clip.mp4", Map.of());
        assertFalse("Playback journals disclosed the URL host", journals.contains(host));
    }

    @Test public void playbackJournalsOmitParameterNames() throws Exception {
        String parameter = "fixture-sender-field";
        String journals = playbackJournals("http://example.test/clip.mp4",
                Map.of(parameter, "fixture value"));
        assertFalse("Playback journals disclosed a parameter name", journals.contains(parameter));
    }

    @Test public void playbackJournalsOmitSenderSuppliedTrackNames() throws Exception {
        String name = "fixture-private-track";
        File out = folder.newFolder("tracks-privacy");
        LoggingPlaybackSink sink = new LoggingPlaybackSink(out, ReceiverLog.NONE, 60.0, 0);
        sink.onSelection(new MediaSelection(List.of(new MediaSelection.Group(
                MediaSelection.SUBTITLES, false, MediaSelection.Option.of("en", name)))));

        String journal = Files.readString(out.toPath().resolve("playback/requests.log"));
        assertTrue("Missing track choice event", journal.contains("tracks chosen: "));
        assertFalse("Playback journal disclosed the track name", journal.contains(name));
    }

    private String playbackJournals(String url, Map<String, Object> parameters) throws Exception {
        File out = folder.newFolder("privacy");
        List<String> lines = new ArrayList<>();
        ReceiverLog log = new ReceiverLog() {
            @Override public void info(String message) { lines.add(message); }
            @Override public void warn(String message, Throwable cause) { lines.add(message); }
        };
        LoggingPlaybackSink sink = new LoggingPlaybackSink(out, log, 60.0, 0);
        sink.onPlay(new PlaybackRequest(url, 0, 0, 1, parameters), status -> {});

        String recorded = Files.readString(out.toPath().resolve("playback/requests.log"));
        assertTrue("Missing recorded play event", recorded.contains("play "));
        assertTrue("Missing receiver play event",
                lines.stream().anyMatch(line -> line.startsWith("Playback sink: play ")));
        return String.join("\n", lines) + recorded;
    }

    /** The volume keys of an iPhone set the volume of its session: the video of its sender. */
    @Test public void itWritesDownTheVolumeItsSenderSetsOnItsSession() throws Exception {
        File out = folder.newFolder("volume");
        receiver = new AirPlayReceiver(ReceiverConfig
                .builder("Trial", ReceiverIdentity.generate())
                .bindAddress(java.net.InetAddress.getLoopbackAddress()).controlPort(0)
                .mediaPlayback(true).build(), new CollectingSink(),
                new LoggingPlaybackSink(out, ReceiverLog.NONE, 60.0, 0));
        receiver.start();
        device = new FakeSender("127.0.0.1", receiver.port(),
                new FakeSender.Options().device("02:00:00:00:0A:01"));
        device.connect();
        device.info();
        device.pair();
        device.setupSession();
        device.record();
        PlaybackSender sender = device.playback();
        sender.openEvents();
        sender.play("http://media.example/clock.mp4", 0, -1);

        device.setVolume(-7.5);

        String journal = new String(Files.readAllBytes(new File(new File(out, "playback"),
                "requests.log").toPath()), StandardCharsets.UTF_8);
        assertTrue(journal, journal.contains("volume -7.500 dB set on its sender's session"));
    }

    /** The subtitles the viewer of an iPhone chooses for its video, for a trial with it. */
    @Test public void itWritesDownTheTracksItsSenderChooses() throws Exception {
        File out = folder.newFolder("tracks");
        receiver = new AirPlayReceiver(ReceiverConfig
                .builder("Trial", ReceiverIdentity.generate())
                .bindAddress(java.net.InetAddress.getLoopbackAddress()).controlPort(0)
                .mediaPlayback(true).build(), new CollectingSink(),
                new LoggingPlaybackSink(out, ReceiverLog.NONE, 60.0, 0));
        receiver.start();
        device = new FakeSender("127.0.0.1", receiver.port(), new FakeSender.Options());
        PlaybackSender sender = device.playback();
        sender.openEvents();
        sender.play("http://media.example/clock.mp4", 0, -1);

        SenderSelections.send(sender, "off", 2);

        String journal = new String(Files.readAllBytes(new File(new File(out, "playback"),
                "requests.log").toPath()), StandardCharsets.UTF_8);
        assertTrue(journal, journal.contains("tracks chosen: groups=1\n"));
    }

    /**
     * The app holds a video a web page hands over on "loading" for 1.5 s, because an
     * iPhone does not run the clock of its page for one that is "playing" 0.14 s after its
     * request. This receiver said "playing" at once: a phone tried on it would have shown
     * the frozen clock again. Its clock is held like the player of the app: "loading" and
     * read as not ready, of no length, at its start; "playing", and moving, only after the
     * hold. A hold a trial sets is for every video, whoever hands it over.
     */
    @Test public void itsClockIsHeldOnLoadingBeforeItStarts() throws Exception {
        long holdMs = 400;
        File out = folder.newFolder("held");
        receiver = new AirPlayReceiver(ReceiverConfig
                .builder("Trial", ReceiverIdentity.generate())
                .bindAddress(java.net.InetAddress.getLoopbackAddress()).controlPort(0)
                .mediaPlayback(true).build(), new CollectingSink(),
                new LoggingPlaybackSink(out, ReceiverLog.NONE, 60.0, holdMs));
        receiver.start();
        device = new FakeSender("127.0.0.1", receiver.port(), new FakeSender.Options());
        PlaybackSender sender = device.playback();
        sender.openEvents();

        long askedNs = System.nanoTime();
        sender.play("http://media.example/clock.mp4", 0, 30);
        Map<String, Object> first = sender.playbackInfo();
        Map<String, Object> second = sender.playbackInfo();
        long readMs = (System.nanoTime() - askedNs) / 1_000_000L;
        if (readMs < holdMs) {
            // Both readings came during the hold, as they do unless the machine stalls.
            for (Map<String, Object> read : List.of(first, second)) {
                assertEquals(false, read.get("readyToPlay"));
                assertFalse(String.valueOf(read), read.containsKey("duration"));
                assertEquals(30.0, read.get("position"));
            }
        }
        // A state goes out on the channel of events, which a thread of its own writes: it
        // may reach the sender after the answers to the requests that followed it.
        Map<String, Object> loading = sender.awaitEvent(PlaybackTest.state("loading"), 5_000);
        assertTrue(String.valueOf(sender.events()), loading != null);
        List<Object> told = PlaybackTest.states(sender);
        if ((System.nanoTime() - askedNs) / 1_000_000L < holdMs) {
            // Read before the hold could end: "loading" is all its sender was told.
            assertEquals(List.of("loading"), told);
        }

        assertTrue(String.valueOf(sender.events()),
                sender.awaitEvent(PlaybackTest.state("playing"), 5_000) != null);
        long playingMs = (System.nanoTime() - askedNs) / 1_000_000L;
        assertTrue("playing " + playingMs + " ms after the request", playingMs >= holdMs);
        assertEquals(List.of("loading", "playing"), PlaybackTest.states(sender));
        Map<String, Object> ready = sender.playbackInfo();
        long sinceMs = (System.nanoTime() - askedNs) / 1_000_000L;
        assertEquals(true, ready.get("readyToPlay"));
        assertEquals(60.0, ready.get("duration"));
        double position = (Double) ready.get("position");
        // The clock started when the hold ended, not when the video was asked for.
        assertTrue("at " + position + " s, " + sinceMs + " ms after the request",
                position >= 30.0 && position <= 30.0 + (sinceMs - holdMs) / 1000.0 + 0.001);

        // A video stopped while it is held never plays: no "playing" follows its "loading".
        sender.play("http://media.example/clock.mp4", 0, 0);
        sender.stop();
        // Its "loading" is awaited as the first one was. The hold began before the video was
        // answered, so a "playing" at its end would come within the sleep that follows.
        assertTrue(String.valueOf(sender.events()), sender.awaitEvent(PlaybackTest.state(
                "loading").and(event -> !loading.get("sessionID").equals(event.get("sessionID"))),
                5_000) != null);
        Thread.sleep(holdMs + 200);
        assertEquals(List.of("loading", "playing", "loading"), PlaybackTest.states(sender));

        String journal = new String(Files.readAllBytes(new File(new File(out, "playback"),
                "requests.log").toPath()), StandardCharsets.UTF_8);
        if (readMs < holdMs) {
            assertTrue(journal, journal.contains(
                    "held on loading for 400 ms, read as loading 2 times, starts at 30.000 s"));
        }
        assertEquals(journal, 1, journal.split("held on loading", -1).length - 1);
    }

    /**
     * As a rule this receiver holds what a web page hands over, as the app does, and not
     * what an app hands over, which plays with a player of its own and was seen to pay for
     * the hold, not to need it: a sender that names no client of WebKit is told "playing"
     * at once.
     */
    @Test public void asARuleOnlyWhatAWebPageHandsOverIsHeld() throws Exception {
        File out = folder.newFolder("rule");
        receiver = new AirPlayReceiver(ReceiverConfig
                .builder("Trial", ReceiverIdentity.generate())
                .bindAddress(java.net.InetAddress.getLoopbackAddress()).controlPort(0)
                .mediaPlayback(true).build(), new CollectingSink(),
                new LoggingPlaybackSink(out, ReceiverLog.NONE, 60.0, LoggingPlaybackSink.BY_RULE));
        receiver.start();
        device = new FakeSender("127.0.0.1", receiver.port(), new FakeSender.Options());
        PlaybackSender sender = device.playback();
        sender.openEvents();

        long askedNs = System.nanoTime();
        sender.play("http://media.example/app.mp4", 0, 0);
        long appMs = untilPlaying(sender, 1, askedNs);
        assertTrue("what an app hands over playing " + appMs + " ms after its request",
                appMs < LoggingPlaybackSink.RULE_HOLD_MS);

        askedNs = System.nanoTime();
        sender.playAsSafari("http://media.example/page.mp4", 0, 0, "file");
        long pageMs = untilPlaying(sender, 2, askedNs);
        assertTrue("what a page hands over playing " + pageMs + " ms after its request",
                pageMs >= LoggingPlaybackSink.RULE_HOLD_MS);

        String journal = new String(Files.readAllBytes(new File(new File(out, "playback"),
                "requests.log").toPath()), StandardCharsets.UTF_8);
        assertEquals(journal, 1, journal.split("held on loading for 1500 ms", -1).length - 1);
    }

    /** How long after {@code askedNs} the sender was told "playing" the {@code count}th time. */
    private static long untilPlaying(PlaybackSender sender, int count, long askedNs)
            throws InterruptedException {
        long deadline = askedNs + 5_000_000_000L;
        while (java.util.Collections.frequency(PlaybackTest.states(sender), "playing") < count) {
            assertTrue("told " + PlaybackTest.states(sender), System.nanoTime() < deadline);
            Thread.sleep(2);
        }
        return (System.nanoTime() - askedNs) / 1_000_000L;
    }
}
