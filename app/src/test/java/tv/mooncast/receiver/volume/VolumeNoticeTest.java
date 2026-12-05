package tv.mooncast.receiver.volume;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

/**
 * When the volume a sender sets is shown, and for how long. Times are in milliseconds; the
 * session opens at 0 unless a test says otherwise.
 */
public class VolumeNoticeTest {
    private final VolumeNotice notice = new VolumeNotice();

    @Before public void openTheSession() {
        notice.opened(0);
    }

    @Test public void aChangeTheSoundOfTheSessionLetsHearIsShownForTwoSeconds() {
        assertTrue(notice.session(-1.875, true, 0, 60_000));

        assertEquals(VolumeShown.of(-1.875), notice.at(60_000));
        assertEquals(15, notice.at(61_999).steps);
        assertNull(notice.at(62_000));
        assertNull(notice.at(62_001));
    }

    /**
     * An iPhone reads the volume as its session opens, is answered 0 dB, and sets nothing
     * before its first key: the session is full until told otherwise.
     */
    @Test public void theFirstKeyOfAnIphoneIsAChangeFromFull() {
        assertTrue(notice.session(-1.875, true, 0, 60_000));
        assertEquals(15, notice.at(60_000).steps);

        VolumeNotice another = new VolumeNotice();
        another.opened(0);
        assertFalse(another.session(0, true, 0, 60_000));
        assertNull(another.at(60_000));
        // Above full is full as well.
        assertFalse(another.session(2, true, 0, 61_000));
        assertNull(another.at(61_000));
    }

    /**
     * What a sender sets before it opens its session, or just after, is the volume it plays
     * at, not a key the viewer pressed: kept, and not shown.
     */
    @Test public void whatIsSetAsTheSessionOpensIsNotShown() {
        assertFalse(notice.session(-15, true, 0, 300));
        assertNull(notice.at(300));
        assertFalse(notice.session(-15, true, 0, VolumeNotice.OPENING_MS - 1));
        assertFalse(notice.session(-16.875, true, 0, VolumeNotice.OPENING_MS - 1));

        assertTrue(notice.session(-15, true, 0, 5_000));
        assertEquals(8, notice.at(5_000).steps);
        assertTrue(notice.session(-16.875, true, 0, 5_500));
        assertEquals(7, notice.at(5_500).steps);
    }

    /**
     * The opening of each session is counted from the hour it opens at, which on the device
     * is the time since it started: never 0, and another hour for each session.
     */
    @Test public void theOpeningOfEachSessionIsCountedFromItsOwnHour() {
        VolumeNotice late = new VolumeNotice();
        late.opened(100_000);
        assertFalse(late.session(-15, true, 0, 100_300));
        assertNull(late.at(100_300));
        assertTrue(late.session(-16.875, true, 0, 102_000));
        assertEquals(7, late.at(102_000).steps);

        late.closed();
        late.opened(200_000);
        assertFalse(late.session(-1.875, true, 0, 200_300));
        assertNull(late.at(200_300));
        assertTrue(late.session(-3.75, true, 0, 202_000));
        assertEquals(14, late.at(202_000).steps);
    }

    /** The value set as the session opens is kept: said again later, it is not a change. */
    @Test public void whatIsSetAsTheSessionOpensIsKept() {
        assertFalse(notice.session(-15, true, 0, 300));
        assertNull(notice.at(300));

        assertFalse(notice.session(-15, true, 0, 5_000));
        assertNull(notice.at(5_000));
    }

    @Test public void aLevelSaidAgainIsNotShownAndKeepsItsTime() {
        assertTrue(notice.session(-15, true, 0, 60_000));

        assertFalse(notice.session(-15, true, 0, 61_000));
        assertEquals(8, notice.at(61_999).steps);
        assertNull(notice.at(62_000));
        // Nor later, once gone; whatever is below the bottom is one and the same silence.
        assertFalse(notice.session(-15, true, 0, 70_000));
        assertNull(notice.at(70_000));
        assertTrue(notice.session(-144, true, 0, 71_000));
        assertFalse(notice.session(-200, true, 0, 75_000));
        assertFalse(notice.session(Double.NaN, true, 0, 76_000));
        assertNull(notice.at(76_000));
    }

    /** A key held sends a step every 220 ms: the level stays up and follows it. */
    @Test public void aKeyHeldKeepsTheLevelUpAndFollowsIt() {
        long at = 60_000;
        for (int i = 1; i <= 10; i++) {
            assertTrue("step " + i, notice.session(-1.875 * i, true, 0, at));
            assertEquals("step " + i, 16 - i, notice.at(at).steps);
            assertEquals("between steps " + i, 16 - i, notice.at(at + 219).steps);
            at += 220;
        }
        long last = at - 220;
        assertEquals(6, notice.at(last + VolumeNotice.SHOWN_MS - 1).steps);
        assertNull(notice.at(last + VolumeNotice.SHOWN_MS));
    }

    /**
     * Under a video of its own sender, the sound of the session is silenced: the change is
     * shown when that video says it follows it.
     */
    @Test public void aChangeNotHeardWaitsForTheVideoThatPlays() {
        assertFalse(notice.session(-1.875, false, 3, 60_000));
        assertNull(notice.at(60_000));

        assertTrue(notice.video(3, 60_000));
        assertEquals(15, notice.at(60_000).steps);
        assertNull(notice.at(62_000));
        // Waited for once only.
        assertFalse(notice.video(3, 63_000));
        assertNull(notice.at(63_000));
    }

