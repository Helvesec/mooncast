package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import tv.mooncast.receiver.net.HttpRequest;
import tv.mooncast.receiver.net.HttpRequestReader;
import tv.mooncast.receiver.protocol.XmlPlist;

/** Who may put something on the screen, where no connection is needed to tell. */
public final class MediaPlaybackTest {
    private final List<String> endedSessions = new ArrayList<>();
    private final List<MediaSelection> intents = new ArrayList<>();
    private final List<MediaSelection> selections = new ArrayList<>();
    private final List<String> calls = new ArrayList<>();
    private final List<Boolean> photoStopsVideo = new ArrayList<>();
    private final List<PlaybackRequest> videos = new ArrayList<>();
    private final List<PlaybackListener> listeners = new ArrayList<>();
    private final AirPlayReceiver receiver = new AirPlayReceiver(ReceiverConfig
            .builder("Test", ReceiverIdentity.generate()).mediaPlayback(true).build(),
            new NoMirror(), new Calls());
    private final MediaPlayback playback = receiver.playback();

    @Test public void repeatedExplicitIntentReachesLocalChoicesWithoutRepeatingPlayerReports() {
        playback.play("s", video("clip"), this, null);
        MediaSelection english = new MediaSelection(List.of(new MediaSelection.Group(
                MediaSelection.SOUND, false, MediaSelection.Option.of("en", "English"))));
        playback.selected("s", english);
        playback.selected("s", english);
        playback.selected("unrelated", english);
        assertEquals(List.of(english, english), intents);
        assertEquals(List.of(english), selections);
        listeners.get(0).onPlaybackStatus(PlaybackStatus.ENDED);
        playback.selected("s", english);
        assertEquals("fresh intent still applies when replaying the ended video", 3,
                intents.size());
    }

    @Test public void localChoicesEndOnlyWithTheLastReverseChannelNotAPlaylistStop() {
        ReverseChannel event = playback.openChannel("s", "event", () -> {});
        ReverseChannel data = playback.openChannel("s", "data", () -> {});
        playback.play("s", video("clip"), this, null);
        playback.stop("s");
        assertEquals(List.of(), endedSessions);
        playback.channelClosed(event);
        assertEquals(List.of(), endedSessions);
        data.serve(new ByteArrayInputStream(new byte[0]), new ByteArrayOutputStream());
        playback.channelClosed(data);
        assertEquals(List.of("s"), endedSessions);
        playback.channelClosed(data);
        assertEquals(List.of("s"), endedSessions);
    }

    @Test public void aBrokenLinkDoesNotForgetChoicesOfAVideoThatCanPlayOn() {
        ReverseChannel channel = playback.openChannel("s", "event", () -> {});
        playback.channelClosed(channel);
        assertEquals(List.of(), endedSessions);
    }

    @Test public void freshPlaySessionsCarryTheSameDeviceAcrossAStop() throws Exception {
        PlaybackRequests requests = new PlaybackRequests(playback, receiver.info(),
                ReceiverLog.NONE, () -> {});
        String body = "Content-Location: https://example.test/clip.mp4\r\n"
                + "clientBundleID: com.google.ios.youtubemusic\r\n";
        for (String session : List.of("play-one", "play-two")) {
            assertEquals(200, requests.handle(request("POST /play HTTP/1.1\r\n"
                    + "X-Apple-Session-ID: " + session + "\r\n"
                    + "X-Apple-Device-ID: 0x02005e10abc1\r\n"
                    + "Content-Length: " + body.length() + "\r\n\r\n" + body)).status());
            assertEquals(200, requests.handle(request("POST /stop HTTP/1.1\r\n"
                    + "X-Apple-Session-ID: " + session + "\r\n"
                    + "Content-Length: 0\r\n\r\n")).status());
        }
        assertEquals(List.of("play-one", "play-two"),
                videos.stream().map(request -> request.senderSession).toList());
        for (int i = 0; i < videos.size(); i++) {
            assertEquals("02005e10abc1", videos.get(i).senderDevice);
            assertSame(((Show) listeners.get(i)).request, videos.get(i));
            assertFalse(videos.get(i).toString().contains("02005e10abc1"));
        }
    }

