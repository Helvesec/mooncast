package tv.mooncast.receiver.media;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicReference;
import tv.mooncast.receiver.airplay.Photo;

/**
 * Reads the photos a sender asks for off the main thread, on a thread of its own, with one
 * waiting at the most, and hands each picture read to the main thread. Asked from the
 * threads of the receiver core; shut down from the main thread.
 */
final class PhotoBacklog {
    /** Reads image bytes; null when they are not an image this device can show. */
    interface Reader {
        DecodedPhoto read(byte[] data);
    }

    /** Where a photo read goes, on the main thread. */
    interface Read {
        void onRead(int number, Photo asked, DecodedPhoto picture);
    }

    private final MainThread main;
    private final Reader photos;
    private final Read read;
    private final ExecutorService decoding =
            Executors.newSingleThreadExecutor(task -> new Thread(task, "photo-decode"));
    /**
     * The photo asked last, until the decoding thread takes it: one waits at the most.
     * Only the last photo asked is ever shown, and each is up to 32 MiB that its sender
     * was already answered for: kept one behind the other while a picture is slow to
     * decode, they were as many times 32 MiB as a sender cared to send meanwhile.
     */
    private final AtomicReference<AskedPhoto> waiting = new AtomicReference<>();

    PhotoBacklog(MainThread main, Reader photos, Read read) {
        this.main = main;
        this.photos = photos;
        this.read = read;
    }

    /** Has the photo numbered {@code number} read, in place of one that still waits. */
    void ask(int number, Photo shown) {
        // A photo that waited is replaced, and let go of: whoever was to decode it takes
        // this one in its place.
        if (waiting.getAndSet(new AskedPhoto(number, shown)) != null) return;
        try {
            decoding.execute(() -> {
                AskedPhoto next = waiting.getAndSet(null);
                if (next == null) return;
                DecodedPhoto picture = photos.read(next.photo.data);
                main.post(() -> read.onRead(next.number, next.photo, picture));
            });
        } catch (RejectedExecutionException shuttingDown) {
            // The service is going away, and the screen with it.
            waiting.set(null);
        }
    }

    /** Reads no more photos: the service is going away. */
    void shutdown() {
        decoding.shutdown();
    }
}
