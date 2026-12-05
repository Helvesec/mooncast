package tv.mooncast.receiver.protocol;

import java.util.Map;

/**
 * Bounded codec for the subset of binary property lists used by AirPlay control messages.
 *
 * <p>Values are {@code Map<String, Object>}, {@code List<Object>}, {@code String},
 * {@code byte[]}, {@code Boolean}, {@code Long}, finite {@code Double}, {@code java.util.Date}
 * (to the millisecond) and {@link PlistUid}. Parsed collections are immutable;
 * parsed data arrays and dates belong to the caller. Other property-list types are rejected.
 * The format layout and type markers are described by Apple's public CoreFoundation
 * binary plist definitions.
 *
 * @see <a href="https://github.com/apple-oss-distributions/CF/blob/main/ForFoundationOnly.h">Apple CoreFoundation binary plist definitions</a>
 */
public final class BplistCodec {
    public static final int MAX_BYTES = 1024 * 1024;
    public static final int MAX_OBJECTS = 4096;
    public static final int MAX_CONTAINER_ITEMS = 1024;
    public static final int MAX_DEPTH = 32;
    public static final int MAX_STRING_CODE_UNITS = 65536;
    /**
     * How many values a list read may be as a tree, where an object counts once for each
     * time it is named. An encoder writes a text or a number once and names it wherever it
     * comes, so a list is a little more as a tree than it has objects; nothing an encoder
     * writes is sixteen times more. See {@link #readTree}.
     */
    public static final int MAX_UNFOLDED_VALUES = 16 * MAX_OBJECTS;
    /**
     * How many characters of text, names and values together, a list read may hold as a
     * tree: as many as a control message has bytes, whatever the list may hold of data.
     */
    public static final int MAX_UNFOLDED_TEXT = MAX_BYTES;

    private BplistCodec() {}

    /**
     * Reads a list as it is written: an object the list names several times is one object
     * in what comes back, named as often. What comes back is therefore bounded in what it
     * holds, and not as a tree: see {@link #readTree}, which is what reads the body of a
     * request.
     */
    public static Object read(byte[] encoded) throws BplistException {
        return new BplistReader(encoded, MAX_BYTES).read();
    }

    /**
     * Reads a list that anyone may have written, such as the body of a request. What comes
     * back is bounded as a tree, not only as the bytes it was written in: fewer than
     * {@link #MAX_UNFOLDED_VALUES} values, holding together no more text than
     * {@link #MAX_UNFOLDED_TEXT} characters and no more data than the list may have bytes.
     * Walking through it, to show it, to compare it or to write it
     * again, therefore costs no more than that, however the list names its objects; one
     * that unfolds further is refused ({@link BplistException.Reason#LIMIT_EXCEEDED}).
     */
    public static Object readTree(byte[] encoded) throws BplistException {
        return new BplistReader(encoded, MAX_BYTES, true).read();
    }

    /** {@link #readTree} for a list that must be a dictionary. */
    public static Map<String, Object> readTreeDictionary(byte[] encoded)
            throws BplistException {
        return dictionary(readTree(encoded));
    }

    /**
     * {@link #readTree} for a dictionary that may hold more than a control message does: see
     * {@link #readDictionary(byte[], int)}. What it may hold more of is data; its text stays
     * within {@link #MAX_UNFOLDED_TEXT}.
     */
    public static Map<String, Object> readTreeDictionary(byte[] encoded, int maxBytes)
            throws BplistException {
        return dictionary(new BplistReader(encoded, maxBytes, true).read());
    }

    /**
     * Reads a list that may hold more than a control message does, a photo for one: the
     * whole list, and so any data in it, may be up to {@code maxBytes} long. The other
     * limits stay.
     */
    public static Map<String, Object> readDictionary(byte[] encoded, int maxBytes)
            throws BplistException {
        return dictionary(new BplistReader(encoded, maxBytes).read());
    }

    public static Map<String, Object> readDictionary(byte[] encoded) throws BplistException {
        return dictionary(read(encoded));
    }

    private static Map<String, Object> dictionary(Object value) throws BplistException {
        if (!(value instanceof Map<?, ?>)) {
            throw new BplistException(BplistException.Reason.UNSUPPORTED_TYPE,
                    "Expected a dictionary at the property list root");
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> dictionary = (Map<String, Object>) value;
        return dictionary;
    }

    public static byte[] write(Object value) throws BplistException {
        return new BplistWriter(MAX_BYTES).write(value);
    }

    /** Writes a list that may be up to {@code maxBytes} long; see {@link #readDictionary(byte[], int)}. */
    public static byte[] write(Object value, int maxBytes) throws BplistException {
        return new BplistWriter(maxBytes).write(value);
    }
}