    @Test public void onlyAnEmptyPlaybackUsesTheDeviceOfTheRetainedClipWhenStopped() {
        playback.play("play-one", video("clip"), this, "02005e10abc1");
        listeners.get(0).onPlaybackStatus(PlaybackStatus.ENDED);
        assertEquals(null, playback.stopByHost(null));
        assertEquals("02005e10abc1", playback.stopByHost("0x02005e10abc1"));
        playback.stop("play-one");
        assertEquals("02005e10abc1", playback.stopByHost("02005e10abc1"));
        playback.photo("photo", new Photo(new byte[] {1}, "", "still", ""), this, null);
        assertEquals(null, playback.stopByHost("02005e10abc1"));
        playback.play("play-two", video("clip"), this, null);
        assertEquals(null, playback.stopByHost("02005e10abc1"));
    }

    @Test public void replayingAnEndedVideoKeepsItsSessionAndLaterChoices() {
        playback.play("sender-a", video("clip"), this, "02005e10abc1");
        MediaSelection chosen = new MediaSelection(List.of(new MediaSelection.Group(
                MediaSelection.SOUND, false, MediaSelection.Option.of("fr", "French"))));
        playback.selected("sender-a", chosen);
        playback.muted("sender-a", true);
        listeners.get(0).onPlaybackStatus(PlaybackStatus.ENDED);
        playback.seek("sender-a", 42);
        playback.rate("sender-a", 1, this);

        PlaybackRequest replay = videos.get(1);
        assertEquals("sender-a", replay.senderSession);
        assertEquals("02005e10abc1", replay.senderDevice);
        assertEquals(chosen, replay.selection);
        assertEquals(true, replay.parameters.get("muted"));
        assertEquals(42, replay.startSeconds, 0);
        assertSame(((Show) listeners.get(1)).request, replay);
    }

    @Test public void aSlideIsShownOnlyByTheShowThatHasTheScreen() {
        ReverseChannel channel = playback.openChannel("s", "event", () -> { });
        SlideShow late = new SlideShow(playback, channel, "/slideshows/1", 1, "",
                null, ReceiverLog.NONE);
        Photo slide = new Photo(new byte[] {1}, "", "slide", "");

        // A show whose thread was already asking for the screen when it lost it: with
        // nothing on screen, then with the photo of someone else, it shows nothing.
        assertFalse(playback.showSlide(late, slide, 1));
        playback.photo("other", new Photo(new byte[] {2}, "", "theirs", ""), this, null);
        assertFalse(playback.showSlide(late, slide, 2));
        playback.slidesFinished(late);
        assertEquals(List.of("photo theirs"), calls);
    }

    @Test public void aChannelItsConnectionNeverCameToServeDoesNotStay() throws Exception {
        PlaybackRequests leaving = new PlaybackRequests(playback, receiver.info(),
                ReceiverLog.NONE, () -> { });
        assertEquals(101, leaving.handle(request("POST /reverse HTTP/1.1\r\n"
                + "X-Apple-Session-ID: s\r\nContent-Length: 0\r\n\r\n")).status());
        // The sender left before the answer could be written: the connection ends without
        // ever taking the channel up.
        leaving.connectionClosed();

        // No channel is left to ask the photos of a slide show over.
        PlaybackRequests next = new PlaybackRequests(playback, receiver.info(),
                ReceiverLog.NONE, () -> { });
        byte[] show = XmlPlist.write(Map.of("state", "playing"));
        assertEquals(412, next.handle(request("PUT /slideshows/1 HTTP/1.1\r\n"
                + "X-Apple-Session-ID: s\r\nContent-Length: " + show.length + "\r\n\r\n"
                + new String(show, StandardCharsets.UTF_8))).status());
        assertEquals(List.of(), calls);
    }

