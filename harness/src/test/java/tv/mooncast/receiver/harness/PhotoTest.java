package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeSet;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.Photo;
import tv.mooncast.receiver.airplay.SessionInfo;

/** A sender shows photos on the receiver, one replacing the other. */
public final class PhotoTest {
    @Rule public final Timeout limit = Timeout.seconds(30);

    private ReceiverFixture fixture;

    @After public void stop() {
        if (fixture != null) fixture.close();
    }

    @Test public void aPhotoIsShownAsSentReplacedAndCleared() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender sender = fixture.sender(new FakeSender.Options()).playback();
        byte[] first = image(1, 300_000);
        byte[] second = image(2, 2_000_000);

        sender.photo(first, "key-1", "Dissolve");
        sender.photo(second, "key-2", null);
        List<Photo> photos = fixture.playback.photos();
        assertArrayEquals(first, photos.get(0).data);
        assertEquals("image/jpeg", photos.get(0).contentType);
        assertEquals("key-1", photos.get(0).assetKey);
        assertEquals("Dissolve", photos.get(0).transition);
        assertArrayEquals(second, photos.get(1).data);
        assertEquals("", photos.get(1).transition);

        sender.stop();
        // The second photo came over the first without the screen being cleared between.
        assertEquals(List.of("playback photo key-1", "playback photo key-2",
                "playback photoCleared"), fixture.sink.events());
        sender.stop();
        assertEquals(3, fixture.sink.events().size());
    }

    @Test public void aPhotoGivenAheadIsShownWhenAskedForByItsKey() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender sender = fixture.sender(new FakeSender.Options()).playback();
        byte[] ahead = image(3, 50_000);

        assertEquals(200, sender.photo(ahead, "next", null, "cacheOnly").status());
        assertEquals("a photo to keep is not shown", List.of(), fixture.sink.events());
        // A key the receiver does not hold: the sender is told, and sends the photo itself.
        assertEquals(412, sender.photo(null, "unknown", "Dissolve", "displayCached").status());
        assertEquals(List.of(), fixture.sink.events());

        assertEquals(200, sender.photo(null, "next", "SlideLeft", "displayCached").status());
        assertEquals(List.of("playback photo next"), fixture.sink.events());
        Photo shown = fixture.playback.photos().get(0);
        assertArrayEquals(ahead, shown.data);
        assertEquals("image/jpeg", shown.contentType);
        assertEquals("SlideLeft", shown.transition);
    }

    /**
     * A host whose system runs short of memory has the photos given ahead let go, while a
     * photo is on screen. The photo stays, and its sender, told that the next one is gone,
     * sends it again: the swipe is slower once, and nothing ends.
     */
    @Test public void photosGivenAheadAreLetGoUnderAPhotoThatStaysOnScreen() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender sender = fixture.sender(new FakeSender.Options()).playback();
        byte[] shown = image(5, 40_000);
        byte[] next = image(6, 50_000);
        sender.photo(shown, "shown", null);
        assertEquals(200, sender.photo(next, "next", null, "cacheOnly").status());

        assertEquals(next.length, fixture.receiver.forgetPhotosKeptAhead());
        assertEquals("the photo on screen is left alone", List.of("playback photo shown"),
                fixture.sink.events());
        assertEquals(0, fixture.receiver.forgetPhotosKeptAhead());

        assertEquals(412, sender.photo(null, "next", "SlideLeft", "displayCached").status());
        assertEquals(List.of("playback photo shown"), fixture.sink.events());
        sender.photo(next, "next", "SlideLeft");
        assertEquals(List.of("playback photo shown", "playback photo next"),
                fixture.sink.events());
        assertArrayEquals(next, fixture.playback.photos().get(1).data);
        // And what is given ahead from then on is kept as before.
        assertEquals(200, sender.photo(next, "after", null, "cacheOnly").status());
        assertEquals(200, sender.photo(null, "after", null, "displayCached").status());
    }

    /** Sent, given ahead or a slide, a photo tells whether it is of the sender of the session. */
    @Test public void aPhotoNamesTheDeviceThatShowsIt() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        FakeSender phone = fixture.sender(new FakeSender.Options().name("Phone")
                .device("02:00:00:00:0A:01"));
        phone.connect();
        phone.info();
        phone.pair();
        phone.setupSession();
        phone.record();
        PlaybackSender own = phone.playback();
        own.photo(image(1, 100), "sent", null);
        assertEquals(200, own.photo(image(2, 100), "kept", null, "cacheOnly").status());
        assertEquals(200, own.photo(null, "kept", null, "displayCached").status());
        own.openEvents();
        assertEquals(200, own.startSlideshow(List.of(image(3, 100)), 30, "").status());
        assertTrue(fixture.log(), fixture.sink.awaitEvent("playback photo 1", 5_000));
        fixture.sender(new FakeSender.Options().device("02:00:00:00:0A:02")).playback()
                .photo(image(4, 100), "other", null);
        fixture.sender(new FakeSender.Options()).playback().photo(image(5, 100), "none", null);

        SessionInfo session = fixture.sink.sessions().get(0);
        List<Boolean> ofTheSession = new ArrayList<>();
        for (Photo photo : fixture.playback.photos()) {
            ofTheSession.add(session.isOf(photo.senderDevice));
        }
        assertEquals(List.of(true, true, true, false, false), ofTheSession);
        assertFalse("no device named", session.isOf(null));
    }

    @Test public void onlyTheLatestPhotosGivenAheadAreKept() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender sender = fixture.sender(new FakeSender.Options()).playback();
        for (int i = 0; i < 9; i++) {
            assertEquals(200, sender.photo(image(i, 1_000), "key-" + i, null, "cacheOnly")
                    .status());
        }
        assertEquals(412, sender.photo(null, "key-0", null, "displayCached").status());
        assertEquals(200, sender.photo(null, "key-1", null, "displayCached").status());
        assertEquals(200, sender.photo(null, "key-8", null, "displayCached").status());
    }

    @Test public void aPhotoGoesWithTheEventChannelOfItsSender() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender sender = fixture.sender(new FakeSender.Options()).playback();
        sender.openEvents();
        sender.photo(image(4, 10_000), "key", null);

        sender.closeEvents();
        assertTrue(fixture.log(), fixture.sink.awaitEvent("playback photoCleared", 5_000));
        assertEquals(List.of("playback photo key", "playback photoCleared"),
                fixture.sink.events());
        sender.close();
        assertEquals("threads left by the sender that went away", new TreeSet<>(),
                ReceiverFixture.awaitOnlyThreads(5_000, "airplay-accept"));
    }

    @Test public void aPhotoStaysUntilTheLastChannelOfItsSenderCloses() throws Exception {
        for (String[] order : new String[][] {{"event", "slideshow"}, {"slideshow", "event"}}) {
            fixture = ReceiverFixture.withPlayback();
            PlaybackSender sender = fixture.sender(new FakeSender.Options()).playback();
            sender.openChannel(order[0]);
            sender.openChannel(order[1]);
            sender.photo(image(4, 10_000), "key", null);

            // The channel opened last closes; the other shows that the sender is there.
            sender.closeChannel(order[1]);
            long deadline = System.nanoTime() + 5_000_000_000L;
            while (!fixture.log().contains("(" + order[1] + ") closed")) {
                assertTrue(fixture.log(), System.nanoTime() < deadline);
                Thread.sleep(5);
            }
            assertEquals(fixture.log(), List.of("playback photo key"), fixture.sink.events());
            sender.photo(image(5, 10_000), "next", null);

            sender.closeChannel(order[0]);
            assertTrue(fixture.log(), fixture.sink.awaitEvent("playback photoCleared", 5_000));
            assertEquals(List.of("playback photo key", "playback photo next",
                    "playback photoCleared"), fixture.sink.events());
            fixture.close();
        }
    }

    @Test public void aPhotoSentWithoutAChannelGoesWithTheConnectionItCameOn() throws Exception {
        fixture = new ReceiverFixture(builder -> builder.idleLimitMs(300).mediaPlayback(true),
                true);
        // A sender that leaves: nothing else would ever take its photo off the screen.
        FakeSender leaving = fixture.sender(new FakeSender.Options());
        leaving.playback().photo(image(1, 1_000), "one", null);
        leaving.close();
        assertTrue(fixture.log(), fixture.sink.awaitEvent("playback photoCleared", 5_000));

        // A sender that falls silent, as one that left without a word: the idle limit
        // closes its connection, and the photo goes with it.
        PlaybackSender silent = fixture.sender(new FakeSender.Options()).playback();
        silent.photo(image(2, 1_000), "two", null);
        assertTrue(fixture.log(), fixture.sink.await(() -> fixture.sink.events().equals(List.of(
                "playback photo one", "playback photoCleared", "playback photo two",
                "playback photoCleared")), 5_000));
        assertEquals("threads left by the senders that went away", new TreeSet<>(),
                ReceiverFixture.awaitOnlyThreads(5_000, "airplay-accept"));
    }

    @Test public void aPhotoWithoutAChannelBelongsToTheConnectionThatSentItLast()
            throws Exception {
        fixture = ReceiverFixture.withPlayback();
        Map<String, String> session = Map.of("X-Apple-Session-ID", "shared");
        try (Socket firstSocket = new Socket(fixture.host(), fixture.receiver.port());
                Socket secondSocket = new Socket(fixture.host(), fixture.receiver.port())) {
            HttpClient first = new HttpClient(firstSocket, "PhotoTest");
            HttpClient second = new HttpClient(secondSocket, "PhotoTest");
            assertEquals(200, first.exchange("PUT", "/photo", session, "image/jpeg",
                    image(3, 100)).status());
            assertEquals(200, second.exchange("PUT", "/photo", session, "image/jpeg",
                    image(4, 100)).status());
            // The photo on screen came on the second connection: the first may go.
            firstSocket.close();
            long deadline = System.nanoTime() + 5_000_000_000L;
            while (ReceiverFixture.threadCount("airplay-control") > 1) {
                assertTrue(fixture.log(), System.nanoTime() < deadline);
                Thread.sleep(5);
            }
            assertFalse(fixture.log(), fixture.sink.saw("playback photoCleared"));
            secondSocket.close();
            assertTrue(fixture.log(), fixture.sink.awaitEvent("playback photoCleared", 5_000));
        }
    }

    @Test public void aChannelOpenedAfterThePhotoKeepsItWhenTheConnectionGoes() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        FakeSender device = fixture.sender(new FakeSender.Options());
        PlaybackSender sender = device.playback();
        try (Socket socket = new Socket(fixture.host(), fixture.receiver.port())) {
            assertEquals(200, new HttpClient(socket, "PhotoTest").exchange("PUT", "/photo",
                    Map.of("X-Apple-Session-ID", sender.sessionId()), "image/jpeg",
                    image(5, 100)).status());
            sender.openEvents();
        }
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (ReceiverFixture.threadCount("airplay-control") > 1) {
            assertTrue(fixture.log(), System.nanoTime() < deadline);
            Thread.sleep(5);
        }
        assertFalse(fixture.log(), fixture.sink.saw("playback photoCleared"));
        sender.closeEvents();
        assertTrue(fixture.log(), fixture.sink.awaitEvent("playback photoCleared", 5_000));
    }

    @Test public void aPhotoStopsTheVideoOfItsSenderAndAVideoClearsThePhoto() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender sender = fixture.sender(new FakeSender.Options()).playback();
        sender.openEvents();
        sender.play("http://media.example/a.mp4", 0, -1);
        sender.photo(image(5, 10_000), "key", null);
        sender.play("http://media.example/b.mp4", 0, -1);
        assertEquals(List.of("playback play http://media.example/a.mp4", "playback stop",
                "playback photo key", "playback photoCleared",
                "playback play http://media.example/b.mp4"), fixture.sink.events());
        // Its own doing: the sender is sent no event about what it replaced itself.
        sender.stop();
        assertEquals(List.of(), sender.events());
    }

    @Test public void aSenderThatLooksAtItsPhotoKeepsItsConnection() throws Exception {
        fixture = new ReceiverFixture(builder -> builder.idleLimitMs(300).mediaPlayback(true),
                true);
        PlaybackSender watching = fixture.sender(new FakeSender.Options()).playback();
        watching.openEvents();
        watching.photo(image(6, 1_000), "long look", null);
        PlaybackSender gone = fixture.sender(new FakeSender.Options()).playback();
        assertEquals(200, gone.photo(image(7, 1_000), "kept", null, "cacheOnly").status());

        // Four idle limits: the sender without an event channel shows no sign of life and
        // loses its connection, as any connection that asks nothing does.
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (!fixture.log().contains("Control connection closed: no request for 300 ms")) {
            assertTrue(fixture.log(), System.nanoTime() < deadline);
            Thread.sleep(20);
        }
        Thread.sleep(900);
        assertThrows(IOException.class, () -> gone.photo(image(8, 10), "late", null));
        assertEquals("one connection was closed for asking nothing, not two", 1,
                fixture.log().split("Control connection closed: no request", -1).length - 1);
        // The one that holds its event channel open is still served on the same connection.
        watching.photo(image(9, 1_000), "next", null);
        assertEquals(List.of("playback photo long look", "playback photo next"),
                fixture.sink.events());
    }

    /** Bytes that start as a JPEG file does and go on at random: the receiver must not care. */
    private static byte[] image(int seed, int length) {
        byte[] image = new byte[length];
        new Random(seed).nextBytes(image);
        image[0] = (byte) 0xff;
        image[1] = (byte) 0xd8;
        return image;
    }
}
