package tv.mooncast.receiver.protocol;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Writes a binary property list object by object, for the tests of what a sender may write
 * and no encoder does: above all one object named several times. Each method adds an object
 * and returns its number, by which a dictionary or a list written later names it.
 */
public final class CraftedPlist {
    private final List<byte[]> objects = new ArrayList<>();

    public int text(String ascii) {
        byte[] characters = ascii.getBytes(StandardCharsets.US_ASCII);
        ByteArrayOutputStream object = new ByteArrayOutputStream();
        marker(object, 0x50, characters.length);
        object.write(characters, 0, characters.length);
        return add(object);
    }

    public int data(byte[] bytes) {
        ByteArrayOutputStream object = new ByteArrayOutputStream();
        marker(object, 0x40, bytes.length);
        object.write(bytes, 0, bytes.length);
        return add(object);
    }

    public int whole(long number) {
        ByteArrayOutputStream object = new ByteArrayOutputStream();
        object.write(0x13);
        for (int shift = 56; shift >= 0; shift -= 8) object.write((int) (number >>> shift));
        return add(object);
    }

    /** A list of the objects {@code items}; the same number may come any number of times. */
    public int list(int... items) {
        ByteArrayOutputStream object = new ByteArrayOutputStream();
        marker(object, 0xa0, items.length);
        for (int item : items) reference(object, item);
        return add(object);
    }

    /** A dictionary of {@code keysThenValues}: a key, its value, the next key, and so on. */
    public int dictionary(int... keysThenValues) {
        int count = keysThenValues.length / 2;
        ByteArrayOutputStream object = new ByteArrayOutputStream();
        marker(object, 0xd0, count);
        for (int i = 0; i < count; i++) reference(object, keysThenValues[2 * i]);
        for (int i = 0; i < count; i++) reference(object, keysThenValues[2 * i + 1]);
        return add(object);
    }

    /**
     * {@code levels} lists one inside the other around {@code innermost}, each naming the
     * next {@code width} times: as a tree, {@code width} to the power {@code levels} copies
     * of {@code innermost}, written in a few bytes per level.
     */
    public int unfolding(int innermost, int levels, int width) {
        int inner = innermost;
        for (int level = 0; level < levels; level++) {
            int[] items = new int[width];
            java.util.Arrays.fill(items, inner);
            inner = list(items);
        }
        return inner;
    }

    /**
     * A dictionary that holds a chain of {@code length} lists of one item, the innermost
     * holding a text. It names every {@code step}th of them first, from the innermost
     * outwards, then the outermost as {@code uuid}: each piece of the chain is first read
     * a few levels below the root, and the whole is {@code length} lists deep.
     */
    public static byte[] chainReadPieceByPiece(int length, int step) {
        CraftedPlist list = new CraftedPlist();
        int[] chain = new int[length + 1];
        chain[0] = list.text("x");
        for (int i = 1; i <= length; i++) chain[i] = list.list(chain[i - 1]);
        List<Integer> fields = new ArrayList<>();
        for (int i = step; i < length; i += step) {
            fields.add(list.text("k" + i));
            fields.add(chain[i]);
        }
        fields.add(list.text("uuid"));
        fields.add(chain[length]);
        int[] named = new int[fields.size()];
        for (int i = 0; i < named.length; i++) named[i] = fields.get(i);
        return list.build(list.dictionary(named));
    }

    /** The list, with the object {@code root} at its top. */
    public byte[] build(int root) {
        ByteArrayOutputStream list = new ByteArrayOutputStream();
        byte[] header = "bplist00".getBytes(StandardCharsets.US_ASCII);
        list.write(header, 0, header.length);
        int[] offsets = new int[objects.size()];
        for (int i = 0; i < offsets.length; i++) {
            offsets[i] = list.size();
            list.write(objects.get(i), 0, objects.get(i).length);
        }
        int table = list.size();
        for (int offset : offsets) {
            for (int shift = 24; shift >= 0; shift -= 8) list.write(offset >>> shift);
        }
        for (int i = 0; i < 6; i++) list.write(0);
        list.write(4);
        list.write(2);
        for (long value : new long[] {offsets.length, root, table}) {
            for (int shift = 56; shift >= 0; shift -= 8) list.write((int) (value >>> shift));
        }
        return list.toByteArray();
    }

    private int add(ByteArrayOutputStream object) {
        objects.add(object.toByteArray());
        return objects.size() - 1;
    }

    private static void marker(ByteArrayOutputStream object, int kind, int count) {
        if (count < 15) {
            object.write(kind | count);
        } else {
            object.write(kind | 0x0f);
            object.write(0x12);
            for (int shift = 24; shift >= 0; shift -= 8) object.write(count >>> shift);
        }
    }

    private static void reference(ByteArrayOutputStream object, int number) {
        object.write(number >>> 8);
        object.write(number);
    }
}
