package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * The decoder of a format the screen stream left stops away from the thread that reads the
 * stream, which goes on with the decoder of the new format at once: on a television its
 * stop took 350 ms, where the pictures of the new format were due within 90 ms.
 */
public class RetiringDecodersTest {
    @Rule public final Timeout limit = Timeout.seconds(20);

    /** What the decoders did, and on which thread, in order. */
    private final List<String> did = Collections.synchronizedList(new ArrayList<>());
    private final RetiringDecoders retiring = new RetiringDecoders(ReceiverLog.NONE);

    @After public void close() {
        retiring.close();
    }

    /** A decoder whose stop lasts until the test lets it end. */
    private final class Slow implements RetiringDecoders.Leaving {
        final boolean moves;
        final CountDownLatch stopping = new CountDownLatch(1);
        final CountDownLatch mayEnd = new CountDownLatch(1);
        volatile Thread stoppedOn;

        Slow(boolean moves) {
            this.moves = moves;
        }

        @Override public boolean leave() {
            did.add("left the screen");
            return moves;
        }

        @Override public void stop() {
            stoppedOn = Thread.currentThread();
            stopping.countDown();
            try {
                mayEnd.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            }
            did.add("stopped");
        }
    }

    /** Runs {@code step} on a thread of its own, the one that reads the stream. */
    private static Thread onTheStream(Runnable step) {
        Thread reading = new Thread(step, "airplay-video");
        reading.start();
        return reading;
    }

    @Test public void theDecoderThatLeavesStopsAwayFromTheThreadThatReadsTheStream()
            throws InterruptedException {
        Slow old = new Slow(true);

        Thread reading = onTheStream(() -> retiring.retire(old, 0));
        reading.join(2_000);

        assertFalse("the stream is not held while the old decoder stops", reading.isAlive());
        assertTrue(old.stopping.await(5, TimeUnit.SECONDS));
        assertNotEquals(reading, old.stoppedOn);
        assertEquals("video-retiring", old.stoppedOn.getName());
        assertEquals(List.of("left the screen"), did);
        old.mayEnd.countDown();
    }

    /** One that cannot leave the screen holds it: it stops where it is, before anything else. */
    @Test public void aDecoderThatCannotLeaveTheScreenStopsWhereItIs() {
        Slow old = new Slow(false);
        old.mayEnd.countDown();

        retiring.retire(old, 0);

        assertSame(Thread.currentThread(), old.stoppedOn);
        assertEquals(List.of("left the screen", "stopped"), did);
    }

    /**
     * A device that cannot have two decoders at work: the decoder of the new format cannot
     * be made while the old one still stops, and is made once that one is gone.
     */
    @Test public void theNextDecoderIsMadeOnceTheOneThatStopsIsGoneWhenItCannotBeMadeBefore()
            throws InterruptedException {
        Slow old = new Slow(true);
        retiring.retire(old, 0);
        assertTrue(old.stopping.await(5, TimeUnit.SECONDS));
        AtomicReference<String> made = new AtomicReference<>();
        CountDownLatch refusedOnce = new CountDownLatch(1);

        Thread reading = onTheStream(() -> {
            try {
                made.set(retiring.make(() -> {
                    if (refusedOnce.getCount() > 0) {
                        refusedOnce.countDown();
                        did.add("not made");
                        throw new VideoPlaybackException("no decoder left", null);
                    }
                    did.add("made");
                    return "the decoder of the new format";
                }));
            } catch (VideoPlaybackException | InterruptedException unexpected) {
                made.set("failed: " + unexpected);
            }
        });
        assertTrue(refusedOnce.await(5, TimeUnit.SECONDS));
        reading.join(200);
        assertTrue("it waits for the old one", reading.isAlive());
        old.mayEnd.countDown();
        reading.join(5_000);

        assertEquals("the decoder of the new format", made.get());
        assertEquals(List.of("left the screen", "not made", "stopped", "made"), did);
    }

    /** With no decoder stopping, a decoder that cannot be made fails at once, as before. */
    @Test public void aDecoderThatCannotBeMadeWithNoneStoppingFailsAtOnce() {
        VideoPlaybackException refused = new VideoPlaybackException("no decoder", null);

        VideoPlaybackException thrown = assertThrows(VideoPlaybackException.class,
                () -> retiring.make(() -> {
                    did.add("not made");
                    throw refused;
                }));

        assertSame(refused, thrown);
        assertEquals(List.of("not made"), did);
    }