    /**
     * A sender that takes its video back says so to the sink apart from any other end: it
     * removes it from its list, stops it, or closes its channel; an iPhone that hands over one
     * video after another asks for the next 145 to 504 ms later (20 November 2026), which the
     * screen of the one taken back may wait for. Anything else that ends a video is a stop.
     */
    @Test public void aVideoItsSenderTakesBackIsSaidApartFromAnyOtherEnd() {
        TellsApart apart = new TellsApart();
        MediaPlayback told = receiverWith(apart).playback();

        told.play("s", video("a"), this, null);
        told.removed("s", "a");
        told.play("s", video("b"), this, null);
        told.stop("s");
        told.play("s", video("c"), this, null);
        ReverseChannel channel = told.openChannel("s", "event", () -> { });
        // The sender closes it: the channel reads its end at once.
        channel.serve(new ByteArrayInputStream(new byte[0]), new ByteArrayOutputStream());
        told.channelClosed(channel);
        assertEquals(List.of("play", "taken back", "play", "taken back", "play", "taken back"),
                apart.calls);

        apart.calls.clear();
        told.play("s", video("d"), this, null);
        told.yieldSound();
        told.play("s", video("e"), this, null);
        told.yieldScreen();
        told.play("s", video("f"), this, null);
        told.stopByHost(null);
        told.play("s", video("g"), this, null);
        told.close();
        assertEquals(List.of("play", "stop", "play", "stop", "play", "stop", "play", "stop"),
                apart.calls);
    }

    /** A sink that does not tell a video taken back from any other end hears a stop. */
    @Test public void aSinkThatDoesNotTellThemApartHearsAStop() {
        playback.play("s", video("a"), this, null);
        playback.removed("s", "a");
        assertEquals(List.of("play", "stop"), calls);
    }

    @Test public void aPhotoAndTheVideoItStopsReachTheSinkAsOneRequest() {
        playback.play("s", video("a"), this, null);
        playback.photo("s", new Photo(new byte[] {1}, "", "first", ""), this, null);

        assertEquals("the sink can register the replacement before stopping the video",
                List.of(true), photoStopsVideo);
        assertEquals("the default adapter still stops once, before showing the photo",
                List.of("play", "stop", "photo first"), calls);
    }

    @Test public void aPhotoWithoutAVideoToReplaceDoesNotAskTheSinkToStopOne() {
        playback.photo("s", new Photo(new byte[] {1}, "", "first", ""), this, null);
        playback.photo("s", new Photo(new byte[] {2}, "", "next", ""), this, null);

        assertEquals(List.of(false, false), photoStopsVideo);
        assertEquals(List.of("photo first", "photo next"), calls);
    }

    /** An unusable queued item does not take the retained screen from its sender. */
    @Test public void anUnusableQueuedItemDoesNotCloseTheRetainedScreen() {
        TellsApart apart = new TellsApart();
        MediaPlayback told = receiverWith(apart).playback();
        told.play("s", video("a"), this, null);
        told.removed("s", "a");
        told.inserted("s", null, "q", this, null);
        told.removed("s", "q");
        assertEquals(List.of("play", "taken back"), apart.calls);
    }

    @Test public void theMusicAppQueuesItsTemporaryClipAndReturnsTheKeptScreen() {
        TellsApart apart = new TellsApart();
        MediaPlayback told = receiverWith(apart).playback();
        told.play("s", video("a"), this, null);
        told.removed("s", "a");
        PlaybackRequest queued = new PlaybackRequest("https://example.test/clip", 0, 0, 1,
                Map.of("uuid", "temporary", "clientBundleID", "com.google.ios.youtubemusic"));
        told.inserted("s", queued, "temporary", this, null);
        told.seek("s", 42);
        told.removed("s", "temporary");
        assertEquals(List.of("play", "taken back", "queued"), apart.calls);
    }

    @Test public void anInsertionAfterRemovalBecomesTheCurrentVideoAndAcceptsSeek() {
        playback.play("s", video("old"), this, "020000000001");
        playback.removed("s", "old");
        playback.inserted("s", video("new"), "new", this, "020000000001");
        playback.seek("s", 42.5);
        assertEquals(2, videos.size());
        assertEquals("new", videos.get(1).parameters.get("uuid"));
        assertEquals(List.of("play", "stop", "play", "seek"), calls);
    }

    @Test public void aReplacementStartsAtTheLastRateSaidDuringItsGap() {
        for (double rate : List.of(0.0, 0.5, 1.0)) {
            playback.play("s", video("old"), this, "020000000001");
            playback.removed("s", "old");
            playback.rate("s", 1, this);
            playback.rate("s", rate, this);
            playback.inserted("s", video("new"), "new", this, "020000000001");
            assertEquals(rate, videos.get(videos.size() - 1).rate, 0);
        }
        assertFalse("there was no player to send the gap rate to", calls.contains("rate"));
    }

