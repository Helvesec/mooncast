package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.ComponentCallbacks2;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.TrackInfo;

/** The comparison copy is expendable, even after the weak decoded image has gone. */
public final class TrackArtworkMemoryTest {
    @Test public void memoryReliefRetainsTheIdentityOfTheImageStillShown() throws Exception {
        int[] decoded = {0};
        TrackArtwork<Object> cache = new TrackArtwork<>(image -> {
            decoded[0]++;
            return new Object();
        });
        byte[] jpeg = {1, 2, 3, 4};
        Object shown = cache.read(jpeg);
        assertEquals(4, cache.forget());
        assertNull(field(entry(cache), "encoded"));
        assertEquals("only a strong digest remains", 32,
                ((byte[]) field(entry(cache), "digest")).length);
        assertSame(shown, cache.read(jpeg.clone()));
        assertEquals("identical bytes are compared before decoding", 1, decoded[0]);
        assertEquals(0, cache.forget());
        assertSame(shown, cache.read(jpeg.clone()));
        assertNotSame("another JPEG still decodes", shown, cache.read(new byte[] {1, 2, 3, 5}));
        assertEquals(2, decoded[0]);
    }

    @Test public void aNewSessionCannotReuseTheTrimmedIdentityOfItsPredecessor() throws Exception {
        int[] decoded = {0};
        TrackArtwork<Object> cache = new TrackArtwork<>(image -> {
            decoded[0]++;
            return new Object();
        });
        byte[] jpeg = {1, 2, 3};
        Object old = cache.read(jpeg);
        cache.forget();
        assertSame(old, cache.read(jpeg));
        cache.clear();
        assertNull(field(entry(cache), "digest"));
        assertNull(((WeakReference<?>) field(entry(cache), "decoded")).get());
        assertNotSame(old, cache.read(jpeg));
        assertEquals("the next session decodes its own copy", 2, decoded[0]);
    }

    @Test public void memoryReliefDropsTheLargestComparisonCopyAfterItsImageWasCollected()
            throws Exception {
        TrackArtwork<Object> cache = new TrackArtwork<>(image -> new Object());
        byte[] image = new byte[TrackInfo.MAX_ARTWORK_BYTES];
        Object first = cache.read(image);
        Object entry = entry(cache);
        assertEquals(image.length, ((byte[]) field(entry, "encoded")).length);
        assertNotSame(image, field(entry, "encoded"));
        ((WeakReference<?>) field(entry, "decoded")).clear();
        int[] collected = {0};
        MemoryRelief relief = new MemoryRelief(() -> collected[0]++, ReceiverLog.NONE)
                .with("comparison bytes", cache::forget);

        relief.onTrim(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN);
        assertSame(entry, entry(cache));
        relief.onLowMemory();
        assertNull(field(entry(cache), "encoded"));
        assertEquals(1, collected[0]);
        assertEquals(0, cache.forget());
        assertNotSame(first, cache.read(image));
    }

    @Test public void trimmingDuringADecodeKeepsOnlyItsWeakIdentityWithoutWaiting()
            throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);
        int[] decoded = {0};
        TrackArtwork<Object> cache = new TrackArtwork<>(image -> {
            decoded[0]++;
            started.countDown();
            try { assertTrue(finish.await(5, TimeUnit.SECONDS)); }
            catch (InterruptedException interrupted) { throw new AssertionError(interrupted); }
            return new Object();
        });
        FutureTask<Object> decoding = new FutureTask<>(() -> cache.read(new byte[] {1}));
        Thread worker = new Thread(decoding, "cover-decode-test");
        worker.start();
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS));
            FutureTask<Long> trimming = new FutureTask<>(cache::forget);
            Thread main = new Thread(trimming, "cover-trim-test");
            main.start();
            try { assertEquals(Long.valueOf(0), trimming.get(1, TimeUnit.SECONDS)); }
            finally { finish.countDown(); main.join(5_000); }
            Object shown = decoding.get(5, TimeUnit.SECONDS);
            assertNull("a decode already in flight cannot refill a trimmed cache",
                    field(entry(cache), "encoded"));
            assertSame("the repeated JPEG keeps the already shown pixels", shown,
                    cache.read(new byte[] {1}));
            assertEquals(1, decoded[0]);
            assertEquals(32, ((byte[]) field(entry(cache), "digest")).length);
        } finally {
            finish.countDown();
            worker.join(5_000);
        }
    }

    @Test public void aSessionEndingDuringTheDecodeDiscardsEvenItsTrimmedIdentity()
            throws Exception {
        for (boolean trimAfterClear : new boolean[] {false, true}) {
            @SuppressWarnings("unchecked")
            TrackArtwork<Object>[] holder = new TrackArtwork[1];
            int[] decoded = {0};
            holder[0] = new TrackArtwork<>(image -> {
                if (++decoded[0] == 1) {
                    holder[0].forget();
                    holder[0].clear();
                    if (trimAfterClear) holder[0].forget();
                }
                return new Object();
            });
            Object ended = holder[0].read(new byte[] {1});
            assertNull(field(entry(holder[0]), "encoded"));
            assertNull(field(entry(holder[0]), "digest"));
            assertNull(((WeakReference<?>) field(entry(holder[0]), "decoded")).get());
            assertNotSame(ended, holder[0].read(new byte[] {1}));
            assertEquals(2, decoded[0]);
        }
    }

    @Test public void aTrimDuringTheNextDecodeReplacesThePreviousCoversWeakIdentity()
            throws Exception {
        @SuppressWarnings("unchecked")
        TrackArtwork<Object>[] holder = new TrackArtwork[1];
        int[] decoded = {0};
        holder[0] = new TrackArtwork<>(image -> {
            if (++decoded[0] == 2) holder[0].forget();
            return new Object();
        });
        Object previous = holder[0].read(new byte[] {9, 9, 9});
        byte[] jpeg = {1, 2, 3, 4};
        Object shown = holder[0].read(jpeg);
        assertNotSame(previous, shown);
        assertNull(field(entry(holder[0]), "encoded"));
        assertSame(shown, holder[0].read(jpeg.clone()));
        assertEquals("the still-owned predecessor must not displace the new identity", 2,
                decoded[0]);
    }

    @Test public void theServiceRelievesBothDecodedAndEncodedCoverData() throws Exception {
        String service = new String(Files.readAllBytes(Path.of(
                "src/main/java/tv/mooncast/receiver/ReceiverService.java")), StandardCharsets.UTF_8);
        assertTrue(service.contains(".with(\"unused cover data\", desk::forgetUnseenCover)"));
        String desk = new String(Files.readAllBytes(Path.of(
                "src/main/java/tv/mooncast/receiver/SessionDesk.java")), StandardCharsets.UTF_8);
        int at = desk.indexOf("long forgetUnseenCover()");
        String method = desk.substring(at, desk.indexOf("\n    }", at));
        assertTrue(method.contains("covers.forget()"));
        assertTrue(method.contains("music.forgetUnseenArtwork()"));
    }

    private static Object entry(Object cache) throws Exception {
        return ((AtomicReference<?>) field(cache, "current")).get();
    }

    private static Object field(Object owner, String name) throws Exception {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }
}
