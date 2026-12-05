package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.PlaybackState;
import tv.mooncast.receiver.airplay.PlaybackStatus;

/**
 * The pace at which the trial sender of the command line reads the state of its video. A
 * receiver holds a video on "loading" for 1.5 s and counts how often its sender reads it
 * so meanwhile: what a trial on the bench reads of that count depends on when this
 * sender reads.
 */
public final class PlaybackSenderMainTest {
    private static final String FILE = "http://192.0.2.10:8642/clip.mp4";

    @Rule public final Timeout limit = Timeout.seconds(30);
    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    private ReceiverFixture fixture;

    @After public void stop() {
        if (fixture != null) fixture.close();
    }

    /** Runs the sender against the fixture and returns what it printed. */
    private String run(String... options) throws Exception {
        return play(FILE, options);
    }

    /** The same, for the video at {@code address}. */
    private String play(String address, String... options) throws Exception {
        return main("play", address, options);
    }

    /** Runs the sender for a video ("play") or a photo, and returns what it printed. */
    private String main(String what, String address, String... options) throws Exception {
        String[] args = new String[4 + options.length];
        args[0] = fixture.host();
        args[1] = String.valueOf(fixture.receiver.port());
        args[2] = what;
        args[3] = address;
        System.arraycopy(options, 0, args, 4, options.length);
        PrintStream console = System.out;
        ByteArrayOutputStream printed = new ByteArrayOutputStream();
        System.setOut(new PrintStream(printed, true, "UTF-8"));
        try {
            PlaybackSenderMain.main(args);
        } finally {
            System.setOut(console);
        }
        return new String(printed.toByteArray(), StandardCharsets.UTF_8);
    }

    /**
     * An iPhone reads the state within 0.14 s of its play request and once a second from
     * there. As an iPhone, the trial sender reads right after the hand-over, before its
     * first second is over, then every second: a video held for 1.5 s is read as loading
     * twice, as by the phone.
     */
    @Test public void asAnIphoneItReadsAtOnceAndThenEverySecond() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        String printed = run("--as-iphone", "--for", "2");

