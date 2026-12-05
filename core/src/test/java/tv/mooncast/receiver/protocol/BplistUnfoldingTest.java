package tv.mooncast.receiver.protocol;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.List;
import java.util.Map;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;

/** A binary list is bounded as the tree it stands for, not only as the bytes it is written in. */
public final class BplistUnfoldingTest {
    @Rule public final Timeout limit = Timeout.seconds(60);

    private static void assertRefused(byte[] list, int maxBytes) {
        try {
            BplistCodec.readTreeDictionary(list, maxBytes);
            fail("read");
        } catch (BplistException refused) {
            assertEquals(BplistException.Reason.LIMIT_EXCEEDED, refused.reason());
            assertEquals("Property list unfolds past its limit", refused.getMessage());
        }
    }

    /**
     * Lists that each name the next four times: 13 bytes a level, four times the tree. At
     * eight levels it has 65 536 texts and is refused; at twenty-eight levels it would have
     * seventy thousand million million, which nothing that walks through a value survives.
     */
    @Test public void aListThatNamesItsObjectsIntoAnEndlessTreeIsRefused() {
        for (int levels : new int[] {8, 16, 28}) {
            CraftedPlist list = new CraftedPlist();
            byte[] encoded = list.build(list.dictionary(
                    list.text("uuid"), list.unfolding(list.text("x"), levels, 4)));
            assertTrue(encoded.length + " bytes", encoded.length < 600);
            assertRefused(encoded, BplistCodec.MAX_BYTES);
        }
        // Wide rather than deep: three levels of 1024.
        CraftedPlist wide = new CraftedPlist();
        assertRefused(wide.build(wide.dictionary(
                wide.text("uuid"), wide.unfolding(wide.text("x"), 3, 1024))),
                BplistCodec.MAX_BYTES);
    }

    /** One long text named often is as much text as it is named: more than the list may be. */
    @Test public void aTextNamedIntoMoreTextThanTheListMayHoldIsRefused() {
        CraftedPlist list = new CraftedPlist();
        byte[] encoded = list.build(list.dictionary(list.text("names"),
                list.unfolding(list.text("x".repeat(60_000)), 1, 20)));
        assertTrue(encoded.length < 70_000);
        assertRefused(encoded, BplistCodec.MAX_BYTES);

        // The same for data, against the limit the caller gives.
        CraftedPlist photos = new CraftedPlist();
        byte[] twice = photos.build(photos.dictionary(photos.text("data"),
                photos.unfolding(photos.data(new byte[40_000]), 1, 2)));
        assertRefused(twice, 60_000);
    }

    /**
     * A reader of photos lets its list be 32 MiB long, for the data. That is no measure of
     * its text: one text of 65 535 characters named 511 times is thirty-three million
     * characters to whoever writes the value out, in a list of 66 KiB. Text is held to
     * what a control message has, whatever the list may hold of data.
     */
    @Test public void aListThatMayHoldAPhotoMayNotHoldMoreTextThanAControlMessage()
            throws Exception {
        int photoBytes = 32 * 1024 * 1024;
        CraftedPlist list = new CraftedPlist();
        byte[] encoded = list.build(list.dictionary(
                list.text("data"), list.data(new byte[] {1, 2, 3}),
                list.text("info"), list.dictionary(list.text("key"),
                        list.unfolding(list.text("T".repeat(65_535)), 1, 511))));
        assertTrue(encoded.length + " bytes", encoded.length < 70_000);
        assertRefused(encoded, photoBytes);

        // Up to a megabyte of text it is read, as it is by the reader of control messages.
        CraftedPlist within = new CraftedPlist();
        byte[] read = within.build(within.dictionary(within.text("names"),
                within.unfolding(within.text("T".repeat(65_535)), 1, 15)));
        assertEquals(15, ((List<?>) BplistCodec.readTreeDictionary(read, photoBytes)
                .get("names")).size());
        // And data beyond that megabyte is what the larger limit is for.
        CraftedPlist photo = new CraftedPlist();
        byte[] large = photo.build(photo.dictionary(
                photo.text("data"), photo.data(new byte[3 * 1024 * 1024])));
        assertEquals(3 * 1024 * 1024,
                ((byte[]) BplistCodec.readTreeDictionary(large, photoBytes).get("data")).length);
    }

