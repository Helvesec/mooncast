package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class PendingStartTest {
    @Test public void aLoadingVideoIsReadAtTheSecondsItWillStartAt() {
        // What Safari sent for a video of 45 s it handed over while it played.
        PendingStart start = new PendingStart(32.551336479, 0.7233630418777466);
        assertEquals(32_551, start.whileLoading());
        assertEquals(32_551, start.onceLoaded(45_000));
    }

    @Test public void aShareAloneIsReadAsTheBeginningUntilTheDurationIsKnown() {
        PendingStart start = new PendingStart(Double.NaN, 0.5);
        assertEquals(0, start.whileLoading());
        assertEquals(22_500, start.onceLoaded(45_000));
    }

    @Test public void aMoveAskedWhileLoadingReplacesTheStart() {
        PendingStart start = new PendingStart(30, 0.6667);
        start.moveTo(12_000);
        assertEquals(12_000, start.whileLoading());
        assertEquals(12_000, start.onceLoaded(45_000));
        // To the very beginning too: 0 is a position, not the absence of one.
        start.moveTo(0);
        assertEquals(0, start.whileLoading());
        assertEquals(0, start.onceLoaded(45_000));
    }

    @Test public void aMovePastTheEndStartsAtTheEnd() {
        PendingStart start = new PendingStart(Double.NaN, 0);
        start.moveTo(50_000);
        assertEquals(50_000, start.whileLoading());
        assertEquals(45_000, start.onceLoaded(45_000));
        // A live stream has no end to hold it back.
        assertEquals(50_000, start.onceLoaded(0));
    }
}
