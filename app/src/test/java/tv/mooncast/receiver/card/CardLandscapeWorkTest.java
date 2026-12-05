package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import org.junit.Test;

/** Allocation failures follow the same owner-thread completion as successful decodes. */
public class CardLandscapeWorkTest {
    @Test public void successIsDecodedOnTheWorkerAndDeliveredOnlyOnTheOwner() {
        Queue<Runnable> worker = new ArrayDeque<>();
        Queue<Runnable> owner = new ArrayDeque<>();
        List<Object> replies = new ArrayList<>();
        Object image = new Object();
        int[] decoded = {0};
        CardLandscapeWork.load(worker::add, owner::add, () -> {
            decoded[0]++;
            return image;
        }, replies::add, failure -> { throw new AssertionError(failure); });
        assertEquals(0, decoded[0]);
        runDecode(worker.remove());
        assertEquals(1, decoded[0]);
        assertTrue(replies.isEmpty());
        owner.remove().run();
        assertEquals(List.of(image), replies);
    }

    @Test public void allocationAndAssetFailuresCompleteOnceAsNullOnTheOwner() {
        for (Throwable failure : List.of(new OutOfMemoryError("allocation"),
                new IOException("asset"), new IllegalArgumentException("header"))) {
            Queue<Runnable> worker = new ArrayDeque<>();
            Queue<Runnable> owner = new ArrayDeque<>();
            List<Object> replies = new ArrayList<>();
            List<Throwable> failures = new ArrayList<>();
            CardLandscapeWork.load(worker::add, owner::add, () -> {
                if (failure instanceof IOException io) throw io;
                if (failure instanceof RuntimeException runtime) throw runtime;
                throw (OutOfMemoryError) failure;
            }, replies::add, failures::add);
            runDecode(worker.remove());
            assertEquals(List.of(failure), failures);
            assertTrue(replies.isEmpty());
            assertEquals(1, owner.size());
            owner.remove().run();
            assertEquals(1, replies.size());
            assertNull(replies.get(0));
            assertTrue(owner.isEmpty());
        }
    }

    @Test public void anAllocationFailureKeepsThePhotoAndReleasesTheReservationForTheNextTurn() {
        Queue<Runnable> worker = new ArrayDeque<>();
        Queue<Runnable> owner = new ArrayDeque<>();
        long[] now = {0};
        int[] decodes = {0};
        Object first = new Object();
        Object next = new Object();
        CardLandscapeSequence<Object> sequence = new CardLandscapeSequence<>(
                (photo, width, height, completed) -> CardLandscapeWork.load(worker::add,
                        owner::add, () -> {
                            if (++decodes[0] == 2) throw new OutOfMemoryError("allocation");
                            return decodes[0] == 1 ? first : next;
                        }, completed, failure -> assertTrue(failure instanceof OutOfMemoryError)),
                image -> {}, () -> now[0], () -> {});
        sequence.show(true, 1920, 1080);
        runDecode(worker.remove());
        owner.remove().run();
        String credit = sequence.credit();
        now[0] = 30_000;
        sequence.advance();
        runDecode(worker.remove());
        assertEquals(CardLandscapeSequence.ASLEEP, sequence.delay());
        owner.remove().run();
        assertSame(first, sequence.current());
        assertEquals(credit, sequence.credit());
        assertEquals(30_000, sequence.delay());
        now[0] = 59_999;
        sequence.advance();
        assertTrue(worker.isEmpty());
        now[0] = 60_000;
        sequence.advance();
        runDecode(worker.remove());
        owner.remove().run();
        assertSame(next, sequence.current());
        assertSame(first, sequence.departing());
        assertEquals(3, decodes[0]);
    }
    private static void runDecode(Runnable work) {
        try {
            work.run();
        } catch (OutOfMemoryError failure) {
            throw new AssertionError("allocation failure must complete on the owner", failure);
        }
    }

}
