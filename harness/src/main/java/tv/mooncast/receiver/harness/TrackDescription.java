package tv.mooncast.receiver.harness;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * The description of a track as a sender of music writes it: tagged items, each a code of
 * four letters, the length of its value on four bytes, most significant first, and the
 * value. One listing item holds the three a receiver shows: the name of the item
 * ({@code minm}), the artist of the song ({@code asar}) and its album ({@code asal}), each
 * as UTF-8 text.
 */
public final class TrackDescription {
    private TrackDescription() {}

    /** A text that is null is left out, as a sender leaves out what it does not know. */
    public static byte[] encode(String title, String artist, String album) {
        ByteArrayOutputStream items = new ByteArrayOutputStream();
        if (title != null) item(items, "minm", title.getBytes(StandardCharsets.UTF_8));
        if (artist != null) item(items, "asar", artist.getBytes(StandardCharsets.UTF_8));
        if (album != null) item(items, "asal", album.getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream listing = new ByteArrayOutputStream();
        item(listing, "mlit", items.toByteArray());
        return listing.toByteArray();
    }

    /** Appends one item to {@code out}. */
    public static void item(ByteArrayOutputStream out, String code, byte[] value) {
        if (code.length() != 4) throw new IllegalArgumentException("A code has four letters");
        out.write(code.getBytes(StandardCharsets.US_ASCII), 0, 4);
        out.write(value.length >>> 24);
        out.write(value.length >>> 16);
        out.write(value.length >>> 8);
        out.write(value.length);
        out.write(value, 0, value.length);
    }
}
