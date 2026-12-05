package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** How the times of a video are written on the screen: as the HUD of the reference layout writes them. */
public class ScreenTimesTest {
    /** Two digits of minutes and two of seconds, as "00:19". */
    @Test public void aTimeUnderAnHourIsToldInTwoDigitsOfMinutesAndOfSeconds() {
        assertEquals("00:00", ScreenTimes.played(0, 45_000));
        assertEquals("00:07", ScreenTimes.played(7_000, 45_000));
        assertEquals("00:45", ScreenTimes.length(45_000));
        assertEquals("02:15", ScreenTimes.played(135_000, 634_000));
        assertEquals("10:34", ScreenTimes.length(634_000));
        assertEquals("12:34", ScreenTimes.played(754_000, 3_599_000));
        assertEquals("59:59", ScreenTimes.length(3_599_000));
    }

    /** A second that is begun is not counted: 7.999 s is still the seventh second. */
    @Test public void aSecondIsShownOnceItIsOver() {
        assertEquals("00:07", ScreenTimes.played(7_999, 45_000));
        assertEquals("00:08", ScreenTimes.played(8_000, 45_000));
        assertEquals("00:44", ScreenTimes.length(44_900));
    }

    /**
     * From an hour on a time takes its hours, as "1:02:06", and not before: the time
     * played of a video of an hour and a half is "00:07" at its seventh second, as
     * the reference layout writes each time on its own.
     */
    @Test public void aTimeOfAnHourOrMoreIsToldWithItsHours() {
        assertEquals("1:30:00", ScreenTimes.length(5_400_000));
        assertEquals("00:07", ScreenTimes.played(7_000, 5_400_000));
        assertEquals("59:59", ScreenTimes.played(3_599_999, 5_400_000));
        assertEquals("1:00:00", ScreenTimes.played(3_600_000, 5_400_000));
        assertEquals("1:02:03", ScreenTimes.played(3_723_000, 5_400_000));
        assertEquals("1:00:00", ScreenTimes.length(3_600_000));
        assertEquals("10:00:00", ScreenTimes.length(36_000_000));
    }

    /** A stream without an end has no length: its time takes its hours when it reaches them. */
    @Test public void aStreamWithoutLengthIsToldByItsOwnTime() {
        assertEquals("00:07", ScreenTimes.played(7_000, 0));
        assertEquals("59:59", ScreenTimes.played(3_599_999, 0));
        assertEquals("1:00:00", ScreenTimes.played(3_600_000, -1));
    }

    /** What a player says for a moment after a move, or at the very end. */
    @Test public void aPositionOutsideTheVideoIsBroughtBackIntoIt() {
        assertEquals("00:00", ScreenTimes.played(-250, 45_000));
        assertEquals("00:45", ScreenTimes.played(45_180, 45_000));
        assertEquals("00:00", ScreenTimes.length(-1));
        assertEquals(0, ScreenTimes.thousandths(-250, 45_000));
        assertEquals(1000, ScreenTimes.thousandths(45_180, 45_000));
    }

    @Test public void theProgressIsAShareOfTheLength() {
        assertEquals(0, ScreenTimes.thousandths(0, 45_000));
        assertEquals(500, ScreenTimes.thousandths(22_500, 45_000));
        assertEquals(333, ScreenTimes.thousandths(15_000, 45_000));
        assertEquals(0, ScreenTimes.thousandths(15_000, 0));
        // No overflow for a day of video.
        assertEquals(999, ScreenTimes.thousandths(86_399_000, 86_400_000));
    }

    /**
     * The card of a sound without pictures is no part of the HUD and keeps its times as they
     * were: the time played in the form of the length, minutes on one digit at the least.
     */
    @Test public void aSoundKeepsTheTimesOfItsBar() {
        assertEquals("0:00", ScreenTimes.soundPlayed(0, 45_000));
        assertEquals("0:07", ScreenTimes.soundPlayed(7_999, 45_000));
        assertEquals("0:45", ScreenTimes.soundLength(45_000));
        assertEquals("12:34", ScreenTimes.soundPlayed(754_000, 3_599_000));
        assertEquals("1:30:00", ScreenTimes.soundLength(5_400_000));
        assertEquals("0:00:07", ScreenTimes.soundPlayed(7_000, 5_400_000));
        assertEquals("1:02:03", ScreenTimes.soundPlayed(3_723_000, 5_400_000));
        assertEquals("1:00:00", ScreenTimes.soundPlayed(3_600_000, -1));
        assertEquals("0:00", ScreenTimes.soundPlayed(-250, 45_000));
        assertEquals("0:45", ScreenTimes.soundPlayed(45_180, 45_000));
    }
}
