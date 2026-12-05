package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * What senders may have the receiver hold follows the memory its runtime may take. With
 * fixed bounds, 64 MiB of bodies in flight and 48 MiB of photos kept ahead, beside the
 * photos the host shows and decodes, an application whose heap is 192 MiB was ended by
 * two connections that sent photos of 32 MiB after eight photos had been given ahead
 * (measured on the emulator).
 */
public final class HeldMemoryTest {
    private static final long MIB = 1024 * 1024;

    @Test public void theBodiesInFlightTakeAQuarterOfTheHeapAtTheMost() {
        assertEquals(48 * MIB, AirPlayReceiver.bodiesInFlightBytes(192 * MIB));
        assertEquals(64 * MIB, AirPlayReceiver.bodiesInFlightBytes(256 * MIB));
        assertEquals("never more than two of the largest", AirPlayReceiver.BODIES_IN_FLIGHT_BYTES,
                AirPlayReceiver.bodiesInFlightBytes(4096 * MIB));
    }

    @Test public void thePhotosKeptAheadTakeAnEighthOfTheHeapAtTheMost() {
        assertEquals(24 * MIB, PhotoCache.maxBytes(192 * MIB));
        assertEquals(PhotoCache.MAX_BYTES, PhotoCache.maxBytes(384 * MIB));
        assertEquals(PhotoCache.MAX_BYTES, PhotoCache.maxBytes(4096 * MIB));

        // Eight photos of 6 MiB given ahead, as in the trial: four are kept.
        PhotoCache cache = new PhotoCache(PhotoCache.maxBytes(192 * MIB));
        for (int i = 0; i < 8; i++) {
            cache.put(new Photo(new byte[(int) (6 * MIB)], "", "key-" + i, ""));
        }
        assertEquals(4, cache.size());
        assertTrue(cache.get("key-3") == null && cache.get("key-4") != null);
        // And one that is larger than all the cache may hold is not kept.
        cache.put(new Photo(new byte[(int) (24 * MIB) + 1], "", "large", ""));
        assertEquals(null, cache.get("large"));
        assertEquals(4, cache.size());
    }

    /**
     * A host whose system runs short of memory has the photos kept ahead let go. What is
     * kept afterwards is counted from nothing: a cache that still counted the bytes it let
     * go would keep less and less, then nothing.
     */
    @Test public void thePhotosKeptAheadAreAllLetGoAndTheirRoomIsFreeAgain() {
        PhotoCache cache = new PhotoCache(24 * MIB);
        for (int i = 0; i < 4; i++) {
            cache.put(new Photo(new byte[(int) (6 * MIB)], "", "key-" + i, ""));
        }
        assertEquals(24 * MIB, cache.clear());
        assertEquals(0, cache.size());
        assertEquals(null, cache.get("key-3"));
        assertEquals("nothing is left to let go", 0, cache.clear());

        for (int i = 4; i < 8; i++) {
            cache.put(new Photo(new byte[(int) (6 * MIB)], "", "key-" + i, ""));
        }
        assertEquals(4, cache.size());
        assertTrue(cache.get("key-4") != null && cache.get("key-7") != null);
    }
}
