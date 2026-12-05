package tv.mooncast.receiver.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;

public final class ArtworkBlurCacheTest {
    @Test public void aScreenAndCardShareTheOneBlurForAnUnchangedCover() {
        ArtworkBlurCache<Object, Object> cache = new ArtworkBlurCache<>();
        Object cover = new Object(), blur = new Object();
        AtomicInteger count = new AtomicInteger();
        for (int i = 0; i < 12; i++) {
            assertSame(blur, cache.prepare(cover, 4, () -> {
                count.incrementAndGet();
                return blur;
            }));
        }
        assertEquals(1, count.get());
        Object changed = new Object();
        assertSame(changed, cache.prepare(cover, 5, () -> changed));
    }

    @Test public void onlyTheTwoMostRecentlyUsedCoversAreKept() {
        ArtworkBlurCache<Object, Object> cache = new ArtworkBlurCache<>();
        Object first = new Object(), second = new Object(), third = new Object();
        Object firstBlur = new Object(), secondBlur = new Object();
        cache.prepare(first, 1, () -> firstBlur);
        cache.prepare(second, 1, () -> secondBlur);
        assertSame(firstBlur, cache.prepare(first, 1, Object::new));
        cache.prepare(third, 1, Object::new);
        assertSame(firstBlur, cache.prepare(first, 1, Object::new));
        Object secondAgain = new Object();
        assertSame(secondAgain, cache.prepare(second, 1, () -> secondAgain));
    }

    @Test public void theKeyIsTheImageIdentityAndRevisionNotEquality() {
        ArtworkBlurCache<String, Object> cache = new ArtworkBlurCache<>();
        String first = new String("cover"), second = new String("cover");
        Object one = new Object(), two = new Object();
        assertSame(one, cache.prepare(first, 1, () -> one));
        assertSame(two, cache.prepare(second, 1, () -> two));
    }

    @Test public void theWordLayoutAlsoIdentifiesThePreparedBackdrop() {
        ArtworkBlurCache<Object, Object> cache = new ArtworkBlurCache<>();
        Object cover = new Object(), normal = new Object(), raised = new Object();
        int low = Float.floatToIntBits(.52f), high = Float.floatToIntBits(.43f);
        assertSame(normal, cache.prepare(cover, 1, low, () -> normal));
        assertSame(raised, cache.prepare(cover, 1, high, () -> raised));
        assertSame(normal, cache.prepare(cover, 1, low, Object::new));
        assertSame(raised, cache.prepare(cover, 1, high, Object::new));
    }

    @Test public void anUnreadableCoverDoesNotRetryOnEveryProgressTick() {
        ArtworkBlurCache<Object, Object> cache = new ArtworkBlurCache<>();
        AtomicInteger count = new AtomicInteger();
        Object cover = new Object();
        for (int i = 0; i < 10; i++) {
            assertNull(cache.prepare(cover, 1, () -> { count.incrementAndGet(); return null; }));
        }
        assertEquals(1, count.get());
    }

    @Test public void simultaneousConsumersNeverAllocateTwoPreparationBuffers() throws Exception {
        ArtworkBlurCache<Object, Object> cache = new ArtworkBlurCache<>();
        CountDownLatch preparing = new CountDownLatch(1), finish = new CountDownLatch(1);
        AtomicReference<Throwable> failed = new AtomicReference<>();
        AtomicInteger preparations = new AtomicInteger();
        Object cover = new Object(), blur = new Object();
        Runnable request = () -> {
            try {
                assertSame(blur, cache.prepare(cover, 1, () -> {
                    preparations.incrementAndGet();
                    preparing.countDown();
                    try { assertTrue(finish.await(5, TimeUnit.SECONDS)); }
                    catch (InterruptedException interrupted) {
                        throw new AssertionError(interrupted);
                    }
                    return blur;
                }));
            } catch (Throwable failure) { failed.set(failure); }
        };
        Thread screen = new Thread(request), card = new Thread(request);
        screen.start();
        assertTrue(preparing.await(5, TimeUnit.SECONDS));
        card.start();
        finish.countDown();
        screen.join(5000);
        card.join(5000);
        assertFalse(screen.isAlive());
        assertFalse(card.isAlive());
        assertNull(failed.get());
        assertEquals(1, preparations.get());
    }

