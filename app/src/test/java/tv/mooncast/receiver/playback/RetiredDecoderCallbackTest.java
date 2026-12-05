package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.media.MediaCodec;
import android.view.Surface;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import org.junit.Test;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderClock;

/** Exercises the real callback gate without constructing a native Android codec. */
public class RetiredDecoderCallbackTest {
    @Test public void anErrorFromARetiredDecoderCannotFailTheStream() throws Exception {
        Fixture retired = new Fixture(true);
        retired.callback.onError(null, null);
        assertTrue(retired.failures.isEmpty());
        assertFalse(retired.failed());
        assertFalse(retired.lock.isLocked());
    }

    @Test public void anErrorFromTheActiveDecoderStillFailsTheStream() throws Exception {
        Fixture active = new Fixture(false);
        active.callback.onError(null, null);
        assertEquals(1, active.failures.size());
        assertEquals("The video decoder stopped", active.failures.get(0).getMessage());
        assertTrue(active.failed());
        assertFalse(active.lock.isLocked());
    }

    @Test public void aFailureKeepsItsSessionWhenAnotherOpensBeforeNotification() throws Exception {
        NotificationLock lock = new NotificationLock();
        Fixture fixture = new Fixture(false, lock);
        SenderClock first = new SenderClock();
        SenderClock second = new SenderClock();
        fixture.renderer.onSessionOpened(first);
        AtomicReference<Throwable> callbackProblem = new AtomicReference<>();
        Thread callback = new Thread(() -> {
            try {
                fixture.callback.onError(null, null);
            } catch (Throwable problem) {
                callbackProblem.set(problem);
            }
        }, "video-failure-test");
        lock.delayed = callback;
        try {
            callback.start();
            assertTrue("the failure releases the renderer lock before notification",
                    lock.unlocked.await(5, TimeUnit.SECONDS));
            assertTrue(fixture.failed());
            assertTrue(fixture.failures.isEmpty());
            fixture.renderer.onSessionClosed();
            fixture.renderer.onSessionOpened(second);
            assertFalse("the new session has not failed", fixture.failed());
            lock.proceed.countDown();
            callback.join(5_000);
            assertFalse("the delayed notification ended", callback.isAlive());
            assertNull(callbackProblem.get());
            assertEquals(1, fixture.failures.size());
            assertSame(first, fixture.failures.get(0).sessionClock());
            assertEquals("The video decoder stopped", fixture.failures.get(0).getMessage());
            assertFalse("notification cannot fail the replacement", fixture.failed());
        } finally {
            lock.proceed.countDown();
            if (callback.isAlive()) {
                callback.interrupt();
                callback.join(5_000);
            }
        }
    }

    @Test public void bindingAnExplainedFailurePreservesItsMessageAndCause() {
        SenderClock clock = new SenderClock();
        Throwable cause = new IllegalStateException("codec stopped");
        VideoPlaybackException original = new VideoPlaybackException("screen unavailable", cause);
        VideoPlaybackException bound = VideoPlaybackException.forSession(original, clock);
        assertSame(clock, bound.sessionClock());
        assertEquals(original.getMessage(), bound.getMessage());
        assertSame(cause, bound.getCause());
        assertNull("binding does not mutate the original failure", original.sessionClock());
    }

    @Test public void bindingAnUnexpectedFailurePreservesItAsTheCause() {
        SenderClock clock = new SenderClock();
        Throwable cause = new IllegalStateException("codec stopped");
        VideoPlaybackException bound = VideoPlaybackException.forSession(cause, clock);
        assertSame(clock, bound.sessionClock());
        assertEquals("The video decoder failed", bound.getMessage());
        assertSame(cause, bound.getCause());
    }

    private static final class Fixture {
        final List<VideoPlaybackException> failures = new ArrayList<>();
        final ReentrantLock lock;
        final VideoRenderer renderer;
        final MediaCodec.Callback callback;

        Fixture(boolean released) throws Exception {
            this(released, new ReentrantLock());
        }

        Fixture(boolean released, ReentrantLock lock) throws Exception {
            this.lock = lock;
            Class<?> memoryType = Class.forName("sun.misc.Unsafe");
            Field singleton = memoryType.getDeclaredField("theUnsafe");
            singleton.setAccessible(true);
            Object memory = singleton.get(null);
            // Only the Java callback path is exercised. No Surface, Handler or codec is made.
            renderer = (VideoRenderer) memoryType.getMethod("allocateInstance", Class.class)
                    .invoke(memory, VideoRenderer.class);
            set(renderer, "lock", lock);
            set(renderer, "changed", lock.newCondition());
            set(renderer, "delayRules",
                    new PictureDelayRules(new PlaybackDelay(), 0, ReceiverLog.NONE));
            set(renderer, "screen", new PictureScreen<>(new PictureScreen.Parking<Surface>() {
                @Override public Surface surface() { return null; }
                @Override public void release() {}
            }, 0));
            set(renderer, "host", new VideoRenderer.Host() {
                @Override public void onPictureSize(int width, int height) {}
                @Override public void onVideoFailure(VideoPlaybackException failure) {
                    failures.add(failure);
                }
            });
            Class<?> decoder = Class.forName(VideoRenderer.class.getName() + "$Decoder");
            callback = (MediaCodec.Callback) memoryType.getMethod("allocateInstance", Class.class)
                    .invoke(memory, decoder);
            set(callback, "this$0", renderer);
            set(callback, "released", released);
        }

        boolean failed() throws Exception {
            Field field = VideoRenderer.class.getDeclaredField("failed");
            field.setAccessible(true);
            return field.getBoolean(renderer);
        }
    }

    /** Stops the callback only after the real lock is free, before it notifies its host. */
    private static final class NotificationLock extends ReentrantLock {
        final CountDownLatch unlocked = new CountDownLatch(1);
        final CountDownLatch proceed = new CountDownLatch(1);
        volatile Thread delayed;

        @Override public void unlock() {
            super.unlock();
            if (Thread.currentThread() != delayed || isHeldByCurrentThread()) return;
            unlocked.countDown();
            try {
                assertTrue("the replacement session opened", proceed.await(5, TimeUnit.SECONDS));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError(interrupted);
            }
        }
    }

    private static void set(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
}
