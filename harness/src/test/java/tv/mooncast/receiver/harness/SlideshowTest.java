package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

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

/** A sender starts a slide show; the receiver then asks it for the photos, one by one. */
public final class SlideshowTest {
    @Rule public final Timeout limit = Timeout.seconds(30);

    private ReceiverFixture fixture;

    @After public void stop() {
        if (fixture != null) fixture.close();
    }

    @Test public void theReceiverAsksForEachPhotoShowsItAndEndsAfterTheLast() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender sender = fixture.sender(new FakeSender.Options()).playback();
        sender.openEvents();
        // The second is larger than a control message may be: a photo of a phone is.
        List<byte[]> photos = List.of(image(1, 40_000), image(2, 3_000_000), image(3, 500));

        assertEquals(200, sender.startSlideshow(photos, 0.05, "Dissolve").status());
        assertTrue(fixture.log(), fixture.sink.awaitEvent("playback photoCleared", 10_000));
        assertEquals(List.of("playback photo 1", "playback photo 2", "playback photo 3",
                "playback photoCleared"), fixture.sink.events());
        List<Photo> shown = fixture.playback.photos();
        for (int i = 0; i < 3; i++) assertArrayEquals(photos.get(i), shown.get(i).data);
        assertEquals("Dissolve", shown.get(0).transition);
        assertEquals(List.of("GET /slideshows/1/assets/1 accepting application/x-apple-binary-plist"
                        + " on event",
                "GET /slideshows/1/assets/2 accepting application/x-apple-binary-plist"
                        + " on event",
                "GET /slideshows/1/assets/3 accepting application/x-apple-binary-plist"
                        + " on event",
                "GET /slideshows/1/assets/4 accepting application/x-apple-binary-plist"
                        + " on event"),
                sender.slideRequests());

        assertNotNull(fixture.log(), sender.awaitEvent(PlaybackTest.state("stopped"), 5_000));
        List<Object> told = new ArrayList<>();
        for (Map<String, Object> event : sender.events()) {
            assertEquals("slideshow", event.get("category"));
            told.add(event.get("state") + " " + event.get("lastAssetID"));
        }
        assertEquals(List.of("playing 1", "playing 2", "playing 3", "stopped null"), told);
        assertEquals("threads left by the show", new TreeSet<>(), ReceiverFixture
                .awaitOnlyThreads(5_000, "airplay-accept", "airplay-control", "airplay-reverse"));
    }

    @Test public void theSenderStopsItsShowAndNoPhotoFollows() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender sender = fixture.sender(new FakeSender.Options()).playback();
        sender.openEvents();
        assertEquals(200, sender.startSlideshow(List.of(image(1, 100), image(2, 100)), 30,
                "Dissolve").status());
        assertTrue(fixture.log(), fixture.sink.awaitEvent("playback photo 1", 5_000));

        sender.stopSlideshow();
        assertEquals(List.of("playback photo 1", "playback photoCleared"),
                fixture.sink.events());
        assertEquals("threads left by the show", new TreeSet<>(), ReceiverFixture
                .awaitOnlyThreads(5_000, "airplay-accept", "airplay-control", "airplay-reverse"));
        assertEquals(1, sender.slideRequests().size());
    }

    @Test public void aShowThatLostTheScreenNeverTakesItBack() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender sender = fixture.sender(new FakeSender.Options()).playback();
        sender.openEvents();
        List<byte[]> photos = new ArrayList<>();
        for (int i = 0; i < 50; i++) photos.add(image(i, 100));
        assertEquals(200, sender.startSlideshow(photos, 0.02, "Dissolve").status());
        assertTrue(fixture.log(), fixture.sink.awaitEvent("playback photo 3", 5_000));

        FakeSender mirroring = fixture.streamingSender(new FakeSender.Options().name("Mirror"));
        mirroring.startScreen(TestClip.load(), 60, 30);
        assertTrue(fixture.sink.await(() -> fixture.sink.videoFrameCount() == 30, 5_000));
        List<String> events = fixture.sink.events();
        // The show goes on until the session asks for the screen with its screen stream,
        // and shows nothing from then on.
        int cleared = events.indexOf("playback photoCleared");
        assertTrue(fixture.log(), events.indexOf("opened Mirror") < cleared);
        assertTrue(fixture.log(), cleared < events.indexOf("videoFormat 640x360"));
        for (String event : events.subList(cleared + 1, events.size())) {
            assertTrue("after the screen was taken: " + event, !event.startsWith("playback"));
        }
        assertNotNull(fixture.log(), sender.awaitEvent(PlaybackTest.state("stopped"), 5_000));
        assertEquals("threads left by the show", new TreeSet<>(), ReceiverFixture.awaitOnlyThreads(
                5_000, "airplay-accept", "airplay-control", "airplay-reverse", "airplay-events",
                "airplay-session", "airplay-timing", "airplay-video", "airplay-audio",
                "airplay-audio-control"));
    }

    @Test public void thePhotosAreAskedOnTheChannelOpenedForThemAndTheEventsOnTheOther()
            throws Exception {
        // In the order the descriptions give, then in the other: the purpose decides, not
        // which channel was opened last.
        for (String[] order : new String[][] {{"event", "slideshow"}, {"slideshow", "event"}}) {
            fixture = ReceiverFixture.withPlayback();
            PlaybackSender sender = fixture.sender(new FakeSender.Options()).playback();
            sender.openChannel(order[0]);
            sender.openChannel(order[1]);
            assertEquals(200, sender.startSlideshow(List.of(image(1, 100), image(2, 100)), 0.05,
                    "Dissolve").status());
            assertNotNull(fixture.log(), sender.awaitEvent(PlaybackTest.state("stopped"), 5_000));
            for (String asked : sender.slideRequests()) {
                assertTrue(asked, asked.endsWith(" on slideshow"));
            }
            assertEquals(3, sender.slideRequests().size());
            for (Map<String, Object> event : sender.events()) {
                assertEquals(event.toString(), "event", event.get("channel"));
            }
            assertEquals(3, sender.events().size());
            fixture.close();
        }
    }

    @Test public void aShowIsRefusedWithoutTheChannelToAskThePhotosOver() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender sender = fixture.sender(new FakeSender.Options()).playback();
        assertEquals(412, sender.startSlideshow(List.of(image(1, 100)), 1, "Dissolve").status());
        assertEquals(List.of(), fixture.sink.events());
    }

    private static byte[] image(int seed, int length) {
        byte[] image = new byte[length];
        new Random(seed).nextBytes(image);
        image[0] = (byte) 0xff;
        image[1] = (byte) 0xd8;
        return image;
    }
}
