package tv.mooncast.receiver.music;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public final class TrackTimeTest {
    @Test public void aTimeIsWrittenInMinutesAndSeconds() {
        assertEquals("0:00", TrackTime.format(0));
        assertEquals("0:07", TrackTime.format(7_428));
        assertEquals("18:42", TrackTime.format(1_122_000));
    }

    @Test public void anHourOrMoreShowsItsHours() {
        assertEquals("1:02:03", TrackTime.format(3_723_000));
    }

    @Test public void anUnknownTimeIsNotWritten() {
        assertEquals("", TrackTime.format(-1));
    }
}
