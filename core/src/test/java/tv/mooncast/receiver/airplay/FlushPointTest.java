package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class FlushPointTest {
    @Test public void theRtpInfoOfAnIPhonesFlushNamesTheFirstSampleThatFollows() {
        // 23:04:16.773 that evening.
        assertEquals(1_687_686_706L, FlushPoint.parse("seq=9139;rtptime=1687686706").timestamp);
    }

    @Test public void theFieldsMayComeInAnyOrderWithSpacesAndOtherFields() {
        assertEquals(42L, FlushPoint.parse(" rtptime = 42 ; seq=7").timestamp);
        assertEquals(42L, FlushPoint.parse("url=rtsp://x/1;seq=7;RTPTIME=42").timestamp);
        assertEquals(0xffff_ffffL, FlushPoint.parse("rtptime=4294967295").timestamp);
    }

    @Test public void aHeaderThatNamesNoTimestampNamesNoPoint() {
        assertNull(FlushPoint.parse(null));
        assertNull(FlushPoint.parse(""));
        assertNull(FlushPoint.parse("seq=9139"));
        assertNull(FlushPoint.parse("rtptime="));
        assertNull(FlushPoint.parse("rtptime=12ab"));
        assertNull(FlushPoint.parse("rtptime=-1"));
        assertNull(FlushPoint.parse("rtptime=4294967296"));
    }

    @Test public void aSampleBeforeThePointIsToBeDiscardedOnEitherSideOfTheWrap() {
        FlushPoint point = FlushPoint.at(1_000);
        assertTrue(point.isAfter(999));
        assertFalse(point.isAfter(1_000));
        assertFalse(point.isAfter(1_001));
        FlushPoint pastTheWrap = FlushPoint.at(0x10);
        assertTrue(pastTheWrap.isAfter(0xffff_fff0L));
        assertFalse(FlushPoint.at(0xffff_fff0L).isAfter(0x10));
    }

    @Test public void theRtpInfoOfAFlushAlsoNamesTheSequenceNumberOfTheFirstFrame() {
        assertEquals(9_139, FlushPoint.parse("seq=9139;rtptime=1687686706").sequence);
        assertEquals(7, FlushPoint.parse(" rtptime = 42 ; SEQ = 7 ").sequence);
        assertEquals(65_535, FlushPoint.parse("rtptime=42;seq=65535").sequence);
        assertEquals(-1, FlushPoint.parse("rtptime=42").sequence);
        assertEquals(-1, FlushPoint.parse("rtptime=42;seq=65536").sequence);
        assertEquals(-1, FlushPoint.parse("rtptime=42;seq=-1").sequence);
        assertEquals(-1, FlushPoint.parse("rtptime=42;seq=x").sequence);
        assertEquals(42L, FlushPoint.parse("rtptime=42;seq=x").timestamp);
        assertEquals(-1, FlushPoint.at(42).sequence);
        assertEquals(5, FlushPoint.at(42, 65_536 + 5).sequence);
    }

    @Test public void aFrameAtTheNumberOfThePointOrPastItFollowsTheFlushOnEitherSideOfTheWrap() {
        FlushPoint point = FlushPoint.at(1_000, 9_139);
        assertTrue(point.isAtOrBeforeFrame(9_139));
        assertTrue(point.isAtOrBeforeFrame(9_140));
        assertFalse(point.isAtOrBeforeFrame(9_138));
        FlushPoint beforeTheWrap = FlushPoint.at(1_000, 65_535);
        assertTrue(beforeTheWrap.isAtOrBeforeFrame(0));
        assertTrue(beforeTheWrap.isAtOrBeforeFrame(15));
        assertFalse(FlushPoint.at(1_000, 0).isAtOrBeforeFrame(65_535));
    }

    @Test public void aPointThatNamesNoNumberTellsOfNoFrame() {
        FlushPoint point = FlushPoint.at(1_000);
        assertFalse(point.isAtOrBeforeFrame(0));
        assertFalse(point.isAtOrBeforeFrame(9_139));
    }
}
