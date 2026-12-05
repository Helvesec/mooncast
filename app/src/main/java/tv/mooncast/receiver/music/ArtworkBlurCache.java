package tv.mooncast.receiver.music;

import java.lang.ref.WeakReference;
import java.util.function.Supplier;
import java.util.function.ToLongFunction;

/** Two prepared covers shared by the music screen, without retaining their source images. */
final class ArtworkBlurCache<K, V> {
    private final Object preparation = new Object();
    private long generation;
    private Entry<K, V> latest;
    private Entry<K, V> previous;

    /** Serial preparation bounds temporary buffers, without holding up memory relief. */
    V prepare(K source, int revision, Supplier<V> create) {
        return prepare(source, revision, 0, create);
    }

    V prepare(K source, int revision, int presentation, Supplier<V> create) {
        synchronized (preparation) {
            long ticket;
            synchronized (this) {
                if (latest != null && latest.matches(source, revision, presentation)) return latest.value;
                if (previous != null && previous.matches(source, revision, presentation)) {
                    Entry<K, V> saved = latest;
                    latest = previous;
                    previous = saved;
                    return latest.value;
                }
                ticket = generation;
            }
            V made = create.get();
            synchronized (this) {
                // Relief during a preparation also prevents its result refilling the cache.
                if (ticket == generation) {
                    previous = latest;
                    latest = new Entry<>(source, revision, presentation, made);
                }
            }
            return made;
        }
    }

    /** Drops only this cache's ownership; visible or fading views may still use the images. */
    synchronized long forget(ToLongFunction<V> bytes) {
        long freed = size(latest, bytes) + size(previous, bytes);
        latest = null;
        previous = null;
        generation++;
        return freed;
    }

    private static <K, V> long size(Entry<K, V> entry, ToLongFunction<V> bytes) {
        return entry == null || entry.value == null ? 0 : bytes.applyAsLong(entry.value);
    }

    private static final class Entry<K, V> {
        private final WeakReference<K> source;
        private final int revision;
        private final int presentation;
        private final V value;

        Entry(K source, int revision, int presentation, V value) {
            this.source = new WeakReference<>(source);
            this.revision = revision;
            this.presentation = presentation;
            this.value = value;
        }

        boolean matches(K candidate, int version, int layout) {
            return source.get() == candidate && revision == version && presentation == layout;
        }
    }
}