    @Test public void aGapRateBelongsOnlyToItsRemovedItemAndSession() {
        playback.play("s", video("old"), this, null);
        playback.removed("s", "old");
        playback.rate("foreign", 0, this);
        playback.inserted("s", video("new"), "new", this, null);
        assertEquals(1, videos.get(1).rate, 0);
        playback.removed("s", "new");
        playback.rate("s", 0, this);
        playback.stop("s");
        playback.play("s", video("later"), this, null);
        playback.rate("s", 0, this);
        playback.removed("s", "later");
        playback.inserted("s", video("last"), "last", this, null);
        assertEquals(1, videos.get(3).rate, 0);
        assertEquals(1, calls.stream().filter("rate"::equals).count());
    }

    @Test public void aQueueCannotReplaceAnotherSenderOrAnExistingVideo() {
        playback.play("s", video("old"), this, "020000000001");
        playback.inserted("s", video("queued"), "queued", this, "020000000001");
        assertEquals(1, videos.size());
        playback.removed("s", "old");
        playback.inserted("other", video("foreign"), "foreign", this, "020000000001");
        playback.inserted("s", video("foreign"), "foreign", this, "020000000002");
        assertEquals(1, videos.size());
        playback.play("other", video("current"), this, "020000000002");
        playback.inserted("s", video("stale"), "stale", this, "020000000001");
        assertEquals(2, videos.size());
        assertEquals("current", videos.get(1).parameters.get("uuid"));
    }

    @Test public void aStopCancelsTheRemovedItemAndDoesNotLeaveAnInsertionToReviveIt() {
        playback.play("s", video("old"), this, null);
        playback.removed("s", "old");
        playback.stop("s");
        playback.inserted("s", video("new"), "new", this, null);
        assertEquals(1, videos.size());
    }

    @Test public void losingTheLastChannelOrOpeningSoundCancelsTheReplacementSlot() {
        for (boolean channel : List.of(false, true)) {
            ReverseChannel events = playback.openChannel("s", "event", () -> {});
            playback.play("s", video("old"), this, null);
            playback.removed("s", "old");
            int before = videos.size();
            if (channel) { events.close(); playback.channelClosed(events); }
            else playback.yieldSound();
            playback.inserted("s", video("new"), "new", this, null);
            assertEquals(before, videos.size());
        }
    }

    @Test public void aViewerLeavingTheKeptScreenCancelsAnInsertedReplacement() {
        playback.play("s", video("old"), this, null);
        playback.removed("s", "old");
        playback.stopByHost(null);
        playback.inserted("s", video("new"), "new", this, null);
        assertEquals(1, videos.size());
    }

    @Test public void anInsertionWaitingForTakeoverCannotUseALaterRemoval() throws Exception {
        playback.play("s", video("old"), this, null);
        playback.removed("s", "old");
        java.lang.reflect.Field field = AirPlayReceiver.class.getDeclaredField("takeover");
        field.setAccessible(true);
        Object takeover = field.get(receiver);
        Thread inserting = new Thread(() ->
                playback.inserted("s", video("late"), "late", this, null), "waiting-insert");
        try {
            synchronized (takeover) {
                inserting.start();
                long until = System.nanoTime() + 2_000_000_000L;
                while (inserting.getState() != Thread.State.BLOCKED && System.nanoTime() < until)
                    Thread.sleep(1);
                assertEquals(Thread.State.BLOCKED, inserting.getState());
                assertTrue(java.util.Arrays.stream(inserting.getStackTrace())
                        .anyMatch(frame -> frame.getMethodName().equals("takeScreenForPlayback")));
                playback.play("s", video("new"), this, null);
                playback.removed("s", "new");
            }
        } finally { inserting.join(2_000); }
        assertFalse(inserting.isAlive());
        assertEquals(2, videos.size());
        playback.inserted("s", video("right"), "right", this, null);
        assertEquals(3, videos.size());
    }

    private static PlaybackRequest video(String uuid) {
        return new PlaybackRequest("http://192.0.2.1/" + uuid + ".mp4", 0, 0, 1,
                Map.of("uuid", uuid));
    }