        List<Long> reads = fixture.playback.readsAfterPlay(0);
        assertEquals(printed + fixture.log(), 3, reads.size());
        assertTrue("first reading " + reads, reads.get(0) >= 0 && reads.get(0) < 900);
        assertTrue("second reading " + reads, reads.get(1) - reads.get(0) >= 1_000);
        assertTrue("third reading " + reads, reads.get(2) - reads.get(1) >= 1_000);
        assertTrue(printed, printed.contains("t+0 s: position 0.0 of null, rate 0.0, ready false"));
        assertTrue(printed, printed.contains("t+2 s: "));
    }

    /**
     * With the options that resemble the application YouTube, the sender hands over an
     * address only it reads, gives its playlists and says where each segment is on the
     * web: what the host is given when it asks, while the sender of the command line runs.
     */
    @Test public void withItsSegmentsRedirectedItGivesItsPlaylistsAndSaysWhereThePiecesAre()
            throws Exception {
        com.sun.net.httpserver.HttpServer web = com.sun.net.httpserver.HttpServer.create(
                new java.net.InetSocketAddress(java.net.InetAddress.getLoopbackAddress(), 0), 0);
        byte[] real = "#EXTM3U\n#EXTINF:4.0,\nclip-000.ts\n#EXT-X-ENDLIST\n"
                .getBytes(StandardCharsets.UTF_8);
        web.createContext("/hls/clip.m3u8", exchange -> {
            exchange.sendResponseHeaders(200, real.length);
            exchange.getResponseBody().write(real);
            exchange.close();
        });
        web.start();
        fixture = ReceiverFixture.withPlayback();
        fixture.playback.playThroughSender();
        String playlist = "http://127.0.0.1:" + web.getAddress().getPort() + "/hls/clip.m3u8";
        java.util.concurrent.ExecutorService running =
                java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            java.util.concurrent.Future<String> printed = running.submit(() -> play(playlist,
                    "--through-sender", "--segments-redirected", "--for", "3"));
            assertTrue(Await.until(() -> fixture.playback.requests().size() == 1, 10_000));
            String handedOver = fixture.playback.requests().get(0).location;
            assertTrue(handedOver, handedOver.startsWith("mlhls://localhost/"));
            String base = handedOver.substring(0, handedOver.lastIndexOf('/') + 1);
            tv.mooncast.receiver.airplay.SenderResources host = fixture.playback.sender(0);

            tv.mooncast.receiver.airplay.SenderResource master = host.fetch(handedOver, 10_000);
            assertEquals(200, master.status);
            assertTrue(new String(master.data, StandardCharsets.UTF_8).contains("media.m3u8"));
            tv.mooncast.receiver.airplay.SenderResource media =
                    host.fetch(base + "media.m3u8", 10_000);
            assertEquals(200, media.status);
            assertEquals("#EXTM3U\n#EXTINF:4.0,\nsegment-0.ts\n#EXT-X-ENDLIST\n",
                    new String(media.data, StandardCharsets.UTF_8));
            tv.mooncast.receiver.airplay.SenderResource piece =
                    host.fetch(base + "segment-0.ts", 10_000);
            assertEquals(302, piece.status);
            assertEquals(0, piece.data.length);
            assertEquals("http://127.0.0.1:" + web.getAddress().getPort() + "/hls/clip-000.ts",
                    piece.header("Location"));

            String output = printed.get(20, java.util.concurrent.TimeUnit.SECONDS);
            assertTrue(output, output.contains("resource asked: " + base + "segment-0.ts"));
        } finally {
            running.shutdownNow();
            web.stop(0);
        }
    }

    /**
     * With --one-behind the sender of the command line falls one event behind once it owes
     * two resources together: here a playlist it never gives, which the host gives up,
     * and the request that follows. That one is dealt with only when the next event
     * arrives; without the option it is answered at once.
     */
    @Test public void withOneBehindItDealsWithARequestOnlyWhenTheNextEventArrives()
            throws Exception {
        com.sun.net.httpserver.HttpServer web = com.sun.net.httpserver.HttpServer.create(
                new java.net.InetSocketAddress(java.net.InetAddress.getLoopbackAddress(), 0), 0);
        byte[] real = "#EXTM3U\n#EXTINF:4.0,\nclip-000.ts\n#EXT-X-ENDLIST\n"
                .getBytes(StandardCharsets.UTF_8);
        web.createContext("/hls/clip.m3u8", exchange -> {
            exchange.sendResponseHeaders(200, real.length);
            exchange.getResponseBody().write(real);
            exchange.close();
        });
        web.start();
        String playlist = "http://127.0.0.1:" + web.getAddress().getPort() + "/hls/clip.m3u8";
        java.util.concurrent.ExecutorService running =
                java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            for (boolean oneBehind : new boolean[] {false, true}) {
                fixture = ReceiverFixture.withPlayback();
                fixture.playback.playThroughSender();
                String[] options = oneBehind
                        ? new String[] {"--through-sender", "--sender-says", "nothing",
                                "--for", "4", "--one-behind"}
                        : new String[] {"--through-sender", "--sender-says", "nothing",
                                "--for", "4"};
                java.util.concurrent.Future<String> printed =
                        running.submit(() -> play(playlist, options));
                assertTrue(Await.until(() -> fixture.playback.requests().size() == 1, 10_000));
                String handedOver = fixture.playback.requests().get(0).location;
                String base = handedOver.substring(0, handedOver.lastIndexOf('/') + 1);
                tv.mooncast.receiver.airplay.SenderResources host = fixture.playback.sender(0);
                assertEquals(200, host.fetch(handedOver, 10_000).status);
                try {
                    host.fetch(base + "media.m3u8", 300);
                    throw new AssertionError("the playlist was given");
                } catch (tv.mooncast.receiver.airplay.SenderRefusalException silent) {
                    assertEquals(tv.mooncast.receiver.airplay.SenderRefusalException.Reason
                            .TIMED_OUT, silent.reason());
                }
                // A piece of a playlist it never read: it holds none, and says so.
                java.util.concurrent.ExecutorService asking =
                        java.util.concurrent.Executors.newSingleThreadExecutor();
                try {
                    java.util.concurrent.Future<tv.mooncast.receiver.airplay.SenderResource>
                            piece = asking.submit(() -> host.fetch(base + "segment-0.ts", 10_000));
                    if (oneBehind) {
                        Thread.sleep(500);
                        assertTrue(fixture.log(), !piece.isDone());
                        // The next event is what makes it deal with the request.
                        fixture.playback.report(PlaybackStatus.PLAYING);
                    }
                    assertEquals(404, piece.get(10, java.util.concurrent.TimeUnit.SECONDS).status);
                } finally {
                    asking.shutdownNow();
                }
                printed.get(20, java.util.concurrent.TimeUnit.SECONDS);
                fixture.close();
                fixture = null;
            }
        } finally {
            running.shutdownNow();
            web.stop(0);
        }
    }

    /**
     * Without that option it reads for the first time a second after its request: a
     * video held for 1.5 s is then read as loading once.
     */
    @Test public void otherwiseItsFirstReadingComesASecondAfterTheRequest() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        String printed = run("--for", "2");

        List<Long> reads = fixture.playback.readsAfterPlay(0);
        assertEquals(printed + fixture.log(), 2, reads.size());
        assertTrue("first reading " + reads, reads.get(0) >= 1_000);
        assertTrue("second reading " + reads, reads.get(1) - reads.get(0) >= 1_000);
        assertTrue(printed, !printed.contains("t+0 s"));
    }

    /**
     * As an iPhone: a session without a stream first, its volume read, a volume set on it
     * before the video, then the volume keys pressed while the video plays.
     */
    @Test public void withASessionItSetsItsVolumesWhileItsVideoIsThere() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        String printed = run("--as-iphone", "--session", "--volume-before", "-15",
                "--volumes", "-1.875,-144", "--volumes-after", "1", "--for", "2");

        assertTrue(printed, printed.contains("session: open, the receiver says volume: 0.000000"));
        assertTrue(printed, printed.contains("t+1 s: volume -1.875 dB set on the session"));
        assertTrue(printed, printed.contains("t+2 s: volume -144.0 dB set on the session"));
        List<String> events = fixture.sink.events();
        assertTrue(printed + fixture.log(), events.size() >= 10);
        assertEquals(fixture.log(), List.of("opened Fake Sender", "volume",
                "playback play " + FILE, "playback volume -15.0", "playback rate 1.0", "volume",
                "playback volume -1.875", "volume", "playback volume -144.0", "playback stop"),
                events.subList(0, 10));
        assertEquals(List.of(-15.0, -1.875, -144.0), fixture.sink.volumes());
    }

    /**
     * With --wait-start the seconds of --for are seconds of playback: a video that takes
     * three seconds to start is still read playing for the two seconds asked for.
     */
    @Test public void theSecondsCountFromTheFirstReadingThatFindsTheVideoPlaying()
            throws Exception {
        fixture = ReceiverFixture.withPlayback();
        Thread player = new Thread(() -> {
            try {
                Thread.sleep(2_500);
            } catch (InterruptedException over) {
                return;
            }
            fixture.playback.state(PlaybackState.builder().duration(12).position(0.4).rate(1)
                    .readyToPlay(true).build());
        });
        player.start();
        String printed = run("--for", "2", "--wait-start", "20");
        player.join();

        assertTrue(printed, printed.contains("t+2 s: position 0.0 of null, rate 0.0, ready false"));
        assertTrue(printed, printed.contains("t+3 s: position 0.4 of 12.0, rate 1.0, ready true"));
        assertTrue(printed, printed.contains("t+4 s: "));
        assertTrue(printed, !printed.contains("t+5 s: "));
        assertTrue(printed, !printed.contains("never started"));
    }

    /** With --wait-start a video its receiver gives up is left at once, not read for long. */
    @Test public void aVideoTheReceiverGivesUpIsLeftAtOnce() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        Thread player = new Thread(() -> {
            try {
                if (!Await.until(() -> fixture.playback.requests().size() == 1, 10_000)) return;
            } catch (InterruptedException over) {
                return;
            }
            fixture.playback.report(PlaybackStatus.FAILED);
        });
        player.start();
        String printed = run("--for", "8", "--wait-start", "20");
        player.join();

        assertTrue(printed, printed.contains("event: video stopped (error)"));
        assertTrue(printed, printed.contains("t+1 s: "));
        assertTrue(printed, !printed.contains("t+2 s: "));
    }

    /** With --wait-start a video that neither starts nor fails is left when the wait is over. */
    @Test public void aVideoThatNeverStartsIsLeftWhenTheWaitIsOver() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        String printed = run("--for", "8", "--wait-start", "2");

        assertTrue(printed, printed.contains("t+2 s: "));
        assertTrue(printed, !printed.contains("t+3 s: "));
        assertTrue(printed, printed.contains("never started: neither playing nor over after 2 s"));
    }

    /**
     * What a trial of a receiver short of memory needs of its sender: photos given ahead,
     * then the next one asked for by its key, and sent whole when the receiver let it go
     * meanwhile.
     */
    @Test public void aPhotoGivenAheadIsAskedForByItsKeyAndSentAgainWhenItIsGone()
            throws Exception {
        fixture = ReceiverFixture.withPlayback();
        File photo = File.createTempFile("photo", ".jpg");
        try {
            Files.write(photo.toPath(), new byte[] {(byte) 0xFF, (byte) 0xD8, 1, 2});
            String kept = main("photo", photo.getPath(), "--ahead", "2", "--next-after", "0.2",
                    "--for", "0.4");
            assertTrue(kept, kept.contains("Photo ahead-2 given to keep: 200"));
            assertTrue(kept, kept.contains("Photo ahead-1 asked for by its key: 200"));
            assertEquals(List.of("playback photo " + photo.getName(), "playback photo ahead-1",
                    "playback photoCleared"), fixture.sink.events());

            // The same while the receiver lets go of what it keeps, as its host asks it
            // to when memory runs short: here every few milliseconds until the sender asks.
            Thread letsGo = new Thread(() -> {
                try {
                    while (true) {
                        fixture.receiver.forgetPhotosKeptAhead();
                        Thread.sleep(5);
                    }
                } catch (InterruptedException done) {
                    // The sender has left.
                }
            });
            letsGo.start();
            String gone;
            try {
                gone = main("photo", photo.getPath(), "--ahead", "2", "--next-after", "0.2",
                        "--for", "0.4");
            } finally {
                letsGo.interrupt();
                letsGo.join();
            }
            assertTrue(gone, gone.contains("Photo ahead-1 asked for by its key: 412"));
            assertTrue(gone, gone.contains("Photo ahead-1 sent again: shown"));
        } finally {
            photo.delete();
        }
    }

    private List<String> selections() {
        List<String> told = new ArrayList<>();
        for (String event : fixture.sink.events()) {
            if (event.startsWith("playback selection ")) told.add(event);
        }
        return told;
    }

    /**
     * As an iPhone: subtitles it translates by itself chosen right after the play request,
     * then a track of the stream, then none. The initial choice is said once; each later
     * change is said three times, then the property enableTrack is read.
     */
    @Test public void theSenderOfTheCommandLineChoosesTracksAsAnIphoneDoes() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        String printed = run("--as-iphone", "--media-type", "streaming", "--for", "3",
                "--select-first", "translated:fr-FR:en", "--select-after", "1:sub:en:English",
                "--select-after", "2:off");

        assertEquals(printed + fixture.log(), List.of(
                "playback selection sbtl: unnamed (fr-FR), translated by the sender from en,"
                        + " option 102",
                "playback selection sbtl: \"English\" (en), option 2",
                "playback selection sbtl: none"), selections());
        List<String> events = fixture.sink.events();
        assertTrue(fixture.log(), events.indexOf(selections().get(0))
                < events.indexOf("playback rate 1.0"));
        assertTrue(printed, printed.contains(
                "selection sent at t+1 s: sub:en:English -> 200 200 200, enableTrack 200"));
        assertTrue(printed, printed.contains(
                "selection sent at t+2 s: off -> 200 200 200, enableTrack 200"));
    }

    @Test public void theBenchChangesAudioAndSubtitlesWithoutRestartingItsVideo() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        String printed = run("--as-iphone", "--media-type", "streaming", "--for", "4",
                "--select-first", "sound:fr:French", "--select-after", "1:sub:en:English",
                "--select-after", "2:sound:en:English", "--select-after", "3:off");
        List<String> chosen = selections();
        assertEquals(printed, 4, chosen.size());
        assertTrue(chosen.get(0), chosen.get(0).contains("soun: \"French\" (fr)"));
        assertTrue(chosen.get(1), chosen.get(1).contains("sbtl: \"English\" (en)"));
        assertTrue(chosen.get(2), chosen.get(2).contains("soun: \"English\" (en)"));
        assertTrue(chosen.get(2), chosen.get(2).contains("sbtl: \"English\" (en)"));
        assertTrue(chosen.get(3), chosen.get(3).contains("sbtl: none"));
        assertEquals(1, fixture.playback.requests().size());
        // The first selection and the three other handover properties precede the repetitions.
        List<String> sent = fixture.log().lines()
                .filter(line -> line.startsWith("Media request PUT /setProperty ("))
                .collect(java.util.stream.Collectors.toList());
        assertEquals("four at handover, then three for each change", 13, sent.size());
        for (int first : new int[] {4, 7, 10}) {
            assertEquals(sent.get(first), sent.get(first + 1));
            assertEquals(sent.get(first), sent.get(first + 2));
        }
    }

    @Test public void aBrokenSelectionIsAnsweredAsAnyOther() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        String printed = run("--as-iphone", "--for", "2", "--select-after", "1:broken");

        assertTrue(printed, printed.contains(
                "selection sent at t+1 s: broken -> 200 200 200, enableTrack 200"));
        assertEquals(fixture.log(), List.of(), selections());
    }

    /**
     * Where the code is required, a sender that paired by it once hands its video over from
     * the command line by the file of its key, as on the bench after FakeSenderMain
     * --pair-code-file F --identity FILE.
     */
    @Test public void aSenderKnownByItsKeyFileHandsItsVideoOverWhereTheCodeIsRequired()
            throws Exception {
        File key = pairedKey();

        String printed = run("--identity", key.getPath(), "--for", "1");

        assertTrue(printed + fixture.log(), printed.contains("t+1 s"));
        assertEquals(fixture.log(), 1, fixture.playback.requests().size());
    }

    /**
     * The same sender opens its session first, as an iPhone does: it makes itself known by
     * its key and never asks for a pairing without a code, which the receiver refuses.
     */
    @Test public void aSenderKnownByItsKeyFileOpensASessionWhereTheCodeIsRequired()
            throws Exception {
        File key = pairedKey();

        String printed = run("--session", "--identity", key.getPath(), "--for", "1");

        assertTrue(printed + fixture.log(), printed.contains("session: open"));
        assertTrue(printed + fixture.log(), printed.contains("t+1 s"));
        assertTrue(fixture.log(), !fixture.log().contains("has not paired by code"));
        assertEquals(fixture.log(), 1, fixture.playback.requests().size());
    }

    /**
     * A receiver that requires the code, and the file of the key of a sender that paired
     * with it by the code.
     */
    private File pairedKey() throws Exception {
        CodePairingTest.ShownCode screen = new CodePairingTest.ShownCode();
        fixture = new ReceiverFixture(builder -> builder.mediaPlayback(true)
                .pairingCodes(screen).pairingClock(new CodePairingTest.SteppedClock())
                .pairedSenders(tv.mooncast.receiver.protocol.PairedSenders.inMemory())
                .requirePairingCode(true), true);
        byte[] seed = CodePairingTest.seed();
        File key = folder.newFile("sender.key");
        Files.write(key.toPath(), seed);
        FakeSender pairing = fixture.sender(new FakeSender.Options().identity(seed)
                .pairSetup(false));
        pairing.connect();
        pairing.requestCode();
        pairing.enterCode(screen.code);
        return key;
    }
}