    @Test public void retriesWhenRetirementEndsBeforeTheCreationFailureIsCaught()
            throws Exception {
        Slow old = new Slow(true);
        retiring.retire(old, 0);
        assertTrue(old.stopping.await(5, TimeUnit.SECONDS));
        Future<?> stopping = lastStop();
        AtomicInteger attempts = new AtomicInteger();
        try {
            String made = retiring.make(() -> {
                if (attempts.incrementAndGet() == 1) {
                    assertFalse(stopping.isDone());
                    old.mayEnd.countDown();
                    awaitStop(stopping);
                    throw new VideoPlaybackException("no decoder left during creation", null);
                }
                return "new decoder";
            });
            assertEquals("new decoder", made);
            assertEquals(2, attempts.get());
        } finally {
            old.mayEnd.countDown();
        }
    }

    @Test public void aStopThatFinishedBeforeCreationDoesNotCauseARetry() throws Exception {
        Slow old = new Slow(true);
        old.mayEnd.countDown();
        retiring.retire(old, 0);
        awaitStop(lastStop());
        AtomicInteger attempts = new AtomicInteger();
        VideoPlaybackException refused = new VideoPlaybackException("bad format", null);
        assertSame(refused, assertThrows(VideoPlaybackException.class, () -> retiring.make(() -> {
            attempts.incrementAndGet();
            throw refused;
        })));
        assertEquals(1, attempts.get());
    }

    @Test public void closingFinishesPendingStopsAndStopsLaterDecodersOnTheCaller()
            throws Exception {
        Field field = RetiringDecoders.class.getDeclaredField("thread");
        field.setAccessible(true);
        ExecutorService worker = (ExecutorService) field.get(retiring);
        Slow old = new Slow(true);
        Slow later = new Slow(true);
        later.mayEnd.countDown();
        try {
            retiring.retire(old, 0);
            assertTrue(old.stopping.await(5, TimeUnit.SECONDS));
            Future<?> stopping = lastStop();

            retiring.close();
            assertFalse("closing lets an accepted stop finish", stopping.isDone());
            retiring.retire(later, 0);
            assertSame("after closing, a decoder stops on the caller",
                    Thread.currentThread(), later.stoppedOn);
            assertSame("no new stop was queued", stopping, lastStop());

            old.mayEnd.countDown();
            awaitStop(stopping);
            assertTrue("the retiring worker exits after its accepted stops finish",
                    worker.awaitTermination(5, TimeUnit.SECONDS));
        } finally {
            old.mayEnd.countDown();
            // Clean up even if close() failed to shut down the worker.
            worker.shutdownNow();
            assertTrue(worker.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    private Future<?> lastStop() throws ReflectiveOperationException {
        Field field = RetiringDecoders.class.getDeclaredField("lastStop");
        field.setAccessible(true);
        return (Future<?>) field.get(retiring);
    }

    private static void awaitStop(Future<?> stopping) {
        try {
            stopping.get(5, TimeUnit.SECONDS);
        } catch (Exception unexpected) {
            throw new AssertionError(unexpected);
        }
    }

    /**
     * The renderer: the decoder of the format the stream left goes to the stops once the
     * pictures it took are shown, off the screen, and the next is made through them; never
     * stopped where the stream is read, as it was.
     */
    @Test public void theRendererRetiresTheDecoderOfTheFormatTheStreamLeft() throws IOException {
        String renderer = new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/playback/VideoRenderer.java").toPath()),
                StandardCharsets.UTF_8).replaceAll("\\s+", " ");
        assertTrue(renderer.contains("if (decoder != null && !decoder.decodes(announced)) {"
                + " long since = System.nanoTime(); Decoder draining = decoder; draining.drain();"));
        assertTrue(renderer.contains(
                "retiring.retire(decoder, System.nanoTime() - since); decoder = null;"));
        assertFalse(renderer.contains("decoder.drain(); releaseDecoder();"));
        assertTrue(renderer.contains(
                "decoder = retiring.make(() -> new Decoder(format, screen.target()));"));
        assertTrue(renderer.contains("@Override public boolean leave() { released = true;"
                + " handler.removeCallbacks(wake); away = new ParkingSurface(); try {"
                + " codec.setOutputSurface(away.surface()); return true; }"));
        assertTrue(renderer.contains("@Override public void stop() { ScreenCodec.close(codec);"
                + " if (away != null) away.release(); }"));
    }
}
