package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.airplay.SenderRefusalException;
import tv.mooncast.receiver.airplay.SenderResource;
import tv.mooncast.receiver.airplay.SenderResources;

/**
 * A sender hands over an address only itself can read, and gives the receiver each resource
 * it asks for: both ends over real connections, the host being what asks.
 */
public final class SenderResourcesTest {
    private static final String MASTER = "mlhls://localhost/a1/master.m3u8";
    private static final String MEDIA = "mlhls://localhost/a1/media.m3u8";

    @Rule public final Timeout limit = Timeout.seconds(60);

    private final ExecutorService asking = Executors.newCachedThreadPool();
    private ReceiverFixture fixture;

    @After public void stop() {
        asking.shutdownNow();
        if (fixture != null) fixture.close();
    }

    private PlaybackSender sender() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        fixture.playback.playThroughSender();
        PlaybackSender sender = fixture.sender(new FakeSender.Options()).playback();
        sender.openEvents();
        return sender;
    }

    private static byte[] bytes(String text) { return text.getBytes(StandardCharsets.UTF_8); }

    @Test public void theHostReadsThePlaylistsOfTheVideoThroughItsSender() throws Exception {
        PlaybackSender sender = sender();
        Map<String, byte[]> held = new LinkedHashMap<>();
        held.put(MASTER, bytes("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nmedia.m3u8\n"));
        held.put(MEDIA, bytes("#EXTM3U\n#EXTINF:4,\nhttp://media.example/s0.ts\n"));
        byte[] segment = new byte[2_500_000];
        segment[0] = 0x47;
        segment[segment.length - 1] = 9;
        held.put("mlhls://localhost/a1/s1.ts", segment);
        sender.answerResources(address -> held.containsKey(address)
                ? PlaybackSender.Resource.given(held.get(address))
                : new PlaybackSender.Resource(404, new byte[0]));

        sender.play(MASTER, 0, 12.5);
        assertEquals(List.of("playback play " + MASTER), fixture.sink.events());
        assertTrue(fixture.playback.requests().get(0).readBySender());
        SenderResources host = fixture.playback.sender(0);

        // Given as the real sender that was measured gives: the status 0, which the
        // receiver takes for a resource that is there, and no headers.
        SenderResource master = host.fetch(MASTER, 10_000);
        assertEquals(fixture.log(), 200, master.status);
        assertArrayEquals(held.get(MASTER), master.data);
        assertEquals(Map.of(), master.headers);
        assertTrue(fixture.log(), fixture.log().contains("Resource answer, its names and "
                + "types: {type: text of 20 characters, params: {FCUP_Response_Data: data of "
                + held.get(MASTER).length + " bytes, FCUP_Response_URL: text of "
                + MASTER.length() + " characters, FCUP_Response_StatusCode: whole number, "
                + "FCUP_Response_RequestID: whole number}}"));
        assertTrue(fixture.log(), fixture.log().contains(
                "Resource answer 1: it says the status 0, taken as 200"));
        assertArrayEquals(held.get(MEDIA), host.fetch(MEDIA, 10_000).data);
        // A resource larger than a control message, whole.
        assertArrayEquals(segment, host.fetch("mlhls://localhost/a1/s1.ts", 10_000).data);
        // What the sender does not hold is an answer that says no, not a silence.
        SenderResource absent = host.fetch("mlhls://localhost/a1/none.m3u8", 10_000);
        assertEquals(404, absent.status);
        assertFalse(absent.isThere());

        assertEquals(List.of(MASTER, MEDIA, "mlhls://localhost/a1/s1.ts",
                "mlhls://localhost/a1/none.m3u8"), sender.resourceRequests());
        // Each request came as an event of the video, on the channel of its events.
        Map<String, Object> first = sender.awaitEvent(
                event -> "unhandledURLRequest".equals(event.get("type")), 5_000);
        assertTrue(PlaybackSender.asksResource(first));
        assertEquals("text/x-apple-plist+xml", first.get("contentType"));
        assertEquals("event", first.get("channel"));
        assertEquals(sender.sessionId(), first.get("session"));
        // In the form a real sender answers: the number of the video beside the type, the
        // number of the request and the address in "request".
        assertEquals(1L, first.get("sessionID"));
        Map<?, ?> asked = PlaybackSender.resourceAsked(first);
        assertEquals(first.get("request"), asked);
        assertEquals(1L, asked.get("FCUP_Response_RequestID"));
        assertEquals(MASTER, asked.get("FCUP_Response_URL"));

        // The video is driven and read as any other meanwhile, and its states are told.
        fixture.playback.report(PlaybackStatus.PLAYING);
        Map<String, Object> playing = sender.awaitEvent(
                event -> "playing".equals(event.get("state")), 5_000);
        assertNotNull(playing);
        // Which is how the events of a state are told from the requests, to be printed.
        assertFalse(PlaybackSender.asksResource(playing));
        sender.scrub(20);
        sender.stop();
        assertEquals(List.of("playback play " + MASTER, "playback seek 20.000",
                "playback stop"), fixture.sink.events());
        SenderRefusalException over = assertThrows(SenderRefusalException.class,
                () -> host.fetch(MASTER, 10_000));
        assertEquals(SenderRefusalException.Reason.VIDEO_OVER, over.reason());
    }

    @Test public void theHostIsToldWhereAPieceIsInTheFormMeasuredFromARealSender()
            throws Exception {
        // A video segment is answered with status 302, no data, and a Location header that
        // holds an https address of 1198 to 1256 characters; the fields of that answer
        // stand in the order of the line below. The address is made up to that length.
        PlaybackSender sender = sender();
        String piece = "mlhls://localhost/itag/234/s/0/6006/slices%3D0-163158/0";
        String web = "https://rr4---sn-test.cdn.example/videoplayback/" + "t".repeat(1184);
        assertEquals(1232, web.length());
        sender.answerResources(address -> address.equals(piece)
                ? PlaybackSender.Resource.elsewhere(web)
                : PlaybackSender.Resource.elsewhere(307, null));
        sender.play(MASTER, 0, 0);
        SenderResources host = fixture.playback.sender(0);

        SenderResource where = host.fetch(piece, 10_000);
        assertEquals(fixture.log(), 302, where.status);
        assertFalse(where.isThere());
        assertEquals(0, where.data.length);
        assertEquals(Map.of("location", web), where.headers);
        assertTrue(fixture.log(), fixture.log().contains("Resource answer, its names and "
                + "types: {type: text of 20 characters, params: {FCUP_Response_URL: text of "
                + "55 characters, FCUP_Response_RequestID: whole number, "
                + "FCUP_Response_StatusCode: whole number, FCUP_Response_Headers: {Location: "
                + "text of 1232 characters}}}"));
        assertTrue(fixture.log(), fixture.log().contains(
                "Resource answer 1: it says the status 302, taken as 302"));
        assertFalse(fixture.log(), fixture.log().contains("tttt"));

        // A trial no real sender was seen to answer: elsewhere, and no address.
        SenderResource nowhere = host.fetch(MEDIA, 10_000);
        assertEquals(307, nowhere.status);
        assertEquals(Map.of(), nowhere.headers);
        assertEquals(0, nowhere.data.length);
    }

    @Test public void aSenderMayGiveEachResourceOnAConnectionOfItsOwn() throws Exception {
        PlaybackSender sender = sender();
        sender.giveResourcesOnNewConnections(true);
        sender.answerResources(address -> PlaybackSender.Resource.given(
                bytes("#EXTM3U\n" + address)));
        sender.play(MASTER, 0, 0);
        SenderResources host = fixture.playback.sender(0);
        for (int i = 0; i < 5; i++) {
            String address = "mlhls://localhost/a1/" + i + ".m3u8";
            assertArrayEquals(bytes("#EXTM3U\n" + address), host.fetch(address, 10_000).data);
        }
        assertEquals(5, sender.resourceRequests().size());
    }

    @Test public void aSenderThatSaysNothingOrNoKeepsNobodyWaiting() throws Exception {
        PlaybackSender sender = sender();
        // It holds nothing: the request is answered, and no resource ever comes.
        sender.answerResources(address -> null);
        sender.play(MASTER, 0, 0);
        SenderResources host = fixture.playback.sender(0);
        long before = System.nanoTime();
        SenderRefusalException silent = assertThrows(SenderRefusalException.class,
                () -> host.fetch(MASTER, 300));
        long waitedMs = (System.nanoTime() - before) / 1_000_000;
        assertEquals(SenderRefusalException.Reason.TIMED_OUT, silent.reason());
        assertTrue("waited " + waitedMs + " ms", waitedMs >= 300 && waitedMs < 5_000);

        // It refuses the request itself: known at once, however long the host would wait.
        sender.refuseResourceRequests(404);
        before = System.nanoTime();
        SenderRefusalException refused = assertThrows(SenderRefusalException.class,
                () -> host.fetch(MASTER, 20_000));
        assertEquals(SenderRefusalException.Reason.REFUSED, refused.reason());
        assertTrue((System.nanoTime() - before) / 1_000_000 < 5_000);

        // The host gives the video up: its sender hears it, as for any video that fails.
        fixture.playback.report(PlaybackStatus.FAILED);
        Map<String, Object> stopped = sender.awaitEvent(
                event -> "stopped".equals(event.get("state")), 5_000);
        assertNotNull(fixture.log(), stopped);
        assertEquals("error", stopped.get("reason"));
    }

    @Test public void theSenderThatStopsOrLeavesEndsTheWaitOfTheHost() throws Exception {
        PlaybackSender sender = sender();
        sender.answerResources(address -> null);
        sender.play(MASTER, 0, 0);
        SenderResources host = fixture.playback.sender(0);
        Future<SenderResource> waiting = asking.submit(() -> host.fetch(MASTER, 25_000));
        assertTrue(Await.until(() -> sender.resourceRequests().size() == 1, 5_000));
        sender.stop();
        assertEquals(SenderRefusalException.Reason.VIDEO_OVER, reason(waiting));

        // The next video is asked anew; its sender then closes its channel, which is how
        // a sender takes its video back.
        sender.play(MASTER, 0, 0);
        SenderResources next = fixture.playback.sender(1);
        Future<SenderResource> second = asking.submit(() -> next.fetch(MEDIA, 25_000));
        assertTrue(Await.until(() -> sender.resourceRequests().size() == 2, 5_000));
        sender.closeEvents();
        assertEquals(SenderRefusalException.Reason.VIDEO_OVER, reason(second));
        assertTrue(fixture.log(), Await.until(
                () -> fixture.sink.events().contains("playback stop"), 5_000));
    }

    @Test public void anotherDeviceCannotGiveAResourceInTheSendersPlace() throws Exception {
        PlaybackSender sender = sender();
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        sender.answerResources(address -> {
            try {
                release.await();
            } catch (InterruptedException over) {
                Thread.currentThread().interrupt();
            }
            return PlaybackSender.Resource.given(bytes("#EXTM3U\nits own\n"));
        });
        sender.play(MASTER, 0, 0);
        SenderResources host = fixture.playback.sender(0);
        Future<SenderResource> waiting = asking.submit(() -> host.fetch(MASTER, 25_000));
        assertTrue(Await.until(() -> sender.resourceRequests().size() == 1, 5_000));

        // A second device, with a session of its own and no video, answers every number
        // the receiver may have given the request.
        PlaybackSender other = fixture.sender(new FakeSender.Options()).playback();
        for (long number = 1; number <= 40; number++) {
            Map<String, Object> action = PlaybackSender.resourceAnswer(number, MASTER,
                    PlaybackSender.Resource.given(bytes("#EXTM3U\nof another\n")));
            assertEquals(200, other.exchange("POST", "/action",
                    "application/x-apple-binary-plist",
                    tv.mooncast.receiver.protocol.BplistCodec.write(action)).status());
        }
        assertFalse(fixture.log(), waiting.isDone());
        release.countDown();
        assertArrayEquals(bytes("#EXTM3U\nits own\n"), waiting.get(10, TimeUnit.SECONDS).data);
    }

    private static final String PICTURE = "mlhls://localhost/itag/616/mediadata.m3u8";
    private static final String SOUND = "mlhls://localhost/itag/233/mediadata.m3u8";

    /**
     * The sender of a video of the application YouTube, as the iPhone that was measured:
     * its playlists given after a while, each piece said to be elsewhere at once, and one
     * event behind for good once it was asked for two resources together.
     */
    private PlaybackSender senderThatFallsBehind() throws Exception {
        PlaybackSender sender = sender();
        sender.fallBehindWhenAskedTwoAtOnce(true);
        sender.answerResources(address -> {
            if (!address.endsWith(".m3u8")) {
                return PlaybackSender.Resource.elsewhere("https://cdn.example/" + address
                        .substring("mlhls://localhost/".length()));
            }
            try {
                // A playlist took the iPhone 13 to 190 ms.
                Thread.sleep(100);
            } catch (InterruptedException over) {
                Thread.currentThread().interrupt();
            }
            return PlaybackSender.Resource.given(bytes("#EXTM3U\n# " + address + "\n"));
        });
        return sender;
    }

    @Test public void aPlayerThatReadsTwoPlaylistsAtOnceIsServedByASenderThatWouldFallBehind()
            throws Exception {
        // A player asked for the picture and sound playlists in the
        // same millisecond, the two requests left together, and from there on the iPhone
        // answered each request when the next one reached it. The piece nothing was
        // asked after was given ten seconds late, to nobody, and the video failed.
        PlaybackSender sender = senderThatFallsBehind();
        sender.play(MASTER, 0, 0);
        SenderResources host = fixture.playback.sender(0);
        assertEquals(200, host.fetch(MASTER, 3_000).status);

        // The two playlists at once, then the pieces of each as soon as it is read: the
        // two loaders of a player, each asking for one thing at a time.
        List<Future<List<String>>> loaders = new java.util.ArrayList<>();
        for (String playlist : new String[] {PICTURE, SOUND}) {
            loaders.add(asking.submit(() -> {
                List<String> read = new java.util.ArrayList<>();
                read.add(new String(host.fetch(playlist, 3_000).data, StandardCharsets.UTF_8));
                String pieces = playlist.replace("mediadata.m3u8", "s/");
                for (int piece = 0; piece < 6; piece++) {
                    SenderResource where = host.fetch(pieces + piece, 3_000);
                    read.add(where.status + " " + where.headers.get("location"));
                }
                return read;
            }));
        }
        for (int i = 0; i < loaders.size(); i++) {
            String playlist = i == 0 ? PICTURE : SOUND;
            List<String> read;
            try {
                read = loaders.get(i).get(30, TimeUnit.SECONDS);
            } catch (java.util.concurrent.ExecutionException failed) {
                throw new AssertionError(failed.getCause() + "\n" + fixture.log(),
                        failed.getCause());
            }
            assertEquals("#EXTM3U\n# " + playlist + "\n", read.get(0));
            String where = "302 https://cdn.example/" + playlist.substring(
                    "mlhls://localhost/".length()).replace("mediadata.m3u8", "s/");
            for (int piece = 0; piece < 6; piece++) {
                assertEquals(where + piece, read.get(1 + piece));
            }
        }
        // Asked for one resource at a time, the sender never had two to give together.
        assertFalse(fixture.log(), sender.fellBehind());
        assertEquals(15, sender.resourceRequests().size());
        assertFalse(fixture.log(), fixture.log().contains("not given"));
        assertFalse(fixture.log(), fixture.log().contains("finds nobody waiting"));
        // The one of the two playlists that waited for the other says so in the log.
        assertTrue(fixture.log(), fixture.log().matches(
                "(?s).*Resource 3 asked from session \\(present\\): an address of \\d+ characters, after \\d+ ms in "
                        + "line\n.*"));
    }

    @Test public void aVideoWhoseLoadingIsToldJustBeforeItsFirstRequestPlaysWithThatSender()
            throws Exception {
        // In a handoff from mirroring to video, the loading event and the request for the
        // first playlist were queued 2 ms apart and left one behind the other. The
        // iPhone gave that playlist only when the next event reached it, ten seconds
        // later, and the video failed.
        PlaybackSender sender = sender();
        sender.fallBehindWhenAskedTwoAtOnce(true);
        sender.answerResources(address -> PlaybackSender.Resource.given(
                bytes("#EXTM3U\n# " + address + "\n")));
        sender.play(MASTER, 0, 0);
        SenderResources host = fixture.playback.sender(0);

        // A host fast enough that the two are queued together, as the app was that day.
        fixture.playback.report(PlaybackStatus.LOADING);
        SenderResource master;
        try {
            master = host.fetch(MASTER, 3_000);
        } catch (SenderRefusalException refused) {
            throw new AssertionError(refused + "\n" + fixture.log(), refused);
        }
        assertArrayEquals(bytes("#EXTM3U\n# " + MASTER + "\n"), master.data);
        assertNotNull(sender.awaitEvent(event -> "loading".equals(event.get("state")), 5_000));
        assertArrayEquals(bytes("#EXTM3U\n# " + PICTURE + "\n"),
                host.fetch(PICTURE, 3_000).data);
        fixture.playback.report(PlaybackStatus.PLAYING);
        assertNotNull(fixture.log(), sender.awaitEvent(
                event -> "playing".equals(event.get("state")), 5_000));
        assertFalse(fixture.log(), sender.fellBehind());
        assertEquals(List.of(MASTER, PICTURE), sender.resourceRequests());
        assertFalse(fixture.log(), fixture.log().contains("not given"));
        assertFalse(fixture.log(), fixture.log().contains("began no answer"));
    }

    @Test public void theSenderOfTheTrialsFallsOneEventBehindAsTheIphoneThatWasMeasured()
            throws Exception {
        // What the sender of the trials does once two requests wait together, which a
        // receiver that asks for one thing at a time only brings about by giving one up:
        // here a playlist that never comes, after which the next request leaves.
        String never = "mlhls://localhost/itag/18/mediadata.m3u8";
        PlaybackSender sender = sender();
        sender.fallBehindWhenAskedTwoAtOnce(true);
        sender.answerResources(address -> address.equals(never) ? null
                : PlaybackSender.Resource.given(bytes("#EXTM3U\n# " + address + "\n")));
        sender.play(MASTER, 0, 0);
        SenderResources host = fixture.playback.sender(0);
        assertArrayEquals(bytes("#EXTM3U\n# " + MASTER + "\n"), host.fetch(MASTER, 3_000).data);
        assertEquals(SenderRefusalException.Reason.TIMED_OUT, assertThrows(
                SenderRefusalException.class, () -> host.fetch(never, 300)).reason());
        assertFalse(sender.fellBehind());

        // The sender still owes that one when the next reaches it: it falls behind, and
        // the event stays unread, neither acknowledged nor answered, however long.
        Future<SenderResource> picture = asking.submit(() -> host.fetch(PICTURE, 20_000));
        assertTrue(fixture.log(), Await.until(sender::fellBehind, 5_000));
        Thread.sleep(400);
        assertFalse(picture.isDone());
        assertEquals(List.of(MASTER, never), sender.resourceRequests());

        // The next event, whatever it says, is what makes the sender deal with that one;
        // and it stays unread in its turn.
        fixture.playback.report(PlaybackStatus.PLAYING);
        assertArrayEquals(bytes("#EXTM3U\n# " + PICTURE + "\n"),
                picture.get(10, TimeUnit.SECONDS).data);
        assertNull(sender.awaitEvent(event -> "playing".equals(event.get("state")), 400));
        Future<SenderResource> sound = asking.submit(() -> host.fetch(SOUND, 20_000));
        assertNotNull(fixture.log(), sender.awaitEvent(
                event -> "playing".equals(event.get("state")), 5_000));
        Thread.sleep(400);
        assertFalse(sound.isDone());
        assertEquals(List.of(MASTER, never, PICTURE), sender.resourceRequests());
        fixture.playback.report(PlaybackStatus.PAUSED);
        assertArrayEquals(bytes("#EXTM3U\n# " + SOUND + "\n"),
                sound.get(10, TimeUnit.SECONDS).data);
        assertNull(sender.awaitEvent(event -> "paused".equals(event.get("state")), 400));
    }

    private static SenderRefusalException.Reason reason(Future<SenderResource> waiting)
            throws Exception {
        try {
            waiting.get(10, TimeUnit.SECONDS);
        } catch (java.util.concurrent.ExecutionException failed) {
            return ((SenderRefusalException) failed.getCause()).reason();
        }
        throw new AssertionError("a resource was given");
    }

    @Test public void aHostThatDoesNotPlayThroughItsSenderRefusesTheVideo() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender sender = fixture.sender(new FakeSender.Options()).playback();
        sender.openEvents();
        assertEquals(400, sender.exchange("POST", "/play", "text/parameters",
                bytes("Content-Location: " + MASTER + "\n")).status());
        assertEquals(List.of(), fixture.sink.events());
        assertNull(sender.awaitEvent(event -> true, 200));
    }
}
