package tv.mooncast.receiver.music;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class OverHomeTest {
    /** A viewer who left the screen, the home screen of the app in front: the screen comes. */
    @Test public void theScreenComesOverTheHomeScreenOnceItWasLeft() {
        assertTrue(OverHome.screenInsteadOfCard(true, true, false, false));
    }

    /** Each of the four keeps the card, or nothing, from becoming the screen. */
    @Test public void eachConditionKeepsTheScreenAway() {
        assertFalse("never left: the screen is up or on its way",
                OverHome.screenInsteadOfCard(false, true, false, false));
        assertFalse("another app in front: the card is laid over it",
                OverHome.screenInsteadOfCard(true, false, false, false));
        assertFalse("the screen lent to the video of the sender",
                OverHome.screenInsteadOfCard(true, true, true, false));
        assertFalse("a video or a photo holds the screen",
                OverHome.screenInsteadOfCard(true, true, false, true));
    }

    /**
     * Opened while the music plays: the screen comes in front when the viewer left it, when
     * it was asked for and never came, or when it is up; nothing covers the session.
     */
    @Test public void theScreenComesAsTheAppIsOpenedWhileTheMusicPlays() {
        assertTrue("left", OverHome.screenAsOpened(true, false, false, true, false, false));
        assertTrue("never came", OverHome.screenAsOpened(true, false, false, false, true, false));
        assertTrue("up", OverHome.screenAsOpened(true, false, false, false, false, true));
        assertFalse("none was asked for: between two sounds",
                OverHome.screenAsOpened(true, false, false, false, false, false));
        assertFalse("no music", OverHome.screenAsOpened(false, false, false, true, true, true));
        assertFalse("lent to the video of the sender",
                OverHome.screenAsOpened(true, true, false, true, true, true));
        assertFalse("a video or a photo holds the screen",
                OverHome.screenAsOpened(true, false, true, true, true, true));
    }
}
