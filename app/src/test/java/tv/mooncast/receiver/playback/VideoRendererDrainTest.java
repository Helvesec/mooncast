package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.media.MediaCodec;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.VideoFormat;

/** Exercises the real drain and lock; native codec cleanup is represented by its Java state. */
public class VideoRendererDrainTest {
    @Rule public final Timeout timeout = Timeout.seconds(20);

    @Test public void aStreamClosedDuringDrainStaysClosed() throws Exception {
        exercise(false, false);
    }

    @Test public void aCodecFailureDuringDrainDoesNotPublishTheNextFormat() throws Exception {
        exercise(true, false);
    }

    @Test public void aReplacementDuringDrainBelongsToTheNewStream() throws Exception {
        exercise(false, true);
    }

    private void exercise(boolean failure, boolean replaced) throws Exception {
        Fixture fixture = new Fixture();
        AtomicReference<Throwable> fromFormat = new AtomicReference<>();
        Thread stream = new Thread(() -> {
            try {
                fixture.renderer.onFormat(fixture.next);
            } catch (Throwable error) {
                fromFormat.set(error);
            }
        }, "airplay-video-test");
        Object replacement = replaced ? allocate(fixture.callback.getClass()) : null;
        try {
            stream.start();
            assertTrue("real drain reaches its wait", fixture.inDrain.await(5, TimeUnit.SECONDS));
            fixture.lock.lock();
            try {
                // releaseDecoder clears this field after native stop/release. Only that
                // native boundary is omitted; the real close/error and drain methods run.
                set(fixture.renderer, "decoder", null);
                if (failure) fixture.callback.onError(null, null);
                else fixture.renderer.onClosed();
                set(fixture.callback, "released", true);
                if (replaced) {
                    set(fixture.renderer, "decoder", replacement);
                    set(fixture.renderer, "format", fixture.old);
                    set(fixture.renderer, "streaming", true);
                }
            } finally {
                fixture.lock.unlock();
            }
            stream.join(5_000);
            assertFalse("format callback ended", stream.isAlive());
            assertNull("format callback must not retire a decoder lost during drain", fromFormat.get());
            assertSame(replacement, get(fixture.renderer, "decoder"));
            assertSame(failure || replaced ? fixture.old : null, get(fixture.renderer, "format"));
            assertEquals(failure || replaced, get(fixture.renderer, "streaming"));
            assertEquals(failure, get(fixture.renderer, "failed"));
            assertEquals(failure ? 1 : 0, fixture.failures.size());
            assertEquals("the abandoned format is not announced", 0, fixture.sizes.size());
            assertFalse(fixture.lock.isLocked());
        } finally {
            if (stream.isAlive()) {
                stream.interrupt();
                stream.join(5_000);
            }
            fixture.retiring.close();
        }
    }

    private static final class Fixture {
        final ReentrantLock lock = new ReentrantLock();
        final CountDownLatch inDrain = new CountDownLatch(1);
        final List<VideoPlaybackException> failures = new ArrayList<>();
        final RetiringDecoders retiring = new RetiringDecoders(ReceiverLog.NONE);
        final VideoRenderer renderer;
        final MediaCodec.Callback callback;
        final VideoFormat old;
        final VideoFormat next;
        final List<String> sizes = new ArrayList<>();

        Fixture() throws Exception {
            renderer = (VideoRenderer) allocate(VideoRenderer.class);
            old = format(1);
            next = format(2);
            set(renderer, "lock", lock);
            set(renderer, "changed", new SignallingCondition(lock.newCondition(), inDrain));
            set(renderer, "stats", new PlaybackStats(false));
            set(renderer, "delayRules", new PictureDelayRules(new PlaybackDelay(), 0, ReceiverLog.NONE));
            set(renderer, "retiring", retiring);
            set(renderer, "log", ReceiverLog.NONE);
            set(renderer, "format", old);
            set(renderer, "streaming", true);
            set(renderer, "host", new VideoRenderer.Host() {
                @Override public void onPictureSize(int width, int height) { sizes.add(width + "x" + height); }
                @Override public void onVideoFailure(VideoPlaybackException failure) { failures.add(failure); }
            });
            Class<?> decoder = Class.forName(VideoRenderer.class.getName() + "$Decoder");
            callback = (MediaCodec.Callback) allocate(decoder);
            set(callback, "this$0", renderer);
            set(callback, "configuredFor", old);
            for (String queue : new String[]{"waiting", "freeInputs", "inDecoder", "decoded", "handedToDisplay"}) {
                set(callback, queue, new ArrayDeque<>());
            }
            set(renderer, "decoder", callback);
        }
    }

    /** Observe the actual await without changing its locking or wakeup semantics. */
    private static final class SignallingCondition implements Condition {
        private final Condition delegate;
        private final CountDownLatch entering;
        SignallingCondition(Condition delegate, CountDownLatch entering) {
            this.delegate = delegate;
            this.entering = entering;
        }
        public long awaitNanos(long nanos) throws InterruptedException {
            entering.countDown();
            return delegate.awaitNanos(nanos);
        }
        public void await() throws InterruptedException { delegate.await(); }
        public void awaitUninterruptibly() { delegate.awaitUninterruptibly(); }
        public boolean await(long time, TimeUnit unit) throws InterruptedException { return delegate.await(time, unit); }
        public boolean awaitUntil(Date deadline) throws InterruptedException { return delegate.awaitUntil(deadline); }
        public void signal() { delegate.signal(); }
        public void signalAll() { delegate.signalAll(); }
    }

    private static VideoFormat format(int id) throws Exception {
        Constructor<VideoFormat> constructor = VideoFormat.class.getDeclaredConstructor(
                byte[].class, byte[].class, int.class, int.class);
        constructor.setAccessible(true);
        return constructor.newInstance(new byte[]{(byte) id}, new byte[]{1}, 640, 480);
    }

    private static Object allocate(Class<?> type) throws Exception {
        Class<?> memoryType = Class.forName("sun.misc.Unsafe");
        Field singleton = memoryType.getDeclaredField("theUnsafe");
        singleton.setAccessible(true);
        return memoryType.getMethod("allocateInstance", Class.class).invoke(singleton.get(null), type);
    }

    private static void set(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static Object get(Object target, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }
}
