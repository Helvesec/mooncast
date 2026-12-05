package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class LastSyncTest {
    private static final long MS = 1_000_000L;
    /** A point that no frame of these tests comes before. */
    private static final FlushPoint POINT = FlushPoint.at(0);

    @Test public void theFirstFrameOfAnIPhonesStreamLiesWhereThePacketBeforeTheFlushSaid() {
        // 23:04:16.751: next sample sent 1687684554; FLUSH at 1687686706 22 ms later.
        LastSync sync = new LastSync(44_100);
        sync.take(1_687_607_379L, 0, 1_687_684_554L, 0);
        sync.flushed(true, FlushPoint.at(1_687_686_706L));
        assertTrue(sync.awaitsFrame());
        long offMs = sync.firstFrameOffMs(1_687_686_706L, 22 * MS);
        assertEquals(26, offMs);
        assertTrue(LastSync.stillHolds(offMs));
        assertFalse("one frame tells, once", sync.awaitsFrame());
    }

    @Test public void aSenderThatPausedOrMovedIsFarFromWhereThePacketSaid() {
        LastSync sync = new LastSync(44_100);
        sync.take(0, 0, 77_175, 0);
        sync.flushed(true, POINT);
        assertEquals("on where it was, 600 ms later", -600,
                sync.firstFrameOffMs(77_175, 600 * MS));
        sync.flushed(true, POINT);
        assertEquals("two seconds further on, at once", 2_000,
                sync.firstFrameOffMs(77_175 + 88_200, 0));
    }

    @Test public void aHundredMillisecondsEitherWayStillHold() {
        assertTrue(LastSync.stillHolds(100));
        assertTrue(LastSync.stillHolds(-100));
        assertFalse(LastSync.stillHolds(101));
        assertFalse(LastSync.stillHolds(-101));
    }

    /**
     * The limit of the rule, written down: a sender's first frame leads where the packet said
     * it would be, so a stop longer than {@link LastSync#STILL_HOLDS_MS} still passes for none.
     * A bound made narrower on what the next iPhone trial measures is to make this fail.
     */
    @Test public void aStopUpToTheBoundPlusTheLeadOfTheFirstFrameIsTakenForNone() {
        LastSync sync = new LastSync(44_100);
        // 36 ms ahead, as an iPhone's first frame of 18 November; the sender stopped 130 ms.
        sync.take(0, 0, 77_175, 0);
        sync.flushed(true, POINT);
        long offMs = sync.firstFrameOffMs(77_175 + 36 * 441 / 10, 130 * MS);
        assertEquals(-94, offMs);
        assertTrue(LastSync.stillHolds(offMs));
        // The sixteenth frame of a burst, 120 ms ahead; the sender stopped 215 ms.
        sync.take(0, 0, 77_175, 0);
        sync.flushed(true, POINT);
        offMs = sync.firstFrameOffMs(77_175 + 120 * 441 / 10, 215 * MS);
        assertEquals(-94, offMs);
        assertTrue(LastSync.stillHolds(offMs));
    }

    @Test public void theFrameMayLieAcrossTheWrapOfTheTimestamps() {
        LastSync sync = new LastSync(1_000);
        sync.take(0xffff_ff00L, 0, 0xffff_fff0L, 0);
        sync.flushed(true, POINT);
        assertEquals(46, sync.firstFrameOffMs(40, 10 * MS));
        sync.take(0x10, 0, 0x20, 0);
        sync.flushed(true, POINT);
        assertEquals(-98, sync.firstFrameOffMs(0xffff_fff0L, 50 * MS));
    }

    @Test public void onlyAPacketThatTimedTheStreamAwaitsTheFirstFrame() {
        LastSync sync = new LastSync(44_100);
        sync.flushed(false, POINT);
        assertFalse("no packet before the FLUSH", sync.awaitsFrame());
        sync.take(0, 0, 0, 0);
        sync.flushed(true, POINT);
        sync.flushed(false, POINT);
        assertTrue("a second FLUSH before any frame", sync.awaitsFrame());
        sync.take(10, 0, 10, 0);
        assertFalse("a new packet says it all", sync.awaitsFrame());
        sync.flushed(true, POINT);
        sync.disown();
        assertFalse("another stream's frames", sync.awaitsFrame());
    }

    @Test public void aFlushThatNamesNoPointConfirmsNothing() {
        LastSync sync = new LastSync(44_100);
        sync.take(0, 0, 77_175, 0);
        sync.flushed(true, null);
        assertFalse(sync.awaitsFrame());
        sync.take(0, 0, 77_175, 0);
        sync.flushed(true, FlushPoint.at(77_175));
        sync.flushed(false, null);
        assertFalse("nor after one that did", sync.awaitsFrame());
    }

    @Test public void whatComesBeforeTheFlushPointIsDiscardedUntilAFrameReachesIt() {
        LastSync sync = new LastSync(44_100);
        assertFalse("no FLUSH, nothing discarded", sync.discards(5));
        sync.take(0, 0, 77_175, 0);
        sync.flushed(true, FlushPoint.at(77_175));
        assertTrue(sync.discards(77_175 - 352));
        assertTrue("a frame sent again, older still", sync.discards(77_175 - 704));
        assertTrue("the frame before the point tells nothing", sync.awaitsFrame());
        assertFalse(sync.discards(77_175));
        assertFalse("past the first frame at the point, nothing is", sync.discards(77_175 - 352));
    }

    @Test public void theWaitForTheFlushPointEndsWithTheNextPacketOrFlush() {
        LastSync sync = new LastSync(44_100);
        sync.take(0, 0, 0, 0);
        sync.flushed(true, FlushPoint.at(1_000_000));
        assertTrue(sync.discards(10));
        sync.take(10, 0, 10, 0);
        assertFalse("the packet says where the sender is", sync.discards(10));
        sync.flushed(false, FlushPoint.at(1_000_000));
        sync.flushed(false, null);
        assertFalse("the last FLUSH named nothing", sync.discards(10));
    }

    @Test public void theFlushPointLiesAcrossTheWrapOfTheTimestamps() {
        LastSync sync = new LastSync(44_100);
        sync.flushed(false, FlushPoint.at(0x10));
        assertTrue(sync.discards(0xffff_ff00L));
        assertFalse(sync.discards(0x10));
        sync.flushed(false, FlushPoint.at(0xffff_ff00L));
        assertTrue(sync.discards(0xffff_fe00L));
        assertFalse(sync.discards(0x10));
    }
}
