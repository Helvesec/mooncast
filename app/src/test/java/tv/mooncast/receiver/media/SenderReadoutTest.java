package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import tv.mooncast.receiver.airplay.PlaybackState;

public class SenderReadoutTest {
    private static PlaybackState playingAt(double seconds) {
        return PlaybackState.builder().duration(45).position(seconds).rate(1).readyToPlay(true)
                .buffer(false, false, true).seekable(0, 45).build();
    }

    /** What a player states while it loads: a position, and nothing else it knows. */
    private static PlaybackState loadingAt(long millis) {
        return new PlayerProgress(1).state(millis, -1, 0);
    }

    @Test public void nothingAskedReadsNotReady() {
        assertSame(PlaybackState.NOT_READY, new SenderReadout().read());
    }

    @Test public void aVideoIsReadAtItsStartFromTheMomentItIsAskedFor() {
        SenderReadout readout = new SenderReadout();
        readout.videoAsked(32.551336479, 0.7233630418777466);
        PlaybackState read = readout.read();
        assertEquals(32.551, read.positionSeconds, 0);
        // Not ready, and no duration: Safari bounds the start it asks for by one it reads.
        assertFalse(read.readyToPlay);
        assertEquals(0, read.rate, 0);
        assertEquals(0, read.durationSeconds, 0);
    }

    @Test public void theSenderReadsWhatThePlayerLastReported() {
        SenderReadout readout = new SenderReadout();
        int video = readout.videoAsked(Double.NaN, 0);
        readout.reported(video, playingAt(3));
        readout.reported(video, playingAt(3.25));
        assertEquals(3.25, readout.read().positionSeconds, 0);
        assertTrue(readout.read().readyToPlay);
    }

    @Test public void aMoveIsReadFromTheMomentItIsAskedFor() {
        SenderReadout readout = new SenderReadout();
        int video = readout.videoAsked(Double.NaN, 0);
        readout.reported(video, playingAt(7.5));
        readout.moveAsked(22.467777);
        PlaybackState read = readout.read();
        assertEquals(22.467777, read.positionSeconds, 0);
        // Everything but the position is still what the player said.
        assertEquals(45, read.durationSeconds, 0);
        assertEquals(1, read.rate, 0);
        assertTrue(read.readyToPlay);
        assertEquals(1, read.seekableRanges.size());
        // A report the player made before it took the move up does not bring it back.
        readout.reported(video, playingAt(7.75));
        assertEquals(22.467777, readout.read().positionSeconds, 0);
    }

    @Test public void onceThePlayerHasTheMoveItsOwnPositionIsRead() {
        SenderReadout readout = new SenderReadout();
        int video = readout.videoAsked(Double.NaN, 0);
        readout.reported(video, playingAt(7.5));
        readout.moveAsked(60);
        readout.moveHanded(video, 60, playingAt(45));
        // The player held the move back to the end of the video.
        assertEquals(45, readout.read().positionSeconds, 0);
    }

    @Test public void aMoveHandedToAPlayerThatStillLoadsIsReadAtOnce() {
        SenderReadout readout = new SenderReadout();
        PendingStart start = new PendingStart(30, 0.6667);
        int video = readout.videoAsked(30, 0.6667);
        readout.reported(video, loadingAt(start.whileLoading()));
        readout.moveAsked(12);
        assertEquals(12, readout.read().positionSeconds, 0);
        // The player cannot move yet: it keeps the position for when it has loaded.
        start.moveTo(12_000);
        readout.moveHanded(video, 12, loadingAt(start.whileLoading()));
        assertEquals(12, readout.read().positionSeconds, 0);
        assertFalse(readout.read().readyToPlay);
    }

    @Test public void theLaterOfTwoMovesAskedInARowIsRead() {
        SenderReadout readout = new SenderReadout();
        int video = readout.videoAsked(Double.NaN, 0);
        readout.reported(video, playingAt(5));
        readout.moveAsked(20);
        readout.moveAsked(25);
        // The player gets the first one while the second is on its way.
        readout.moveHanded(video, 20, playingAt(20));
        assertEquals(25, readout.read().positionSeconds, 0);
        readout.moveHanded(video, 25, playingAt(25));
        assertEquals(25, readout.read().positionSeconds, 0);
        readout.reported(video, playingAt(25.25));
        assertEquals(25.25, readout.read().positionSeconds, 0);
    }

