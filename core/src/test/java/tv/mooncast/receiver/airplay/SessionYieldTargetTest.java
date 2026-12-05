package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;

/** A delayed yield belongs to the captured session, not whoever owns the sink later. */
public final class SessionYieldTargetTest {
    private static final String SENDER_MARKER = "synthetic-sender-marker";
    private static final String DEVICE_MARKER = "02000000000A";

    @Test public void coveringTheSessionKeepsTheSenderNameOutOfTheJournal() throws Exception {
        try (Fixture f = new Fixture()) {
            f.coverScreenSession();
            assertPrivateEvent(f.events.log, "stays open under");
        }
    }

    @Test public void uncoveringTheSessionKeepsTheSenderNameOutOfTheJournal() throws Exception {
        try (Fixture f = new Fixture()) {
            Object cover = f.coverScreenSession();
            f.receiver.giveScreenBack(cover);
            assertPrivateEvent(f.events.log, "The screen returns to the session");
        }
    }

    @Test public void endingAnIdleVideoSessionKeepsTheSenderNameOutOfTheJournal() throws Exception {
        try (Fixture f = new Fixture()) {
            MirrorSession session = f.session(SENDER_MARKER, "Model", DEVICE_MARKER);
            session.open(0);
            f.showMedia(true, DEVICE_MARKER);
            f.receiver.stopPlayback();
            assertTrue(session.info().over());
            assertPrivateEvent(f.events.log, "carried nothing but the video");
        }
    }

    private static void assertPrivateEvent(List<String> log, String event) {
        String line = log.stream().filter(message -> message.contains(event)).findFirst()
                .orElseThrow(() -> new AssertionError("Missing journal event: " + event));
        assertFalse("The session name reached the journal", line.contains(SENDER_MARKER));
    }

    @Test public void aSessionOpenedBetweenStoppingPlaybackAndClosingTheTargetStaysOpen()
            throws Exception {
        for (boolean sameDescription : new boolean[] {false, true}) {
            try (Fixture f = new Fixture()) {
                MirrorSession first = f.session("First", "Model");
                MirrorSession next = f.session(sameDescription ? "First" : "Next", "Model");
                first.open(0);
                SessionInfo captured = first.info();
                assertNotSame(captured, next.info());
                f.showPhoto();

                CountDownLatch playbackStopped = new CountDownLatch(1);
                CountDownLatch replacementOpened = new CountDownLatch(1);
                ExecutorService threads = Executors.newFixedThreadPool(2);
                try {
                    Future<?> yielding = threads.submit(() -> {
                        f.receiver.stopPlayback(captured);
                        playbackStopped.countDown();
                        await(replacementOpened, "the replacement session opened");
                        f.receiver.closeSession(captured);
                    });
                    Future<?> replacing = threads.submit(() -> {
                        await(playbackStopped, "stopPlayback returned its takeover lock");
                        try {
                            next.open(0);
                        } finally {
                            replacementOpened.countDown();
                        }
                        return null;
                    });
                    replacing.get(5, TimeUnit.SECONDS);
                    yielding.get(5, TimeUnit.SECONDS);
                } finally {
                    playbackStopped.countDown();
                    replacementOpened.countDown();
                    threads.shutdownNow();
                    assertTrue("both test workers ended", threads.awaitTermination(5,
                            TimeUnit.SECONDS));
                }

                assertEquals("the media really stopped before takeover", 1,
                        f.events.photosCleared.get());
                assertTrue("the replacement ended the former session", captured.over());
                assertFalse("a late yield must not end the replacement", next.info().over());
                assertEquals(List.of(captured, next.info()), f.events.opened);
                assertEquals("only the old session ended", List.of(captured), f.events.closed);

                // The replacement still owns the sink and can itself be closed deliberately.
                f.receiver.closeSession(next.info());
                assertTrue(next.info().over());
                assertEquals(List.of(captured, next.info()), f.events.closed);
            }
        }
    }

