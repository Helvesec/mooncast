package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class StartPositionTest {
    @Test public void theSecondsWinWhenBothAreGivenAsSafariDoes() {
        // The two values Safari 26.5 sent for a video of 24 s; a share alone would give 14470.
        assertEquals(14_470, StartPosition.millis(14.469877633, 0.6029115319252014, 24_000));
        // Seconds and share that disagree: the seconds are taken.
        assertEquals(5_000, StartPosition.millis(5, 0.5, 60_000));
    }

    @Test public void theSecondsNeedNoDuration() {
        assertEquals(11_327, StartPosition.millis(11.327127172, 0.47196364402770996, 0));
        assertEquals(11_327, StartPosition.millis(11.327127172, 0.47196364402770996, -1));
    }

    @Test public void theShareIsTakenOfTheDurationWhenNoSecondsAreGiven() {
        assertEquals(15_000, StartPosition.millis(Double.NaN, 0.25, 60_000));
        assertEquals(60_000, StartPosition.millis(Double.NaN, 1, 60_000));
    }

    @Test public void aShareMeansNothingWithoutADuration() {
        assertEquals(0, StartPosition.millis(Double.NaN, 0.25, 0));
        assertEquals(0, StartPosition.millis(Double.NaN, 0.25, -1));
    }

    @Test public void nothingGivenStartsAtTheBeginning() {
        assertEquals(0, StartPosition.millis(Double.NaN, 0, 60_000));
        assertEquals(0, StartPosition.millis(0, 0.5, 60_000));
    }

    @Test public void aStartPastTheEndIsTheEnd() {
        assertEquals(60_000, StartPosition.millis(75, 0, 60_000));
    }

    @Test public void numbersNoPlayerCanUseAreTakenAsAbsent() {
        assertEquals(0, StartPosition.millis(Double.POSITIVE_INFINITY, 0, 60_000));
        assertEquals(0, StartPosition.millis(-3, 0, 60_000));
        assertEquals(0, StartPosition.millis(Double.NaN, Double.NaN, 60_000));
        assertEquals(0, StartPosition.millis(Double.NaN, 1.5, 60_000));
        assertEquals(30_000, StartPosition.millis(-3, 0.5, 60_000));
    }
}
