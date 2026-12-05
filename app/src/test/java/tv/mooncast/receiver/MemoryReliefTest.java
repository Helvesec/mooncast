package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.ComponentCallbacks2;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;
import org.junit.Test;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.music.ArtworkBlurBitmap;

/** The levels Android 14 stopped telling are still told by the Android this app starts at. */
@SuppressWarnings("deprecation")
public class MemoryReliefTest {
    private static final class NotingLog implements ReceiverLog {
        final List<String> lines = new ArrayList<>();

        @Override public void info(String message) { lines.add(message); }

        @Override public void warn(String message, Throwable cause) { lines.add(message); }
    }

    private final NotingLog log = new NotingLog();
    private long photos;
    private long cover;
    private int collections;
    private final MemoryRelief relief = new MemoryRelief(() -> collections++, log)
            .with("photos kept ahead", () -> {
                long were = photos;
                photos = 0;
                return were;
            })
            .with("the cover no screen shows", () -> {
                long was = cover;
                cover = 0;
                return was;
            });

    /** What "am send-trim-memory tv.mooncast.receiver RUNNING_CRITICAL" tells the app. */
    @Test public void aShortageLetsGoOfWhatIsKeptAndSaysSoWithItsLevel() {
        photos = 12_582_912;
        cover = 1_679_616;
        relief.onTrim(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL);
        assertEquals(0, photos + cover);
        assertEquals(Arrays.asList("Memory runs short (RUNNING_CRITICAL, level 15): let go of"
                + " 12582912 bytes of photos kept ahead, 1679616 bytes of the cover no screen"
                + " shows"), log.lines);
        assertEquals("the runtime is asked for the bytes at once", 1, collections);
    }

    @Test public void onlyWhatHeldSomethingIsNamed() {
        cover = 1_679_616;
        relief.onTrim(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL);
        assertEquals(Arrays.asList("Memory runs short (RUNNING_CRITICAL, level 15): let go of"
                + " 1679616 bytes of the cover no screen shows"), log.lines);
    }

    @Test public void runningModerateAndLowReleaseAllUnusedData() {
        for (int level : new int[] {ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE,
                ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW}) {
            photos = 638_720;
            cover = 86_741;
            relief.onTrim(level);
            assertEquals(0, photos);
            assertEquals("comparison data is expendable at every shortage", 0, cover);
        }
        assertEquals(2, collections);
    }

    @Test public void criticalAndBackgroundPressureCanDiscardUnseenSessionCover() {
        for (int level : new int[] {ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL,
                ComponentCallbacks2.TRIM_MEMORY_BACKGROUND,
                ComponentCallbacks2.TRIM_MEMORY_MODERATE,
                ComponentCallbacks2.TRIM_MEMORY_COMPLETE}) {
            cover = 86_741;
            relief.onTrim(level);
            assertEquals(0, cover);
        }
        cover = 86_741;
        relief.onLowMemory();
        assertEquals(0, cover);
    }

    @Test public void aShortageThatFindsNothingKeptSaysSoAndCollectsNothing() {
        relief.onTrim(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE);
        assertEquals(Arrays.asList("Memory runs short (RUNNING_MODERATE, level 5): nothing was"
                + " kept that could be let go"), log.lines);
        assertEquals(0, collections);
    }

    @Test public void aDeviceThatIsLowAsAWholeIsAShortageWithoutALevel() {
        photos = 4096;
        relief.onLowMemory();
        assertEquals(0, photos);
        assertEquals(Arrays.asList("Memory runs short (the whole device is low): let go of"
                + " 4096 bytes of photos kept ahead"), log.lines);
        assertEquals(1, collections);
    }

    /** Told each time a screen of the app closes: no word about memory, and no line. */
    @Test public void anAppThatIsOnlyNoLongerSeenKeepsWhatItHas() {
        photos = 4096;
        relief.onTrim(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN);
        assertEquals(4096, photos);
        assertEquals(0, log.lines.size());
        assertEquals(0, collections);
    }

    @Test public void theProductionBlurCacheIsClearedOnShortageButNotWhenOnlyHidden()
            throws Exception {
        Field owner = ArtworkBlurBitmap.class.getDeclaredField("CACHE");
        owner.setAccessible(true);
        Object cache = owner.get(null);
        Method prepare = cache.getClass().getDeclaredMethod("prepare", Object.class,
                int.class, Supplier.class);
        prepare.setAccessible(true);
        Field latest = cache.getClass().getDeclaredField("latest");
        latest.setAccessible(true);
        Field previous = cache.getClass().getDeclaredField("previous");
        previous.setAccessible(true);
        // Null prepared results are cached too; no Android Bitmap construction is needed.
        prepare.invoke(cache, new Object(), 1, (Supplier<Object>) () -> null);
        prepare.invoke(cache, new Object(), 1, (Supplier<Object>) () -> null);
        relief.onTrim(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN);
        assertNotNull(latest.get(cache));
        assertNotNull(previous.get(cache));

        relief.onTrim(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE);
        assertNull(latest.get(cache));
        assertNull(previous.get(cache));
    }

    @Test public void everyOtherLevelIsAShortage() {
        for (int level : new int[] {ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE,
                ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW,
                ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL,
                ComponentCallbacks2.TRIM_MEMORY_BACKGROUND,
                ComponentCallbacks2.TRIM_MEMORY_MODERATE,
                ComponentCallbacks2.TRIM_MEMORY_COMPLETE, 17}) {
            assertTrue("level " + level, MemoryRelief.shortage(level));
        }
        assertFalse(MemoryRelief.shortage(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN));
        assertEquals("BACKGROUND", MemoryRelief.nameOf(40));
        assertEquals("MODERATE", MemoryRelief.nameOf(60));
        assertEquals("COMPLETE", MemoryRelief.nameOf(80));
        // A level a later Android may add is still answered, and told by its number.
        photos = 1;
        relief.onTrim(17);
        assertEquals(Arrays.asList("Memory runs short (a level without a name, level 17): let"
                + " go of 1 bytes of photos kept ahead"), log.lines);
    }
}