    @Test public void aReplacementAndItsMediaSurviveWhenTheyArriveBeforeTheOldYieldRuns()
            throws Exception {
        for (boolean video : new boolean[] {false, true}) {
            try (Fixture f = new Fixture()) {
                MirrorSession first = f.session("Sender", "Model");
                MirrorSession next = f.session("Sender", "Model", "112233445566");
                first.open(0);
                SessionInfo captured = first.info();
                CountDownLatch taskWaiting = new CountDownLatch(1);
                CountDownLatch replacementReady = new CountDownLatch(1);
                ExecutorService thread = Executors.newSingleThreadExecutor();
                try {
                    Future<?> staleYield = thread.submit(() -> {
                        taskWaiting.countDown();
                        await(replacementReady, "the replacement has its own media");
                        f.receiver.stopPlayback(captured);
                        f.receiver.closeSession(captured);
                    });
                    await(taskWaiting, "the old session's yield is queued");
                    next.open(0);
                    // No stream was set up: stopping this video would also close its session.
                    f.showMedia(video, "112233445566");
                    replacementReady.countDown();
                    staleYield.get(5, TimeUnit.SECONDS);
                } finally {
                    replacementReady.countDown();
                    thread.shutdownNow();
                    assertTrue("the test worker ended", thread.awaitTermination(5,
                            TimeUnit.SECONDS));
                }

                assertTrue(captured.over());
                assertFalse("the replacement's idle session stays open", next.info().over());
                assertEquals("its media was not stopped by the old yield", 0,
                        f.events.mediaStops());
                assertEquals(List.of(captured), f.events.closed);

                f.receiver.stopPlayback(next.info());
                assertEquals("its own yield really stops its media", 1, f.events.mediaStops());
                f.receiver.closeSession(next.info());
                assertEquals(List.of(captured, next.info()), f.events.closed);
            }
        }
    }

    @Test public void theCapturedSessionClosesWhenItStillOwnsTheSink() throws Exception {
        for (boolean video : new boolean[] {false, true}) {
            try (Fixture f = new Fixture()) {
                MirrorSession current = f.session("Sender", "Model", "112233445566");
                current.open(0);
                SessionInfo captured = current.info();
                f.showMedia(video, "112233445566");

                f.receiver.stopPlayback(captured);
                assertEquals("the current target's media stopped", 1, f.events.mediaStops());
                assertEquals("only an idle video's session closes with its media", video,
                        captured.over());
                f.receiver.closeSession(captured);

                assertTrue("the requested session ended", captured.over());
                assertEquals(List.of(captured), f.events.closed);
                f.receiver.closeSession(captured);
                assertEquals("the same close is not delivered twice", List.of(captured),
                        f.events.closed);
            }
        }
    }

    @Test public void closingAnIdleVideoSessionDoesNotLogTheSenderName() throws Exception {
        try (Fixture f = new Fixture()) {
            String name = "idle session redaction fixture";
            String device = "02005e000001";
            MirrorSession current = f.session(name, "Model", device);
            current.open(0);
            f.showMedia(true, device);

            f.receiver.stopPlayback(current.info());

            assertTrue(current.info().over());
            assertTrue(f.events.log.stream().anyMatch(line -> line.contains("its viewer left")));
            assertFalse("Closing a session logged its sender name",
                    f.events.log.stream().anyMatch(line -> line.contains(name)));
        }
    }

    @Test public void coveringAndRestoringASessionDoesNotLogTheSenderName() throws Exception {
        try (Fixture f = new Fixture()) {
            String name = "covered session redaction fixture";
            String device = "02005e000001";
            MirrorSession current = f.session(name, "Model", device);
            current.open(0);
            f.events.retainsCoveredSession = true;
            f.receiver.claimScreen(current);
            f.showMedia(true, device);
            f.receiver.playback().stop("video");

            assertFalse(current.info().over());
            assertTrue(f.events.log.stream().anyMatch(line -> line.contains("stays open under")));
            assertTrue(f.events.log.stream().anyMatch(line -> line.contains("screen returns")));
            assertFalse("Covering and restoring a session logged its sender name",
                    f.events.log.stream().anyMatch(line -> line.contains(name)));
        }
    }

