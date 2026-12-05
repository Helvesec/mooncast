package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Where the pictures of a session go while a video of its own sender covers it. */
public class PictureScreenTest {
    private static final long LIMIT_NS = 10_000_000_000L;
    private static final String PARKING = "parking";

    private int made;
    private int released;
    private final PictureScreen<String> screen = new PictureScreen<>(
            new PictureScreen.Parking<String>() {
                @Override public String surface() {
                    made++;
                    return PARKING;
                }

                @Override public void release() {
                    released++;
                }
            }, LIMIT_NS);

    @Test public void theFirstPictureOfASessionWaitsForItsScreen() {
        assertEquals(PictureScreen.Step.WAIT, screen.next(false, 0));

        screen.up("mirror");

        assertEquals(PictureScreen.Step.DECODE, screen.next(false, 0));
        assertEquals("mirror", screen.target());
        assertTrue(screen.shows("mirror"));
    }

    @Test public void aCoveredSessionDecodesItsPicturesAndShowsThemToNobody() {
        screen.up("mirror");

        assertTrue(screen.lend(true, 1));

        assertEquals(PictureScreen.Step.DECODE, screen.next(true, 2));
        assertEquals(PARKING, screen.target());
        assertFalse(screen.shows(PARKING));
        assertFalse("nor on its screen, should a decoder still draw there",
                screen.shows("mirror"));
        // Its screen goes away under what covers it: nothing waits for it.
        screen.gone("mirror");
        assertEquals(PictureScreen.Step.DECODE, screen.next(true, 3));
        assertFalse("told twice, it changes nothing", screen.lend(true, 4));
    }

    @Test public void aSessionCoveredBeforeItsFirstPictureDecodesWithoutAScreen() {
        screen.lend(true, 1);

        assertEquals(PictureScreen.Step.DECODE, screen.next(false, 2));
        assertEquals(PARKING, screen.target());
    }

    @Test public void theDecoderStaysWhereItIsUntilTheScreenIsBack() {
        screen.up("mirror");
        screen.lend(true, 1);
        screen.gone("mirror");

        assertTrue(screen.lend(false, 1_000));

        // The mirror screen takes a moment to come back in front.
        assertEquals(PictureScreen.Step.DECODE, screen.next(true, 2_000));
        assertEquals(PARKING, screen.target());
        assertFalse(screen.shows(PARKING));
        screen.up("mirror again");
        assertEquals("mirror again", screen.target());
        assertTrue(screen.shows("mirror again"));
        assertEquals(PictureScreen.Step.DECODE, screen.next(true, 3_000));
    }

    @Test public void aScreenThatDoesNotComeBackIsGivenUpAtTheLimit() {
        screen.up("mirror");
        screen.lend(true, 1);
        screen.gone("mirror");
        screen.lend(false, 1_000);

        assertEquals(PictureScreen.Step.DECODE, screen.next(true, 1_000 + LIMIT_NS));
        assertEquals(PictureScreen.Step.GIVE_UP, screen.next(true, 1_001 + LIMIT_NS));
        // Without a decoder at work the session waits as for a first screen.
        assertEquals(PictureScreen.Step.WAIT, screen.next(false, 1_001 + LIMIT_NS));
    }

    @Test public void theScreenThatStayedUpShowsThePicturesAgainAtOnce() {
        screen.up("mirror");
        screen.lend(true, 1);

        screen.lend(false, 2);

        assertEquals("mirror", screen.target());
        assertTrue(screen.shows("mirror"));
    }

    @Test public void theFirstPictureShownAfterTheReturnTellsHowLongItTook() {
        screen.up("mirror");
        assertEquals("a session nothing covered has no return to time", -1,
                screen.shownSinceReturn(5));
        screen.lend(true, 10);
        assertEquals(-1, screen.shownSinceReturn(20));

        screen.lend(false, 1_000);

        assertEquals(250, screen.shownSinceReturn(1_250));
        assertEquals("once", -1, screen.shownSinceReturn(1_300));
        // A session that ends before it showed a picture again says nothing to the next.
        screen.lend(true, 2_000);
        screen.lend(false, 3_000);
        screen.sessionChanged();
        assertEquals(-1, screen.shownSinceReturn(3_500));
    }

    @Test public void theParkingIsMadeWhenNeededAndLetGoWithTheSession() {
        screen.up("mirror");
        assertEquals("mirror", screen.target());
        assertEquals("a session nothing covers needs none", 0, made);

        screen.lend(true, 1);
        screen.target();
        assertEquals(1, made);
        screen.sessionChanged();

        assertEquals(1, released);
        assertFalse("the next session is covered by nothing", screen.lent());
        assertEquals("and waits for a screen of its own", PictureScreen.Step.WAIT,
                screen.next(false, 2));
    }
}
