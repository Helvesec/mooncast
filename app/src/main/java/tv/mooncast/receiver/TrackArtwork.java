package tv.mooncast.receiver;

import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

/** Reuses a decoded cover when the sender repeats its encoded image, often after a pause. */
final class TrackArtwork<A> {
    private static final class Entry<A> {
        final byte[] encoded;
        final byte[] digest;
        final Object session;
        /** Only the music owns the image; this cache must not keep an unused cover alive. */
        final WeakReference<A> decoded;

        Entry(byte[] encoded, byte[] digest, WeakReference<A> decoded, Object session) {
            this.encoded = encoded;
            this.digest = digest;
            this.decoded = decoded;
            this.session = session;
        }
    }

    private final Function<byte[], A> decode;
    private final AtomicReference<Entry<A>> current =
            new AtomicReference<>(new Entry<>(null, null, new WeakReference<>(null), new Object()));

    TrackArtwork(Function<byte[], A> decode) { this.decode = decode; }

    /** Serializes decodes; only a trim or session clear can replace the entry during one. */
    synchronized A read(byte[] image) {
        // No cover may be withdrawn after a short delay. A repeated image can cancel
        // that withdrawal while the music still owns it; the weak entry adds no owner.
        if (image == null) return null;
        Entry<A> before = current.get();
        A previous = before.decoded.get();
        if (previous != null && Arrays.equals(before.encoded, image)) return previous;
        byte[] digest = digest(image);
        if (previous != null && Arrays.equals(before.digest, digest)) return previous;
        A made = decode.apply(image);
        Entry<A> next = new Entry<>(made == null ? null : image.clone(),
                made == null ? null : digest, new WeakReference<>(made), before.session);
        // A trim never restores the encoded bytes, but a still-owned image keeps its identity.
        // A session ending during this decode must discard even that weak comparison.
        if (!current.compareAndSet(before, next)) current.getAndUpdate(entry ->
                entry.session == before.session
                        ? new Entry<>(null, next.digest, next.decoded, entry.session) : entry);
        return made;
    }

    /** Drop the comparison bytes, retaining only the identity of an image still owned elsewhere. */
    long forget() {
        Entry<A> before = current.getAndUpdate(entry ->
                new Entry<>(null, entry.digest, entry.decoded, entry.session));
        return before.encoded == null ? 0 : before.encoded.length;
    }

    /** Session boundaries discard every comparison with the sender that just left. */
    void clear() {
        current.set(new Entry<>(null, null, new WeakReference<>(null), new Object()));
    }

    private static byte[] digest(byte[] image) {
        try { return MessageDigest.getInstance("SHA-256").digest(image); }
        catch (NoSuchAlgorithmException unavailable) { throw new AssertionError(unavailable); }
    }
}