    @Test public void aNullTargetDoesNotCloseTheSessionThatOwnsTheSink() throws Exception {
        try (Fixture f = new Fixture()) {
            f.receiver.closeSession(null);
            MirrorSession current = f.session("Sender", "Model");
            current.open(0);
            f.showPhoto();

            f.receiver.stopPlayback(null);
            f.receiver.closeSession(null);

            assertFalse("a yield without a session has no session to close", current.info().over());
            assertEquals("a null target cannot stop an active session's photo", 0,
                    f.events.mediaStops());
            assertEquals(List.of(), f.events.closed);
            f.receiver.stopPlayback(current.info());
            assertEquals(1, f.events.mediaStops());
            f.receiver.closeSession(current.info());
            assertEquals(List.of(current.info()), f.events.closed);
        }
    }

    @Test public void aNullTargetCanStopMediaWhenNoSessionOwnsTheSink() throws Exception {
        for (boolean video : new boolean[] {false, true}) {
            try (Fixture f = new Fixture()) {
                f.showMedia(video, null);
                f.receiver.stopPlayback(null);
                f.receiver.closeSession(null);
                assertEquals("sessionless media can still yield", 1, f.events.mediaStops());
                assertEquals(List.of(), f.events.closed);
            }
        }
    }

    @Test public void anEndedTargetCannotStopMediaWithNoSession() throws Exception {
        for (boolean video : new boolean[] {false, true}) {
            try (Fixture f = new Fixture()) {
                MirrorSession former = f.session("Sender", "Model");
                former.open(0);
                SessionInfo captured = former.info();
                former.close();
                f.showMedia(video, null);

                f.receiver.stopPlayback(captured);
                f.receiver.closeSession(captured);

                assertEquals("the old target does not own sessionless media", 0,
                        f.events.mediaStops());
                assertEquals(List.of(captured), f.events.closed);
                f.receiver.stopPlayback(null);
                assertEquals(1, f.events.mediaStops());
            }
        }
    }

    @Test public void matchingSenderFieldsAreNotTheIdentityOfTheSession() throws Exception {
        try (Fixture f = new Fixture()) {
            MirrorSession current = f.session("Sender", "Model");
            current.open(0);
            SessionInfo actual = current.info();
            SessionInfo sameFields = new SessionInfo(actual.senderName, actual.senderModel,
                    actual.clock);
            assertNotSame(actual, sameFields);
            f.showPhoto();

            f.receiver.stopPlayback(sameFields);
            f.receiver.closeSession(sameFields);

            assertFalse("even identical public fields do not identify a session", actual.over());
            assertEquals("matching fields cannot identify its media either", 0,
                    f.events.mediaStops());
            assertEquals(List.of(), f.events.closed);
            f.receiver.stopPlayback(actual);
            f.receiver.closeSession(actual);
            assertEquals(List.of(actual), f.events.closed);
        }
    }

    @Test public void stoppingARetainedClipEndsOnlyItsCapturedDeviceAndSession() throws Exception {
        for (int scenario = 0; scenario < 6; scenario++) {
            try (Fixture f = new Fixture()) {
                MirrorSession first = f.session("Sender", "Model", "02005e10abc1");
                first.open(0);
                SessionInfo captured = first.info();
                f.showMedia(true, "02005e10abc1");
                f.receiver.playback().stop("video");
                if (scenario == 1) f.receiver.claimSound(first);
                if (scenario == 2) f.showPhoto();
                if (scenario == 3) f.receiver.claimScreen(first);
                MirrorSession next = null;
                if (scenario == 4) {
                    next = f.session("Sender", "Model", "02005e10abc1");
                    next.open(0);
                    f.showPhoto();
                }
                f.receiver.stopPlayback(captured, scenario == 5 ? "02005e10abc2" : "02005e10abc1");
                assertEquals(scenario == 0 || scenario == 1 || scenario == 4, captured.over());
                if (next != null) {
                    assertFalse(next.info().over());
                    assertEquals(0, f.events.photosCleared.get());
                }
            }
        }
    }

    private static void await(CountDownLatch latch, String step) {
        try {
            assertTrue(step, latch.await(5, TimeUnit.SECONDS));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Interrupted while waiting for " + step, interrupted);
        }
    }

