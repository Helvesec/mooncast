package tv.mooncast.receiver.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.ProtocolException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.Test;

/** The room the bodies of all connections share. */
public final class BodyBudgetTest {
    private static final int LARGE = BodyBudget.UNCOUNTED_BYTES + 1;

    private static InputStream wire(String head, int bodyBytes) {
        ByteArrayOutputStream wire = new ByteArrayOutputStream();
        wire.writeBytes(head.getBytes(StandardCharsets.ISO_8859_1));
        wire.writeBytes(new byte[bodyBytes]);
        return new ByteArrayInputStream(wire.toByteArray());
    }

    @Test public void roomIsTakenUpToTheLimitAndGivenBack() {
        BodyBudget budget = new BodyBudget(2L * LARGE);
        BodyBudget.Room first = budget.take(LARGE, LARGE, null);
        assertNotNull(first);
        assertNotNull(budget.take(LARGE, LARGE, null));
        assertNull("a third body has no room", budget.take(LARGE, LARGE, null));
        assertEquals(2L * LARGE, budget.takenBytes());
        first.giveBack();
        first.giveBack();
        assertEquals("given back once", LARGE, budget.takenBytes());
        assertNotNull(budget.take(LARGE, LARGE, null));

        // A control message takes none and is never refused, nor does it give any back.
        BodyBudget.Room small = budget.take(BodyBudget.UNCOUNTED_BYTES, 0, null);
        assertNotNull(small);
        assertNotNull(budget.take(0, 0, null));
        small.giveBack();
        assertEquals(2L * LARGE, budget.takenBytes());
        assertNull(budget.take(Integer.MAX_VALUE, 0, null));
    }

    /**
     * Two connections send a body each and there is room for one: the second is refused
     * before its array is made, and is read once the first is answered.
     */
    @Test public void aBodyThereIsNoRoomForIsRefusedBeforeItIsRead() throws Exception {
        BodyBudget budget = new BodyBudget(LARGE);
        String head = "PUT /photo HTTP/1.1\r\nContent-Length: " + LARGE + "\r\n\r\n";
        HttpRequestReader first = new HttpRequestReader(wire(head, LARGE), LARGE, budget);
        assertEquals(LARGE, first.read().body().length);
        assertEquals(LARGE, budget.takenBytes());

        HttpRequestReader second = new HttpRequestReader(wire(head, LARGE), LARGE, budget);
        ProtocolException refused = assertThrows(ProtocolException.class, second::read);
        assertTrue(refused.getMessage(), refused.getMessage().startsWith("No room for a body"));
        assertEquals(LARGE, budget.takenBytes());

        first.release();
        assertEquals(0, budget.takenBytes());
        HttpRequestReader third = new HttpRequestReader(new java.io.SequenceInputStream(
                wire(head, LARGE), wire(head, LARGE)), LARGE, budget);
        assertEquals(LARGE, third.read().body().length);
        // The next request of a connection finds the room of the one before.
        assertEquals(LARGE, third.read().body().length);
        assertNull(third.read());
        assertEquals("nothing is held once the connection has ended", 0, budget.takenBytes());
    }

    /**
     * An announcement takes nothing: room is for a body whose first 64 KiB are there. And a
     * body that ends before its length gives its room back at once.
     */
    @Test public void anAnnouncementTakesNoRoomAndABodyCutShortGivesItsRoomBack()
            throws Exception {
        BodyBudget budget = new BodyBudget(4L * LARGE);
        String head = "PUT /photo HTTP/1.1\r\nContent-Length: " + 2 * LARGE + "\r\n\r\n";
        long[] takenAtTheEnd = {-1};
        InputStream announced = new java.io.FilterInputStream(wire(head, 10)) {
            @Override public int read(byte[] into, int from, int count)
                    throws java.io.IOException {
                int read = super.read(into, from, count);
                if (read < 0) takenAtTheEnd[0] = budget.takenBytes();
                return read;
            }
        };
        assertThrows(java.io.EOFException.class,
                new HttpRequestReader(announced, 2 * LARGE, budget)::read);
        assertEquals("ten bytes of the body arrived: nothing was taken for it", 0,
                takenAtTheEnd[0]);

        InputStream begun = new java.io.FilterInputStream(wire(head, LARGE)) {
            @Override public int read(byte[] into, int from, int count)
                    throws java.io.IOException {
                int read = super.read(into, from, count);
                if (read < 0) takenAtTheEnd[0] = budget.takenBytes();
                return read;
            }
        };
        assertThrows(java.io.EOFException.class,
                new HttpRequestReader(begun, 2 * LARGE, budget)::read);
        assertEquals("its first 64 KiB arrived: it had its room", 2L * LARGE, takenAtTheEnd[0]);
        assertEquals(0, budget.takenBytes());
    }