    @Test public void memoryPressureDropsBothEntriesButDoesNotChangeAnImageStillInUse() {
        ArtworkBlurCache<Object, byte[]> cache = new ArtworkBlurCache<>();
        Object first = new Object(), second = new Object();
        byte[] shown = {1, 2, 3}, departing = {4, 5};
        cache.prepare(first, 1, () -> shown);
        cache.prepare(second, 1, () -> departing);

        assertEquals(5, cache.forget(image -> image.length));
        assertEquals(0, cache.forget(image -> image.length));
        assertEquals(1, shown[0]);
        assertEquals(4, departing[0]);
        byte[] newFirst = {6}, newSecond = {7};
        assertSame(newFirst, cache.prepare(first, 1, () -> newFirst));
        assertSame(newSecond, cache.prepare(second, 1, () -> newSecond));
    }

    @Test public void memoryReliefNeverWaitsForAWorkerAndItsResultDoesNotRefillTheCache()
            throws Exception {
        ArtworkBlurCache<Object, byte[]> cache = new ArtworkBlurCache<>();
        Object cover = new Object();
        CountDownLatch preparing = new CountDownLatch(1), finish = new CountDownLatch(1);
        CountDownLatch forgotten = new CountDownLatch(1);
        AtomicReference<byte[]> shown = new AtomicReference<>();
        Thread worker = new Thread(() -> shown.set(cache.prepare(cover, 1, () -> {
            preparing.countDown();
            try { assertTrue(finish.await(5, TimeUnit.SECONDS)); }
            catch (InterruptedException failure) { throw new AssertionError(failure); }
            return new byte[3];
        })));
        Thread relief = new Thread(() -> {
            cache.forget(image -> image.length);
            forgotten.countDown();
        });
        worker.start();
        try {
            assertTrue(preparing.await(5, TimeUnit.SECONDS));
            relief.start();
            assertTrue("The UI finishes relief while the worker is still blocked",
                    forgotten.await(1, TimeUnit.SECONDS));
            assertEquals(1, finish.getCount());
        } finally {
            finish.countDown();
            worker.join(5000);
            relief.join(5000);
        }
        assertEquals(3, shown.get().length);
        assertEquals("An in-flight result is usable, but not retained after relief", 0,
                cache.forget(image -> image.length));
        byte[] replacement = {4};
        assertSame(replacement, cache.prepare(cover, 1, () -> replacement));
    }

    @Test public void androidBoundsTheCopyAndNeverRecyclesASharedResult() throws Exception {
        Path directory = Paths.get("src/main/java/tv/mooncast/receiver/music");
        String cache = source(directory.resolve("ArtworkBlurCache.java"));
        assertTrue(cache.contains("private final WeakReference<K> source;"));
        assertFalse(cache.contains("private final K source;"));
        String android = source(directory.resolve("ArtworkBlurBitmap.java"));
        assertTrue(android.contains(
                "ArtworkBlur.dimensions(source.getWidth(), source.getHeight())"));
        assertTrue(android.contains(
                "Bitmap.createBitmap(size[0], size[1], Bitmap.Config.ARGB_8888)"));
        assertTrue(android.contains("ArtworkBlur.blur(pixels, size[0], size[1]);"));
        assertTrue(android.contains(
                "CACHE.prepare(source, source.getGenerationId(), Float.floatToIntBits(titleTop),"));
        assertFalse(android.contains("source.recycle()"));
        assertEquals("Both preparation and cache allocation fail without stopping playback", 2,
                android.split("catch \\(RuntimeException \\| OutOfMemoryError", -1).length - 1);
        int failed = android.indexOf("catch (RuntimeException | OutOfMemoryError",
                android.indexOf("private static Bitmap make"));
        assertTrue("Only an unpublished, failed preparation is recycled",
                android.indexOf("copy.recycle()") > failed);
        assertEquals(1, android.split("copy.recycle\\(\\)", -1).length - 1);
    }

    private static String source(Path file) throws Exception {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }
}
