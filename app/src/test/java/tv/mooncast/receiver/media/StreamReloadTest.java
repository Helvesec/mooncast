package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

/**
 * What media3 is told when a video it gave up for want of its network is loaded again,
 * and once the playlist of a stream is read anew: the rule from the order to load again
 * to the orders media3 gets, with a stream that notes them. Where a piece is in a
 * playlist is {@link KeptPieceTest}; what the sender reads meanwhile is
 * {@link StreamClockTest}.
 */
public class StreamReloadTest {
    /** A stream that says what the test has it say and notes what it is told. */
    private static final class NotingStream implements StreamReload.Stream {
        boolean stillMade = true;
        long inWindowMs;
        long windowStartMs;
        StreamReload.Listed listed;
        /** "live", or the place moved to, in the order they were told. */
        final List<String> orders = new ArrayList<>();
        final List<String> said = new ArrayList<>();

        @Override public boolean stillMade() { return stillMade; }

        @Override public long inWindowMs() { return inWindowMs; }

        @Override public long windowStartMs() { return windowStartMs; }

        @Override public StreamReload.Listed listed() { return listed; }

        @Override public void toLive() { orders.add("live"); }

        @Override public void to(long placeMs) {
            orders.add(Long.toString(placeMs));
            inWindowMs = placeMs;
        }

        @Override public void say(String decided) { said.add(decided); }
    }

    private final StreamClock clock = new StreamClock();
    private final NotingStream stream = new NotingStream();
    private final StreamReload reload = new StreamReload(clock, stream);

    /** A playlist of {@code pieces} of 4 s whose first has the number {@code first}. */
    private static StreamReload.Listed playlist(long first, int pieces, boolean forGood) {
        long[] starts = new long[pieces + 1];
        for (int i = 0; i <= pieces; i++) starts[i] = 4_000L * i;
        return new StreamReload.Listed(new Object(), first, starts, forGood);
    }

    /** The player stands at a place of the playlist it read last, and its sender reads it. */
    private long standsAt(StreamReload.Listed listed, long inWindowMs, long windowStartMs) {
        stream.listed = listed;
        stream.inWindowMs = inWindowMs;
        stream.windowStartMs = windowStartMs;
        return clock.told(inWindowMs, windowStartMs);
    }

    @Test public void aFileIsLoadedAgainFromThePlaceItsPlayerKept() {
        stream.stillMade = false;
        standsAt(null, 19_037, 0);
        reload.again();
        reload.listed();
        reload.ready();
        assertEquals(Collections.emptyList(), stream.orders);
        assertEquals(Collections.emptyList(), stream.said);
        assertFalse(clock.isLost());
        assertEquals(19_037, clock.told(19_037, 0));
    }

    /**
     * The trial of the bench: a stream that drops no piece, watched 46.9 s in while the
     * stream was at 2 min 20 s. It was sent to where the stream is now, and its viewer
     * was shown 2 min 35 s for the 50.9 s its sender read.
     */
    @Test public void aStreamThatDropsNoPieceIsLoadedAgainFromThePlaceItsPlayerKept() {
        assertEquals(46_920, standsAt(playlist(0, 35, true), 46_920, 0));
        reload.again();
        assertEquals("told nothing before it loads", Collections.emptyList(), stream.orders);
        assertTrue(clock.isLost());
        // Its network is still away two seconds later: the same.
        reload.again();
        assertEquals(Collections.emptyList(), stream.orders);

        // The network is back; nine pieces were made meanwhile.
        stream.listed = playlist(0, 44, true);
        reload.listed();
        assertEquals("it is where it must go on", Collections.emptyList(), stream.orders);
        assertEquals(1, stream.said.size());
        assertTrue(stream.said.get(0), stream.said.get(0).contains("goes on from there"));
        reload.ready();
        assertEquals(46_920, clock.told(46_920, 0));
        assertEquals(47_920, clock.told(47_920, 0));
    }

    /**
     * The first trial of the bench: a stream that keeps three pieces of 4 s, left 30 s
     * without its server. Loaded again from the place its player kept, it was read at
     * 10.9 s after 26.9 s and played one second from the last piece made.
     */
    @Test public void aStreamThatDroppedThePieceGoesOnFromWhereTheStreamIsNow() {
        assertEquals(26_906, standsAt(playlist(4, 3, false), 10_906, 16_000));
        reload.again();
        assertEquals(Arrays.asList("live"), stream.orders);
        // media3 tells of the playlist it had while it loads: that is not the one.
        reload.listed();
        assertEquals(Arrays.asList("live"), stream.orders);
        // Told again, the network still away: it has not moved yet.
        reload.again();
        assertEquals(Arrays.asList("live", "live"), stream.orders);

        standsAt(playlist(12, 3, false), 1_000, 0);
        assertEquals(26_906, clock.told(1_000, 0));
        reload.listed();
        assertEquals("it stays where the stream is now", Arrays.asList("live", "live"),
                stream.orders);
        assertEquals(1, stream.said.size());
        assertTrue(stream.said.get(0), stream.said.get(0).contains("no longer lists"));
        reload.ready();
        assertEquals(26_906, clock.told(1_000, 0));
        assertEquals(27_906, clock.told(2_000, 0));
    }