    /**
     * What an encoder writes is read as before. It writes a text or a number once and names
     * it wherever it comes: five hundred entries with the same names and the same values
     * are five objects more than their dictionaries, and 2501 values as a tree.
     */
    @Test public void aListWhoseTextsAreSharedAsAnEncoderSharesThemIsRead() throws Exception {
        CraftedPlist list = new CraftedPlist();
        int type = list.text("type");
        int screen = list.whole(110);
        int name = list.text("name");
        int value = list.text("SubSu");
        int[] entries = new int[500];
        for (int i = 0; i < entries.length; i++) {
            entries[i] = list.dictionary(type, screen, name, value);
        }
        Map<String, Object> read = BplistCodec.readTreeDictionary(
                list.build(list.dictionary(list.text("streams"), list.list(entries))));
        List<?> streams = (List<?>) read.get("streams");
        assertEquals(500, streams.size());
        assertEquals(Map.of("type", 110L, "name", "SubSu"), streams.get(499));
        assertSame(streams.get(0) == null ? null : ((Map<?, ?>) streams.get(0)).get("name"),
                ((Map<?, ?>) streams.get(499)).get("name"));

        // A photo as a slide show gives it, at the limit its caller reads it with.
        CraftedPlist photo = new CraftedPlist();
        byte[] encoded = photo.build(photo.dictionary(
                photo.text("data"), photo.data(new byte[100_000]),
                photo.text("info"), photo.dictionary(photo.text("key"), photo.text("1"))));
        assertEquals(100_000, ((byte[]) BplistCodec.readTreeDictionary(encoded, encoded.length)
                .get("data")).length);
    }

    /** How many lists and dictionaries {@code value} has one inside the other. */
    private static int levels(Object value) {
        int levels = 0;
        while (true) {
            if (value instanceof List<?> && !((List<?>) value).isEmpty()) {
                value = ((List<?>) value).get(0);
            } else if (value instanceof Map<?, ?> && !((Map<?, ?>) value).isEmpty()) {
                value = ((Map<?, ?>) value).values().iterator().next();
            } else {
                return levels;
            }
            levels++;
        }
    }

    /**
     * The depth of a list is that of what comes back, not that of the way it was read. An
     * object is read once and handed again to whoever names it later: a chain of 1792
     * lists whose pieces of 28 are each named from the root first was never more than 30
     * levels deep while it was read, and came back 1793 levels deep, in 13 KiB. Whoever
     * compares or copies a value goes down it by recursion, on a stack that may be small.
     */
    @Test public void aListDeeperThanItWasReadIsRefused() throws Exception {
        byte[] chain = CraftedPlist.chainReadPieceByPiece(1792, 28);
        assertTrue(chain.length + " bytes", chain.length < 14_000);
        for (boolean asTree : new boolean[] {true, false}) {
            try {
                Object read = asTree ? BplistCodec.readTree(chain) : BplistCodec.read(chain);
                fail("read, " + levels(((Map<?, ?>) read).get("uuid")) + " lists deep");
            } catch (BplistException refused) {
                assertEquals(BplistException.Reason.LIMIT_EXCEEDED, refused.reason());
                assertEquals("Property list nesting exceeds limit", refused.getMessage());
            }
        }
        // One level too many, reached only through a list read before.
        try {
            fail("read, " + levels(BplistCodec.readDictionary(CraftedPlist
                    .chainReadPieceByPiece(BplistCodec.MAX_DEPTH - 1, 16)).get("uuid"))
                    + " lists deep");
        } catch (BplistException refused) {
            assertEquals("Property list nesting exceeds limit", refused.getMessage());
        }

        // As deep as a list may be, it is read, however its pieces were first named: the
        // root, 30 lists and the text are 32 levels.
        Object deepest = BplistCodec.read(CraftedPlist.chainReadPieceByPiece(BplistCodec.MAX_DEPTH - 2, 7));
        assertEquals(BplistCodec.MAX_DEPTH - 2, levels(((Map<?, ?>) deepest).get("uuid")));
        assertEquals(7, levels(((Map<?, ?>) deepest).get("k7")));
    }

    /** A list as wide as lists may be, of objects each named once, is far from the bound. */
    @Test public void theWidestListOfDistinctObjectsIsRead() throws Exception {
        CraftedPlist list = new CraftedPlist();
        int[] items = new int[BplistCodec.MAX_CONTAINER_ITEMS];
        for (int i = 0; i < items.length; i++) items[i] = list.whole(i);
        int[] lists = new int[3];
        for (int i = 0; i < lists.length; i++) lists[i] = list.list(items);
        Map<String, Object> read = BplistCodec.readTreeDictionary(
                list.build(list.dictionary(list.text("lists"), list.list(lists))));
        assertEquals(3, ((List<?>) read.get("lists")).size());
    }

    /** Read as it is written, a list keeps what it names several times as one object. */
    @Test public void aListReadAsItIsWrittenIsNotMeasured() throws Exception {
        CraftedPlist list = new CraftedPlist();
        byte[] encoded = list.build(list.dictionary(
                list.text("uuid"), list.unfolding(list.text("x"), 28, 4)));
        Object level = BplistCodec.readDictionary(encoded).get("uuid");
        for (int depth = 0; depth < 28; depth++) {
            List<?> items = (List<?>) level;
            assertEquals(4, items.size());
            assertSame(items.get(0), items.get(3));
            level = items.get(0);
        }
        assertEquals("x", level);
    }
}