    /** The core says the volume of the session again to each video that starts. */
    @Test public void whatIsSaidAgainToAVideoThatStartsIsNotShown() {
        assertFalse(notice.session(-15, false, 0, 10_000));
        assertFalse(notice.video(4, 20_000));
        assertNull(notice.at(20_000));

        assertFalse(notice.session(-16.875, false, 3, 30_000));
        assertFalse(notice.video(4, 30_000));
        assertNull(notice.at(30_000));
    }

    /**
     * The video of another sender does not follow the volume of this session, and says
     * nothing: nothing is shown over it.
     */
    @Test public void theVideoOfAnotherSenderShowsNothing() {
        assertFalse(notice.session(-5, false, 3, 60_000));
        assertNull(notice.at(60_001));

        // The next value ends what the one before waited for.
        assertFalse(notice.session(-6, false, 0, 61_000));
        assertFalse(notice.video(3, 61_000));
        assertNull(notice.at(61_000));
    }

    /** A value said again ends what the change before it waited for, even under the same video. */
    @Test public void aValueSaidAgainEndsTheWaitOfTheChangeBefore() {
        assertFalse(notice.session(-5, false, 3, 60_000));
        assertFalse(notice.session(-5, false, 3, 60_500));

        assertFalse(notice.video(3, 60_500));
        assertNull(notice.at(60_500));
    }

    /**
     * The end of a session is posted from another thread, and may come between a change and
     * the video that follows it: that video shows nothing, and nothing fails.
     */
    @Test public void aChangeNotHeardWaitsNoLongerOnceItsSessionEnds() {
        assertFalse(notice.session(-5, false, 3, 60_000));
        notice.closed();
        assertFalse(notice.video(3, 60_000));
        assertNull(notice.at(60_000));
    }

    /** Nor once another session took over, without an end in between. */
    @Test public void aChangeNotHeardWaitsNoLongerOnceAnotherSessionOpens() {
        assertFalse(notice.session(-5, false, 3, 60_000));
        notice.opened(61_000);
        assertFalse(notice.video(3, 61_000));
        assertNull(notice.at(61_000));
    }

    @Test public void silenceIsZeroStepsAndComingBackIsShown() {
        assertTrue(notice.session(-144, true, 0, 60_000));
        VolumeShown silent = notice.at(60_000);
        assertEquals(0, silent.steps);
        assertTrue(silent.silent());

        assertTrue(notice.session(-18.75, true, 0, 61_000));
        assertEquals(6, notice.at(61_000).steps);
    }

    /** The bottom of the range is silence already: "muted" after it changes nothing. */
    @Test public void fromTheBottomOfTheRangeToMutedIsNotAChange() {
        assertTrue(notice.session(-30, true, 0, 60_000));
        assertTrue(notice.at(60_000).silent());
        assertFalse(notice.session(-144, true, 0, 61_000));
        assertNull(notice.at(62_000));
    }

    /** Heard again, however faintly: a change, drawn as a step. */
    @Test public void aHairAboveTheBottomIsAChangeFromSilence() {
        assertTrue(notice.session(-30, true, 0, 60_000));
        assertTrue(notice.session(-29.999999, true, 0, 61_000));
        assertEquals(1, notice.at(61_000).steps);
    }

    /** The card of a pairing code or of a failure is what the viewer reads then. */
    @Test public void underAnotherCardNothingIsShownAndTheLevelIsKept() {
        assertTrue(notice.session(-1.875, true, 0, 60_000));
        notice.otherCard(true);
        assertNull(notice.at(60_000));

        assertFalse(notice.session(-3.75, true, 0, 61_000));
        assertNull(notice.at(61_000));
        notice.otherCard(false);
        assertNull(notice.at(61_000));
        assertFalse(notice.session(-3.75, true, 0, 62_000));
        assertNull(notice.at(62_000));
        assertTrue(notice.session(-5.625, true, 0, 63_000));
        assertEquals(13, notice.at(63_000).steps);
    }

    @Test public void theEndOfTheSessionTakesTheLevelAwayAndForgetsIt() {
        assertTrue(notice.session(-1.875, true, 0, 60_000));
        notice.closed();
        assertNull(notice.at(60_000));
        assertFalse(notice.session(-5, true, 0, 61_000));
        assertNull(notice.at(61_000));

        notice.opened(100_000);
        assertFalse(notice.session(0, true, 0, 103_000));
        assertTrue(notice.session(-1.875, true, 0, 104_000));
        assertEquals(15, notice.at(104_000).steps);
    }

    /** A sender that takes over from another starts afresh, without an end in between. */
    @Test public void aSessionThatTakesOverStartsFull() {
        assertTrue(notice.session(-15, true, 0, 60_000));
        notice.opened(61_000);
        assertNull(notice.at(61_000));

        assertFalse(notice.session(0, true, 0, 64_000));
        assertTrue(notice.session(-15, true, 0, 65_000));
    }

    /** What is shown goes at the instant it is said to. */
    @Test public void itSaysWhenWhatIsShownGoes() {
        assertTrue(notice.session(-1.875, true, 0, 60_000));
        assertEquals(62_000, notice.endsAtMs());
        assertTrue(notice.session(-3.75, true, 0, 61_000));
        assertEquals(63_000, notice.endsAtMs());
    }
}