    /**
     * The array of a body is the largest thing a sender has the receiver make, and the
     * runtime may have no memory for it whatever room was counted: measured on a device
     * whose heap is 192 MiB, with what the photo cache and the screen held besides. The
     * error ended the thread of the connection, which ends the application. Here the
     * array is one no runtime makes; the body is refused, and its room given back.
     */
    @Test public void aBodyThereIsNoMemoryForIsRefused() throws Exception {
        BodyBudget budget = new BodyBudget(Long.MAX_VALUE);
        String head = "PUT /photo HTTP/1.1\r\nContent-Length: " + Integer.MAX_VALUE + "\r\n\r\n";
        HttpRequestReader reader = new HttpRequestReader(wire(head, LARGE), Integer.MAX_VALUE,
                budget);
        ProtocolException refused = assertThrows(ProtocolException.class, reader::read);
        assertEquals("No memory for a body of 2147483647 bytes", refused.getMessage());
        assertEquals(0, budget.takenBytes());
    }

    private static final int BIG = 1024 * 1024;
    private static final long MS = 1_000_000L;

    /**
     * Room is kept from others by arriving. A body whose first 64 KiB came and nothing
     * since is behind its pace a quarter of a second later: it keeps its room for as long
     * as nobody wants it, and loses it, with its connection, to the next body that finds
     * none. Only as many go as the newcomer needs, the one longest behind first.
     */
    @Test public void aBodyBehindItsPaceLosesItsRoomToTheNextThatFindsNone() {
        AtomicLong now = new AtomicLong(5_000 * MS);
        List<String> cut = new ArrayList<>();
        BodyBudget budget = new BodyBudget(2L * BIG, now::get);
        BodyBudget.Room first = budget.take(BIG, BodyBudget.UNCOUNTED_BYTES,
                () -> cut.add("first"));
        now.addAndGet(10 * MS);
        BodyBudget.Room second = budget.take(BIG, BodyBudget.UNCOUNTED_BYTES,
                () -> cut.add("second"));
        assertNotNull(first);
        assertNotNull(second);

        // Both are at their pace: 64 KiB pay for a quarter of a second.
        now.addAndGet(240 * MS);
        assertNull(budget.take(BIG, BodyBudget.UNCOUNTED_BYTES, () -> cut.add("third")));
        assertEquals(List.of(), cut);
        // Long behind, and nobody asks: both keep their room.
        now.addAndGet(3_600_000 * MS);
        assertEquals(2L * BIG, budget.takenBytes());
        assertEquals(List.of(), cut);

        BodyBudget.Room third = budget.take(BIG, BodyBudget.UNCOUNTED_BYTES,
                () -> cut.add("third"));
        assertNotNull(third);
        assertEquals("one room was needed: one connection is cut", List.of("first"), cut);
        assertEquals(2L * BIG, budget.takenBytes());
        assertFalse("what comes of it afterwards is not kept", first.arrived(1));
        first.giveBack();
        assertEquals("and it has nothing to give back", 2L * BIG, budget.takenBytes());
        assertTrue(second.arrived(1));

        // A body that needs more than those behind hold takes nothing from them.
        third.arrived(BIG - BodyBudget.UNCOUNTED_BYTES);
        now.addAndGet(3_600_000 * MS);
        assertNull(budget.take(2 * BIG, BodyBudget.UNCOUNTED_BYTES, () -> cut.add("large")));
        assertEquals(List.of("first"), cut);
        assertEquals(2L * BIG, budget.takenBytes());
    }

    /**
     * A body that arrives at 256 KiB a second keeps its room whoever asks; what it sent
     * ahead of that pace lets it pause two seconds and no more; and a body that has
     * arrived whole, which its request is being answered with, is never taken away.
     */
    @Test public void aBodyAtItsPaceOrArrivedWholeKeepsItsRoom() {
        AtomicLong now = new AtomicLong(-1_000 * MS);
        List<String> cut = new ArrayList<>();
        BodyBudget budget = new BodyBudget(8L * BIG, now::get);
        BodyBudget.Room paced = budget.take(8 * BIG, BodyBudget.UNCOUNTED_BYTES,
                () -> cut.add("paced"));
        for (int quarter = 0; quarter < 12; quarter++) {
            now.addAndGet(250 * MS);
            assertNull(budget.take(BIG, BodyBudget.UNCOUNTED_BYTES, () -> cut.add("other")));
            assertTrue(paced.arrived(BodyBudget.UNCOUNTED_BYTES));
        }
        // Four megabytes at once are sixteen seconds of its pace, and count for two.
        assertTrue(paced.arrived(4 * BIG));
        now.addAndGet(2_000 * MS);
        assertNull(budget.take(BIG, BodyBudget.UNCOUNTED_BYTES, () -> cut.add("other")));
        assertEquals(List.of(), cut);
        now.addAndGet(1);
        BodyBudget.Room whole = budget.take(BIG, BIG, () -> cut.add("whole"));
        assertNotNull(whole);
        assertEquals(List.of("paced"), cut);

        now.addAndGet(3_600_000 * MS);
        assertNull(budget.take(8 * BIG, BodyBudget.UNCOUNTED_BYTES, () -> cut.add("other")));
        assertEquals(List.of("paced"), cut);
        assertEquals(BIG, budget.takenBytes());
    }
}
