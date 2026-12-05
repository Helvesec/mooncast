package tv.mooncast.receiver.airplay;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Photos a sender gave ahead of showing them, by the key it will name them with: it sends
 * the neighbours of the photo on screen so that a swipe shows the next at once. Only the
 * latest few are kept, within an amount of memory that is an eighth of what the runtime
 * may take at the most; a sender that asks for one that is gone is told so and sends it
 * again. That is also what lets a host that runs short of memory have them all let go.
 */
final class PhotoCache {
    static final int MAX_PHOTOS = 8;
    static final long MAX_BYTES = 48L * 1024 * 1024;

    private final LinkedHashMap<String, Photo> photos = new LinkedHashMap<>();
    private final long maxBytes;
    private long bytes;

    PhotoCache() {
        this(maxBytes(Runtime.getRuntime().maxMemory()));
    }

    /** A cache that keeps {@code maxBytes} of photos at the most. */
    PhotoCache(long maxBytes) {
        this.maxBytes = maxBytes;
    }

    /** {@link #MAX_BYTES} for a runtime that may take {@code maxMemory} bytes. */
    static long maxBytes(long maxMemory) {
        return Math.min(MAX_BYTES, maxMemory / 8);
    }

    synchronized void put(Photo photo) {
        if (photo.assetKey.isEmpty() || photo.data.length > maxBytes) return;
        Photo replaced = photos.remove(photo.assetKey);
        if (replaced != null) bytes -= replaced.data.length;
        photos.put(photo.assetKey, photo);
        bytes += photo.data.length;
        Iterator<Map.Entry<String, Photo>> oldest = photos.entrySet().iterator();
        while (photos.size() > MAX_PHOTOS || bytes > maxBytes) {
            bytes -= oldest.next().getValue().data.length;
            oldest.remove();
        }
    }

    synchronized Photo get(String assetKey) { return photos.get(assetKey); }

    synchronized int size() { return photos.size(); }

    /** Lets go of every photo kept; returns how many bytes they were. */
    synchronized long clear() {
        long freed = bytes;
        photos.clear();
        bytes = 0;
        return freed;
    }
}