    @Test public void aMoveNoPlayerTookChangesNothing() {
        SenderReadout readout = new SenderReadout();
        int first = readout.videoAsked(Double.NaN, 0);
        readout.reported(first, playingAt(44));
        readout.videoGone(first);
        readout.moveAsked(10);
        readout.moveHanded(0, 10, null);
        assertSame(PlaybackState.NOT_READY, readout.read());
        // Nor does the move a replaced player took, when it comes after the next video.
        int second = readout.videoAsked(5, 0);
        readout.moveHanded(first, 10, playingAt(10));
        assertEquals(5, readout.read().positionSeconds, 0);
        readout.videoGone(second);
    }

    @Test public void aNewVideoForgetsTheMoveAskedOfTheOneBefore() {
        SenderReadout readout = new SenderReadout();
        readout.videoAsked(Double.NaN, 0);
        readout.moveAsked(40);
        readout.videoAsked(5, 0);
        assertEquals(5, readout.read().positionSeconds, 0);
    }

    /**
     * What the held start of a video goes by: how often its sender has read it as one
     * that still loads. The first reading comes within milliseconds of the request, when
     * no player may exist yet, and counts.
     */
    @Test public void theReadingsOfAVideoThatStillLoadsAreCounted() {
        SenderReadout readout = new SenderReadout();
        // Nothing asked for: nothing to count.
        readout.read();
        assertEquals(0, readout.loadingReads(0));

        int video = readout.videoAsked(Double.NaN, 0);
        assertEquals(0, readout.loadingReads(video));
        readout.read();
        assertEquals(1, readout.loadingReads(video));
        readout.reported(video, loadingAt(0));
        readout.read();
        assertEquals(2, readout.loadingReads(video));
        // Read right after a move asked for while it loads: still a video that loads.
        readout.moveAsked(12);
        assertFalse(readout.read().readyToPlay);
        assertEquals(3, readout.loadingReads(video));
        // Once it is ready its readings are no longer of a loading.
        readout.reported(video, playingAt(1));
        readout.read();
        readout.read();
        assertEquals(3, readout.loadingReads(video));
    }

    @Test public void theReadingsOfOneVideoAreNotThoseOfTheNext() {
        SenderReadout readout = new SenderReadout();
        int first = readout.videoAsked(Double.NaN, 0);
        readout.read();
        readout.read();
        int second = readout.videoAsked(Double.NaN, 0);
        assertEquals(0, readout.loadingReads(second));
        // The player of the first one, still there for a moment, asks under its number.
        assertEquals(0, readout.loadingReads(first));
        readout.read();
        assertEquals(1, readout.loadingReads(second));
        assertEquals(0, readout.loadingReads(first));
    }

    @Test public void aVideoThatIsGoneReadsNotReady() {
        SenderReadout readout = new SenderReadout();
        int video = readout.videoAsked(Double.NaN, 0);
        readout.reported(video, playingAt(44));
        readout.videoGone(video);
        assertSame(PlaybackState.NOT_READY, readout.read());
    }

    @Test public void theEndOfTheVideoBeforeLeavesTheStartOfTheNextOne() {
        SenderReadout readout = new SenderReadout();
        int first = readout.videoAsked(Double.NaN, 0);
        readout.reported(first, playingAt(40));
        // The sender asks for another video and reads its state 5 ms later. On the main
        // thread the player of the first one is still there: it reports once more, then it
        // is released to make room.
        int second = readout.videoAsked(30, 0.6667);
        readout.reported(first, playingAt(40.25));
        assertEquals(30, readout.read().positionSeconds, 0);
        assertFalse(readout.read().readyToPlay);
        readout.videoGone(first);
        assertEquals(30, readout.read().positionSeconds, 0);
        assertFalse(readout.read().readyToPlay);
        // The player of the second one is heard.
        readout.reported(second, playingAt(30.1));
        assertEquals(30.1, readout.read().positionSeconds, 0);
        readout.videoGone(second);
        assertSame(PlaybackState.NOT_READY, readout.read());
    }

    @Test public void theFirstVideoKeepsItsStartWhileNoPlayerExists() {
        SenderReadout readout = new SenderReadout();
        readout.videoAsked(30, 0);
        // Nothing played before: the presenter still clears what it had, under no number
        // a video ever got.
        readout.videoGone(0);
        assertEquals(30, readout.read().positionSeconds, 0);
    }
}
