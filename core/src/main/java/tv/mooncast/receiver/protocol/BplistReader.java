package tv.mooncast.receiver.protocol;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class BplistReader {
    private static final byte[] HEADER = "bplist00".getBytes(StandardCharsets.US_ASCII);
    private static final int TRAILER_BYTES = 32;

    private final byte[] bytes;
    private final int[] offsets;
    private final int[] objectEnds;
    private final int referenceBytes;
    private final Object[] values;
    private final byte[] visitState;
    /**
     * How many levels each object read has below and with itself: 1 for a value that holds
     * no other. An object is read once, at the depth of whoever names it first, and
     * whoever names it afterwards gets it as it was read: its levels are what tells how
     * deep it then reaches.
     */
    private final int[] heights;
    /**
     * What each object read is as a tree, in which an object counts once for each time it
     * is named: how many values, how many characters of text and how many bytes of data.
     */
    private final long[] unfoldedValues;
    private final long[] unfoldedText;
    private final long[] unfoldedData;
    private final int maxBytes;
    /** True when the list is refused past what it may be as a tree: see {@link #unfold}. */
    private final boolean boundedAsTree;

    BplistReader(byte[] bytes, int maxBytes) throws BplistException {
        this(bytes, maxBytes, false);
    }

    BplistReader(byte[] bytes, int maxBytes, boolean boundedAsTree) throws BplistException {
        this.maxBytes = maxBytes;
        this.boundedAsTree = boundedAsTree;
        if (bytes == null || bytes.length < HEADER.length + 1 + 1 + TRAILER_BYTES) {
            throw malformed("Missing binary property list sections");
        }
        if (bytes.length > maxBytes) {
            throw limit("Property list exceeds byte limit");
        }
        for (int i = 0; i < HEADER.length; i++) {
            if (bytes[i] != HEADER[i]) {
                throw malformed("Unsupported property list header");
            }
        }
        this.bytes = bytes;
        int trailer = bytes.length - TRAILER_BYTES;
        int offsetBytes = bytes[trailer + 6] & 0xff;
        referenceBytes = bytes[trailer + 7] & 0xff;
        if (offsetBytes < 1 || offsetBytes > 8 || referenceBytes < 1 || referenceBytes > 8) {
            throw malformed("Invalid offset or reference width");
        }

        long count = unsigned(trailer + 8, 8, bytes.length);
        long root = unsigned(trailer + 16, 8, bytes.length);
        long tableStart = unsigned(trailer + 24, 8, bytes.length);
        if (count < 1 || count > BplistCodec.MAX_OBJECTS) {
            throw limit("Invalid object count");
        }
        if (root >= count || tableStart < HEADER.length + 1 || tableStart >= trailer
                || tableStart + count * offsetBytes != trailer) {
            throw malformed("Inconsistent property list trailer");
        }
        if (referenceBytes < 8 && count > (1L << (referenceBytes * 8))) {
            throw malformed("References cannot address object table");
        }

        offsets = new int[(int) count];
        objectEnds = new int[(int) count];
        values = new Object[(int) count];
        visitState = new byte[(int) count];
        heights = new int[(int) count];
        unfoldedValues = new long[(int) count];
        unfoldedText = new long[(int) count];
        unfoldedData = new long[(int) count];
        for (int i = 0; i < offsets.length; i++) {
            long offset = unsigned((int) tableStart + i * offsetBytes, offsetBytes, trailer);
            if (offset < HEADER.length || offset >= tableStart) {
                throw malformed("Object offset outside object table");
            }
            offsets[i] = (int) offset;
        }
        int[] sorted = offsets.clone();
        Arrays.sort(sorted);
        for (int i = 1; i < sorted.length; i++) {
            if (sorted[i] == sorted[i - 1]) {
                throw malformed("Duplicate object offsets");
            }
        }
        for (int i = 0; i < offsets.length; i++) {
            int position = Arrays.binarySearch(sorted, offsets[i]);
            objectEnds[i] = position + 1 == sorted.length
                    ? (int) tableStart : sorted[position + 1];
        }
        rootIndex = (int) root;
    }

    private final int rootIndex;

    Object read() throws BplistException {
        return object(rootIndex, 1);
    }

    private Object object(int index, int depth) throws BplistException {
        if (depth > BplistCodec.MAX_DEPTH) {
            throw limit("Property list nesting exceeds limit");
        }
        if (visitState[index] == 1) {
            throw malformed("Cyclic property list reference");
        }
        if (visitState[index] == 2) {
            // Read before, nearer the top perhaps: named here it reaches as deep as it has
            // levels below this one. Without this a chain of lists read piece by piece,
            // each piece first named from the top, came back 1792 lists deep, and whoever
            // then walked through it by recursion ran out of stack.
            if (depth + heights[index] - 1 > BplistCodec.MAX_DEPTH) {
                throw limit("Property list nesting exceeds limit");
            }
            return values[index];
        }
        visitState[index] = 1;
        Cursor cursor = new Cursor(offsets[index], objectEnds[index]);
        int marker = takeByte(cursor);
        int kind = marker & 0xf0;
        int detail = marker & 0x0f;
        Object value;
        int height = 1;
        long text = 0;
        long data = 0;
        switch (kind) {
            case 0x00:
                if (marker != 0x08 && marker != 0x09) {
                    throw unsupported("Unsupported simple property list value");
                }
                value = marker == 0x09;
                break;
            case 0x10:
                value = integer(cursor, detail);
                break;
            case 0x20:
                if (detail != 2 && detail != 3) {
                    throw unsupported("Unsupported real number width");
                }
                int realWidth = 1 << detail;
                require(cursor, realWidth);
                long bits = signed(cursor.at, realWidth);
                double real = realWidth == 4
                        ? Float.intBitsToFloat((int) bits)
                        : Double.longBitsToDouble(bits);
                if (!Double.isFinite(real)) {
                    throw malformed("Non-finite real number");
                }
                cursor.at += realWidth;
                value = real;
                break;
            case 0x30: {
                if (detail != 3) {
                    throw unsupported("Unsupported date width");
                }
                require(cursor, 8);
                double seconds = Double.longBitsToDouble(signed(cursor.at, 8));
                if (!Double.isFinite(seconds)) {
                    throw malformed("Non-finite date");
                }
                cursor.at += 8;
                value = PlistDates.fromReferenceSeconds(seconds);
                break;
            }
            case 0x80: {
                // The width of a UID is its low nibble plus one; no writer goes past 8 bytes.
                int width = detail + 1;
                if (width > 8) {
                    throw unsupported("UID width is unsupported");
                }
                require(cursor, width);
                value = new PlistUid(unsigned(cursor.at, width, cursor.end));
                cursor.at += width;
                break;
            }
            case 0x40: {
                int count = length(cursor, detail, maxBytes);
                require(cursor, count);
                value = Arrays.copyOfRange(bytes, cursor.at, cursor.at + count);
                data = count;
                break;
            }
            case 0x50: {
                int count = length(cursor, detail, BplistCodec.MAX_STRING_CODE_UNITS);
                require(cursor, count);
                for (int i = cursor.at; i < cursor.at + count; i++) {
                    if ((bytes[i] & 0x80) != 0) {
                        throw malformed("Non-ASCII byte in ASCII string");
                    }
                }
                value = new String(bytes, cursor.at, count, StandardCharsets.US_ASCII);
                text = count;
                break;
            }
            case 0x60: {
                int units = length(cursor, detail, BplistCodec.MAX_STRING_CODE_UNITS);
                require(cursor, units * 2);
                try {
                    value = StandardCharsets.UTF_16BE.newDecoder()
                            .decode(ByteBuffer.wrap(bytes, cursor.at, units * 2)).toString();
                } catch (CharacterCodingException failure) {
                    throw malformed("Invalid UTF-16 string");
                }
                text = units;
                break;
            }
            case 0xa0: {
                int count = length(cursor, detail, BplistCodec.MAX_CONTAINER_ITEMS);
                require(cursor, count * referenceBytes);
                int[] references = references(cursor, count);
                List<Object> list = new ArrayList<>(count);
                for (int reference : references) {
                    list.add(object(reference, depth + 1));
                    height = Math.max(height, 1 + heights[reference]);
                }
                unfold(index, references);
                value = Collections.unmodifiableList(list);
                break;
            }
            case 0xd0: {
                int count = length(cursor, detail, BplistCodec.MAX_CONTAINER_ITEMS);
                require(cursor, count * 2 * referenceBytes);
                int[] keys = references(cursor, count);
                int[] entries = references(cursor, count);
                Map<String, Object> dictionary = new LinkedHashMap<>(count);
                for (int i = 0; i < count; i++) {
                    Object key = object(keys[i], depth + 1);
                    if (!(key instanceof String)) {
                        throw malformed("Dictionary key is not a string");
                    }
                    String name = (String) key;
                    if (dictionary.containsKey(name)) {
                        throw malformed("Duplicate dictionary key");
                    }
                    dictionary.put(name, object(entries[i], depth + 1));
                    height = Math.max(height, 1 + heights[entries[i]]);
                }
                unfold(index, keys);
                unfold(index, entries);
                value = Collections.unmodifiableMap(dictionary);
                break;
            }
            default:
                throw unsupported("Unsupported property list value type");
        }
        unfoldedValues[index] += 1;
        unfoldedText[index] += text;
        unfoldedData[index] += data;
        values[index] = value;
        heights[index] = height;
        visitState[index] = 2;
        return value;
    }

    /**
     * Counts what the objects {@code named} by the dictionary or list {@code index} are as
     * trees into what it is itself. The format lets a list name one object any number of
     * times, and lets that object be a list that does the same: a few bytes for each level
     * then stand for a tree that grows by a factor at each, which whoever walks through the
     * value afterwards, to show it or to compare it, would never see the end of. So the
     * tree is measured as it is read, each object once, and a reader that is
     * {@link #boundedAsTree} refuses it past the size that a list of
     * {@link BplistCodec#MAX_OBJECTS} objects has when its texts and numbers are shared as
     * an encoder shares them. A reader that is not goes on counting, up to a ceiling.
     *
     * <p>Text and data are counted apart. Data may be a photo, as large as the caller
     * lets the list be, and nobody walks through it. Text is names and values: whoever
     * shows or copies a value goes through all of it, so it is held to what a control
     * message has ({@link BplistCodec#MAX_UNFOLDED_TEXT}) however large the list may be.
     * A reader of photos that took the limit of its data for its text let one text of
     * 65 535 characters, named 511 times, through as thirty-three million characters.
     */
    private void unfold(int index, int[] named) throws BplistException {
        for (int reference : named) {
            unfoldedValues[index] = saturated(unfoldedValues[index] + unfoldedValues[reference]);
            unfoldedText[index] = saturated(unfoldedText[index] + unfoldedText[reference]);
            unfoldedData[index] = saturated(unfoldedData[index] + unfoldedData[reference]);
        }
        if (boundedAsTree && (unfoldedValues[index] >= BplistCodec.MAX_UNFOLDED_VALUES
                || unfoldedText[index] > BplistCodec.MAX_UNFOLDED_TEXT
                || unfoldedData[index] > maxBytes)) {
            throw limit("Property list unfolds past its limit");
        }
    }

    /** A sum of two counts that are each at the ceiling at most, brought back to it. */
    private static long saturated(long sum) {
        return Math.min(sum, Long.MAX_VALUE / 4);
    }

    private int[] references(Cursor cursor, int count) throws BplistException {
        int[] references = new int[count];
        for (int i = 0; i < count; i++) {
            long reference = unsigned(cursor.at, referenceBytes, cursor.end);
            if (reference >= offsets.length) {
                throw malformed("Reference outside object table");
            }
            references[i] = (int) reference;
            cursor.at += referenceBytes;
        }
        return references;
    }

    private long integer(Cursor cursor, int detail) throws BplistException {
        int width = integerWidth(detail);
        require(cursor, width);
        long result = width == 8
                ? signed(cursor.at, width)
                : unsigned(cursor.at, width, cursor.end);
        cursor.at += width;
        return result;
    }

    private int length(Cursor cursor, int detail, int maximum) throws BplistException {
        if (detail != 0x0f) {
            return detail;
        }
        int marker = takeByte(cursor);
        if ((marker & 0xf0) != 0x10) {
            throw malformed("Extended length is not an integer");
        }
        int width = integerWidth(marker & 0x0f);
        long count = unsigned(cursor.at, width, cursor.end);
        cursor.at += width;
        if (count > maximum) {
            throw limit("Property list value exceeds limit");
        }
        return (int) count;
    }

    private int integerWidth(int detail) throws BplistException {
        if (detail > 3) {
            throw unsupported("Integer width is unsupported");
        }
        return 1 << detail;
    }

    private int takeByte(Cursor cursor) throws BplistException {
        require(cursor, 1);
        return bytes[cursor.at++] & 0xff;
    }

    private void require(Cursor cursor, int count) throws BplistException {
        if (count < 0 || cursor.at > cursor.end || count > cursor.end - cursor.at) {
            throw malformed("Object extends past its bounded region");
        }
    }

    private long unsigned(int at, int width, int end) throws BplistException {
        if (at < 0 || width < 1 || width > 8 || at > end || width > end - at) {
            throw malformed("Truncated property list integer");
        }
        long result = 0;
        for (int i = 0; i < width; i++) {
            if (result > (Long.MAX_VALUE >>> 8)) {
                throw malformed("Unsigned property list integer is too large");
            }
            result = (result << 8) | (bytes[at + i] & 0xffL);
        }
        return result;
    }

    private long signed(int at, int width) {
        long result = 0;
        for (int i = 0; i < width; i++) {
            result = (result << 8) | (bytes[at + i] & 0xffL);
        }
        return result;
    }

    private static BplistException malformed(String message) {
        return new BplistException(BplistException.Reason.MALFORMED, message);
    }

    private static BplistException limit(String message) {
        return new BplistException(BplistException.Reason.LIMIT_EXCEEDED, message);
    }

    private static BplistException unsupported(String message) {
        return new BplistException(BplistException.Reason.UNSUPPORTED_TYPE, message);
    }

    private static final class Cursor {
        int at;
        final int end;

        Cursor(int at, int end) {
            this.at = at;
            this.end = end;
        }
    }
}