    /**
     * A stream that keeps its last fifteen pieces, a minute of it, dropped five of them
     * during a wait of twenty seconds: the piece its player stood at is still listed,
     * and nothing of the video is passed over.
     */
    @Test public void aStreamThatStillListsThePieceGoesOnAtThatPiece() {
        assertEquals(446_920, standsAt(playlist(100, 15, false), 46_920, 400_000));
        reload.again();
        assertEquals(Arrays.asList("live"), stream.orders);

        // media3 counts the playlist it reads now from a start of its own.
        standsAt(playlist(105, 15, false), 48_000, 0);
        reload.listed();
        assertEquals(Arrays.asList("live", "26920"), stream.orders);
        assertTrue(stream.said.get(0), stream.said.get(0).contains("goes on from there"));
        assertEquals("its sender reads no other place meanwhile", 446_920,
                clock.told(26_920, 0));
        reload.ready();
        assertEquals(446_920, clock.told(26_920, 0));
        assertEquals(447_920, clock.told(27_920, 0));
    }

    /**
     * The trial of the bench where the network came back in two steps: the playlist was
     * read anew, and the pieces did not come yet. media3 failed again before it was
     * ready, and the stream was sent to where it is now: 1 min 53 s passed over.
     */
    @Test public void aStreamThatDropsNoPieceAndFailsAgainAfterItsPlaylistWasReadStaysAtItsPiece() {
        standsAt(playlist(0, 35, true), 46_920, 0);
        reload.again();
        stream.listed = playlist(0, 44, true);
        reload.listed();
        reload.again();
        stream.listed = playlist(0, 47, true);
        reload.listed();
        assertEquals(Collections.emptyList(), stream.orders);
        assertEquals(2, stream.said.size());
        assertTrue(stream.said.get(1), stream.said.get(1).contains("goes on from there"));
    }

    /** The same with a stream that keeps a minute of it: the piece is found again. */
    @Test public void aStreamThatStillListsThePieceAndFailsAgainGoesOnAtThatPiece() {
        standsAt(playlist(100, 15, false), 46_920, 400_000);
        reload.again();
        standsAt(playlist(105, 15, false), 48_000, 0);
        reload.listed();
        reload.again();
        // media3 tells of the playlist it had while it loads: that is not the one.
        reload.listed();
        stream.listed = playlist(106, 15, false);
        reload.listed();
        assertEquals(Arrays.asList("live", "26920", "live", "22920"), stream.orders);
        assertEquals(446_920, clock.told(22_920, 0));
    }

    /** One that said it drops no piece, and was started anew: its numbers begin again. */
    @Test public void aStreamThatDropsNoPieceButListsItNoLongerGoesOnFromWhereItIsNow() {
        standsAt(playlist(100, 15, true), 46_920, 0);
        reload.again();
        assertEquals(Collections.emptyList(), stream.orders);
        stream.listed = playlist(0, 6, true);
        reload.listed();
        assertEquals(Arrays.asList("live"), stream.orders);
    }

    /** media3 tells of a playlist at every reading of it: only the first one moves. */
    @Test public void aPlaylistReadLaterMovesNothing() {
        standsAt(playlist(100, 15, false), 46_920, 0);
        reload.again();
        stream.listed = playlist(105, 15, false);
        reload.listed();
        stream.listed = playlist(106, 15, false);
        reload.listed();
        assertEquals(Arrays.asList("live", "26920"), stream.orders);
        assertEquals(1, stream.said.size());
    }

    /**
     * The player was ready before any playlist was told of: the playlists of a stream
     * that plays must not send it back to a piece of long ago.
     */
    @Test public void aStreamThatPlaysAgainIsMovedByNoPlaylistReadAfterwards() {
        standsAt(playlist(100, 15, false), 46_920, 0);
        reload.again();
        reload.ready();
        stream.listed = playlist(105, 15, false);
        reload.listed();
        assertEquals(Arrays.asList("live"), stream.orders);
        assertEquals(Collections.emptyList(), stream.said);
    }

    /** Paused until its piece left the playlist, or a stream media3 lists no pieces of. */
    @Test public void aStreamWhosePlayerStoodAtNoPieceIsLoadedFromWhereTheStreamIsNow() {
        standsAt(playlist(100, 3, false), -2_000, 0);
        reload.again();
        assertEquals(Arrays.asList("live"), stream.orders);
        assertEquals(1, stream.said.size());
        stream.listed = playlist(110, 3, false);
        reload.listed();
        assertEquals(Arrays.asList("live"), stream.orders);
        assertEquals(1, stream.said.size());

        NotingStream bare = new NotingStream();
        new StreamReload(new StreamClock(), bare).again();
        assertEquals(Arrays.asList("live"), bare.orders);
    }

    /**
     * A stream that already starts again, its piece gone while it was paused, and then
     * loses its network: the place media3 has is the one it was sent to, not a piece.
     */
    @Test public void aStreamThatAlreadyStartsAgainIsSentToWhereTheStreamIsNow() {
        standsAt(playlist(100, 3, true), 2_000, 0);
        clock.startsAgain(2_000, 0);
        reload.again();
        assertEquals(Arrays.asList("live"), stream.orders);
        stream.listed = playlist(100, 4, true);
        reload.listed();
        assertEquals(Arrays.asList("live"), stream.orders);
    }
}