    private static final class Fixture implements AutoCloseable {
        private static final InetAddress LOOPBACK = InetAddress.getLoopbackAddress();
        final Events events = new Events();
        final AirPlayReceiver receiver = new AirPlayReceiver(ReceiverConfig
                .builder("Test", ReceiverIdentity.generate()).bindAddress(LOOPBACK)
                .mediaPlayback(true).log(events).build(), events, events);
        final List<MirrorSession> sessions = new ArrayList<>();

        MirrorSession session(String name, String model) {
            return session(name, model, null);
        }

        MirrorSession session(String name, String model, String device) {
            MirrorSession session = new MirrorSession(receiver, LOOPBACK, LOOPBACK, null, null,
                    name, model, device, () -> {});
            sessions.add(session);
            return session;
        }

        void showPhoto() {
            showMedia(false, null);
        }

        Object coverScreenSession() throws Exception {
            events.retainsCoveredSession = true;
            MirrorSession session = session(SENDER_MARKER, "Model", DEVICE_MARKER);
            session.open(0);
            receiver.claimScreen(session);
            Object[] cover = new Object[1];
            receiver.takeScreenForPlayback(false, DEVICE_MARKER, taken -> cover[0] = taken);
            assertTrue("The session was covered", cover[0] != null);
            return cover[0];
        }

        void showMedia(boolean video, String device) {
            if (video) {
                receiver.playback().play("video", new PlaybackRequest(
                        "https://example.invalid/clip.mp4", 0, 0, 1, Map.of()), this, device);
                assertEquals(1, events.videosStarted.get());
                return;
            }
            receiver.playback().photo("photo", new Photo(new byte[] {1}, "", "photo", ""),
                    this, device);
            assertEquals(1, events.photosShown.get());
        }

        @Override public void close() {
            for (MirrorSession session : sessions) session.close();
            receiver.close();
        }
    }

    private static final class Events implements MediaSink, PlaybackSink, ReceiverLog {
        final List<SessionInfo> opened = new CopyOnWriteArrayList<>();
        final List<SessionInfo> closed = new CopyOnWriteArrayList<>();
        final List<String> log = new CopyOnWriteArrayList<>();
        final AtomicInteger photosShown = new AtomicInteger();
        final AtomicInteger photosCleared = new AtomicInteger();
        final AtomicInteger videosStarted = new AtomicInteger();
        final AtomicInteger videosStopped = new AtomicInteger();
        boolean retainsCoveredSession;

        int mediaStops() { return photosCleared.get() + videosStopped.get(); }

        @Override public void onSessionOpened(SessionInfo session) { opened.add(session); }
        @Override public void onSessionClosed(SessionInfo session) { closed.add(session); }
        @Override public boolean onSessionCovered(SessionInfo session, boolean withSound,
                long cover) { return retainsCoveredSession; }
        @Override public void onVideoFormat(VideoFormat format) {}
        @Override public void onVideoFrame(VideoFrame frame) {}
        @Override public void onVideoClosed() {}
        @Override public void onAudioFormat(AudioFormat format) {}
        @Override public void onAudioFrame(AudioFrame frame) {}
        @Override public void onAudioFlush() {}
        @Override public void onAudioClosed() {}
        @Override public void onVolume(double decibels) {}
        @Override public void onPlay(PlaybackRequest request, PlaybackListener listener) {
            videosStarted.incrementAndGet();
        }
        @Override public void onSeek(double positionSeconds) {}
        @Override public void onRate(double rate) {}
        @Override public void onMuted(boolean muted) {}
        @Override public void onStop() { videosStopped.incrementAndGet(); }
        @Override public PlaybackState playbackState() { return PlaybackState.NOT_READY; }
        @Override public void info(String message) { log.add(message); }
        @Override public void warn(String message, Throwable cause) { log.add(message); }
        @Override public void onPhoto(Photo photo) { photosShown.incrementAndGet(); }
        @Override public void onPhotoCleared() { photosCleared.incrementAndGet(); }
    }
}