    private static AirPlayReceiver receiverWith(PlaybackSink sink) {
        return new AirPlayReceiver(ReceiverConfig.builder("Test", ReceiverIdentity.generate())
                .mediaPlayback(true).build(), new NoMirror(), sink);
    }

    /** A sink that tells a video its sender takes back, and a video it queues. */
    private static final class TellsApart implements PlaybackSink {
        final List<String> calls = new ArrayList<>();

        @Override public void onPlay(PlaybackRequest request, PlaybackListener listener) {
            calls.add("play");
        }
        @Override public void onSeek(double positionSeconds) {}
        @Override public void onRate(double rate) {}
        @Override public void onMuted(boolean muted) {}
        @Override public void onStop() { calls.add("stop"); }
        @Override public void onTakenBack() { calls.add("taken back"); }
        @Override public void onQueued() { calls.add("queued"); }
        @Override public PlaybackState playbackState() { return PlaybackState.NOT_READY; }
        @Override public void onPhoto(Photo photo) {}
        @Override public void onPhotoCleared() {}
    }

    private static HttpRequest request(String text) throws Exception {
        return new HttpRequestReader(new ByteArrayInputStream(
                text.getBytes(StandardCharsets.UTF_8)), 1 << 20).read();
    }

    @Test public void thePhotosGivenAheadAreBoundedInNumberAndInSize() {
        PhotoCache cache = new PhotoCache();
        for (int i = 0; i < PhotoCache.MAX_PHOTOS + 3; i++) {
            cache.put(new Photo(new byte[10], "", "key-" + i, ""));
        }
        assertEquals(PhotoCache.MAX_PHOTOS, cache.size());
        assertEquals(null, cache.get("key-2"));
        assertTrue(cache.get("key-3") != null);

        byte[] third = new byte[(int) (PhotoCache.MAX_BYTES / 3) + 1];
        for (int i = 0; i < 3; i++) cache.put(new Photo(third, "", "big-" + i, ""));
        assertEquals("the oldest went to make room", null, cache.get("big-0"));
        assertTrue(cache.get("big-1") != null && cache.get("big-2") != null);
        assertEquals(2, cache.size());
        // A photo without a key cannot be asked for again, so it is not kept.
        cache.put(new Photo(new byte[10], "", "", ""));
        assertEquals(2, cache.size());
    }

    private final class Calls implements PlaybackSink {
        @Override public void onSenderSessionEnded(String session) { endedSessions.add(session); }
        @Override public void onSelectionRequested(MediaSelection chosen) { intents.add(chosen); }
        @Override public void onSelection(MediaSelection chosen) { selections.add(chosen); }
        @Override public void onPlay(PlaybackRequest request, PlaybackListener listener) {
            calls.add("play");
            videos.add(request);
            listeners.add(listener);
        }
        @Override public void onSeek(double positionSeconds) { calls.add("seek"); }
        @Override public void onRate(double rate) { calls.add("rate"); }
        @Override public void onMuted(boolean muted) { calls.add("muted " + muted); }
        @Override public void onStop() { calls.add("stop"); }
        @Override public PlaybackState playbackState() { return PlaybackState.NOT_READY; }
        @Override public void onPhoto(Photo photo, boolean stopVideo) {
            photoStopsVideo.add(stopVideo);
            PlaybackSink.super.onPhoto(photo, stopVideo);
        }
        @Override public void onPhoto(Photo photo) { calls.add("photo " + photo.assetKey); }
        @Override public void onPhotoCleared() { calls.add("photoCleared"); }
    }

    private static final class NoMirror implements MediaSink {
        @Override public void onSessionOpened(SessionInfo session) {}
        @Override public void onVideoFormat(VideoFormat format) {}
        @Override public void onVideoFrame(VideoFrame frame) {}
        @Override public void onVideoClosed() {}
        @Override public void onAudioFormat(AudioFormat format) {}
        @Override public void onAudioFrame(AudioFrame frame) {}
        @Override public void onAudioFlush() {}
        @Override public void onAudioClosed() {}
        @Override public void onVolume(double decibels) {}
        @Override public void onSessionClosed(SessionInfo session) {}
    }
}
