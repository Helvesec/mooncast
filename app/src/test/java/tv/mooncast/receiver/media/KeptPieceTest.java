package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Where a stream that is still being made goes on after its network was waited for: at
 * the piece its player stood at when the stream still lists it, and from where the
 * stream is now when it does not.
 */
public class KeptPieceTest {
    /** Where the pieces of a playlist of {@code pieces} of 4 s start, and where it ends. */
    private static long[] ofFourSeconds(int pieces) {
        long[] starts = new long[pieces + 1];
        for (int i = 0; i <= pieces; i++) starts[i] = 4_000L * i;
        return starts;
    }

    /**
     * The trial of the bench: a stream that keeps every piece, watched 46.9 s in while
     * its last piece was the thirty-fifth, and left 35 s without its server. Sent to
     * where the stream was then, its viewer lost 1 min 45 of it.
     */
    @Test public void aStreamThatKeepsEveryPieceGoesOnAtThePlaceItStoodAt() {
        KeptPiece kept = KeptPiece.at(0, ofFourSeconds(35), 46_920, true);
        assertTrue(kept.listedForGood);
        assertEquals(46_920, kept.in(0, ofFourSeconds(44)));
    }

    /**
     * A stream that keeps its last fifteen pieces dropped nine of them during the wait:
     * the piece the player stood at, the twelfth of the playlist it had, is the third
     * of the one it reads now.
     */
    @Test public void aStreamThatStillListsThePieceGoesOnAtThatPiece() {
        KeptPiece kept = KeptPiece.at(100, ofFourSeconds(15), 46_920, false);
        assertFalse(kept.listedForGood);
        assertEquals(10_920, kept.in(109, ofFourSeconds(15)));
        // Nothing was dropped: the place is the one it had.
        assertEquals(46_920, kept.in(100, ofFourSeconds(15)));
        // The piece is the first one left.
        assertEquals(2_920, kept.in(111, ofFourSeconds(15)));
    }

    @Test public void aStreamThatDroppedThePieceGoesOnFromWhereTheStreamIsNow() {
        KeptPiece kept = KeptPiece.at(100, ofFourSeconds(3), 10_906, false);
        assertTrue(kept.in(103, ofFourSeconds(3)) < 0);
        assertTrue(kept.in(110, ofFourSeconds(3)) < 0);
        // The piece after the one it stood at is listed, and its own is not.
        assertTrue(kept.in(103, ofFourSeconds(15)) < 0);
    }

    /** Its numbers begin again: what stands at the number now is not the piece. */
    @Test public void aStreamStartedAnewThatHasNotComeToThePieceGoesOnFromWhereItIsNow() {
        KeptPiece kept = KeptPiece.at(100, ofFourSeconds(15), 46_920, true);
        assertTrue(kept.in(0, ofFourSeconds(15)) < 0);
        assertTrue(kept.in(0, ofFourSeconds(111)) < 0);
        assertTrue(kept.in(0, new long[] {0}) < 0);
    }

    /** Pieces are not all of one length: the place is counted from the start of its own. */
    @Test public void thePlaceIsAsFarIntoThePieceAsThePlayerWas() {
        long[] had = {0, 4_000, 9_500, 12_000, 16_000};
        KeptPiece kept = KeptPiece.at(7, had, 10_250, false);
        // The ninth piece, 750 ms in; two pieces were dropped and three were made.
        assertEquals(750, kept.in(9, new long[] {0, 2_500, 6_500, 10_500, 14_500, 18_500}));
        // At the very start of a piece it is that piece, not the one before.
        assertEquals(2_500, KeptPiece.at(7, had, 12_000, false)
                .in(9, new long[] {0, 2_500, 6_500}));
    }

    /**
     * A player that played all it had stands at the end of the last piece listed, which
     * is where the next one begins once the stream has made it.
     */
    @Test public void aPlayerAtTheEndOfItsPlaylistGoesOnWhereTheNextPieceBegins() {
        KeptPiece kept = KeptPiece.at(100, ofFourSeconds(3), 12_000, false);
        assertEquals(8_000, kept.in(101, ofFourSeconds(3)));
        assertEquals(4_000, kept.in(102, ofFourSeconds(3)));
        // Never after the end of what the playlist lists.
        assertEquals(4_000, kept.in(102, ofFourSeconds(1)));
    }

    @Test public void aPlayerThatStoodAtNoPieceOfItsPlaylistHasNoneToGoOnAt() {
        // Paused until its piece left the playlist: media3 then counts below zero.
        assertNull(KeptPiece.at(100, ofFourSeconds(3), -2_000, false));
        assertNull(KeptPiece.at(100, new long[] {0}, 0, false));
        assertNull(KeptPiece.at(100, new long[0], 0, true));
    }
}
