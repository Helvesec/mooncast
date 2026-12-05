package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SessionScreenTest {
    private static final class FakeScreen implements ReceiverService.Screen {
        int ended;
        int width;
        int height;

        @Override public void onPictureSize(int pictureWidth, int pictureHeight) {
            width = pictureWidth;
            height = pictureHeight;
        }

        @Override public void onSessionEnded() {
            ended++;
        }
    }

    @Test public void aSessionAsksForAScreenWhenItHasPicturesAndKeepsTheOneThatAttaches() {
        SessionScreen screens = new SessionScreen();
        FakeScreen screen = new FakeScreen();
        screens.onSessionOpened();
        assertTrue(screens.onPictureSize(1920, 1080));
        assertTrue(screens.attach(screen));
        assertEquals(1920, screen.width);
        screens.onSessionClosed();
        assertEquals(1, screen.ended);
    }

    @Test public void aSessionThatOnlyCarriesSoundAsksForNoScreen() {
        SessionScreen screens = new SessionScreen();
        screens.onSessionOpened();
        // Nothing but the opening and the end: no picture size was ever announced.
        screens.onSessionClosed();
        assertFalse(screens.onPictureSize(1920, 1080));
    }

    @Test public void aScreenIsAskedForOncePerSession() {
        SessionScreen screens = new SessionScreen();
        screens.onSessionOpened();
        assertTrue(screens.onPictureSize(1920, 1080));
        // The decoder states the size again, exact to the pixel, before the screen is up.
        assertFalse(screens.onPictureSize(1920, 1080));
        screens.onSessionClosed();
        screens.onSessionOpened();
        assertTrue(screens.onPictureSize(1920, 540));
    }

    @Test public void aScreenWithoutASessionIsSentAway() {
        SessionScreen screens = new SessionScreen();
        assertFalse(screens.attach(new FakeScreen()));
        screens.onSessionOpened();
        screens.onSessionClosed();
        assertFalse(screens.attach(new FakeScreen()));
    }

    @Test public void aSessionThatOpensWhileThePreviousScreenIsClosingGetsItsOwnScreen() {
        SessionScreen screens = new SessionScreen();
        FakeScreen first = new FakeScreen();
        screens.onSessionOpened();
        screens.attach(first);
        screens.onSessionClosed();
        // The first screen was told to close but the system has not taken it down yet.
        screens.onSessionOpened();
        assertTrue(screens.onPictureSize(1920, 1080));
        FakeScreen second = new FakeScreen();
        assertTrue(screens.attach(second));
        // The first screen finally goes: that is not the user leaving the new session.
        assertFalse(screens.detach(first, true));
        assertEquals(1920, second.width);
        assertEquals(0, first.width);
        screens.onSessionClosed();
        assertEquals(1, first.ended);
        assertEquals(1, second.ended);
    }

    @Test public void leavingTheScreenEndsTheSessionButAScreenClosingByItselfDoesNot() {
        SessionScreen screens = new SessionScreen();
        FakeScreen screen = new FakeScreen();
        screens.onSessionOpened();
        screens.attach(screen);
        assertFalse(screens.detach(screen, false));
        screens.attach(screen);
        assertTrue(screens.detach(screen, true));
        // Once detached, it has nothing more to end.
        assertFalse(screens.detach(screen, true));
    }

    @Test public void aSenderTakingOverKeepsTheScreenThatIsUp() {
        SessionScreen screens = new SessionScreen();
        FakeScreen screen = new FakeScreen();
        screens.onSessionOpened();
        screens.attach(screen);
        screens.onSessionOpened();
        assertFalse(screens.onPictureSize(1280, 720));
        assertEquals(0, screen.ended);
        assertEquals(1280, screen.width);
    }

    @Test public void aScreenThatAttachesLateIsToldThePictureSize() {
        SessionScreen screens = new SessionScreen();
        screens.onSessionOpened();
        screens.onPictureSize(1170, 2532);
        FakeScreen screen = new FakeScreen();
        screens.attach(screen);
        assertEquals(1170, screen.width);
        assertEquals(2532, screen.height);
    }

    @Test public void aNewSessionForgetsThePictureSizeOfThePreviousOne() {
        SessionScreen screens = new SessionScreen();
        screens.onSessionOpened();
        screens.onPictureSize(1170, 2532);
        screens.onSessionClosed();
        screens.onSessionOpened();
        FakeScreen screen = new FakeScreen();
        screens.attach(screen);
        assertEquals(0, screen.width);
    }

    @Test public void theScreenOfACoveredSessionWaitsUnderWhatCoversIt() {
        SessionScreen screens = new SessionScreen();
        FakeScreen screen = new FakeScreen();
        screens.onSessionOpened();
        screens.onPictureSize(498, 1080);
        screens.attach(screen);
        assertFalse("a screen that stops is left, as a rule", screens.staysUnder(screen));

        screens.onLent();

        assertTrue(screens.staysUnder(screen));
        assertFalse("another screen than the one of the session does not",
                screens.staysUnder(new FakeScreen()));
        // The media screen closed: the one that waited is asked back in front.
        assertTrue(screens.onReturned());
        assertFalse("and is left again when it stops after that", screens.staysUnder(screen));
        assertEquals(0, screen.ended);
    }

    @Test public void theScreenThatIsVisibleAgainIsNotAskedBack() {
        SessionScreen screens = new SessionScreen();
        FakeScreen screen = new FakeScreen();
        screens.onSessionOpened();
        screens.onPictureSize(498, 1080);
        screens.attach(screen);
        screens.onLent();
        screens.staysUnder(screen);

        screens.onVisible(screen);

        assertFalse(screens.onReturned());
    }

    @Test public void noScreenIsOpenedOverWhatCoversTheSession() {
        SessionScreen screens = new SessionScreen();
        screens.onSessionOpened();
        screens.onLent();

        assertFalse(screens.onPictureSize(498, 1080));
        assertTrue("it is opened when the screen is given back", screens.onReturned());
        assertFalse(screens.onPictureSize(498, 1080));
    }

    @Test public void aScreenTheSystemDestroyedUnderTheCoverIsOpenedAgainAtTheReturn() {
        SessionScreen screens = new SessionScreen();
        FakeScreen screen = new FakeScreen();
        screens.onSessionOpened();
        screens.onPictureSize(498, 1080);
        screens.attach(screen);
        screens.onLent();
        screens.staysUnder(screen);

        assertFalse("that is not its viewer leaving", screens.detach(screen, false));

        assertTrue(screens.onReturned());
    }

    @Test public void aSessionWithoutPicturesAsksForNoScreenAtTheReturn() {
        SessionScreen screens = new SessionScreen();
        screens.onSessionOpened();
        screens.onLent();

        assertFalse(screens.onReturned());
    }

    @Test public void theSessionThatClosesUnderTheCoverClosesItsScreen() {
        SessionScreen screens = new SessionScreen();
        FakeScreen screen = new FakeScreen();
        screens.onSessionOpened();
        screens.onPictureSize(498, 1080);
        screens.attach(screen);
        screens.onLent();
        screens.staysUnder(screen);

        screens.onSessionClosed();

        assertEquals(1, screen.ended);
        assertFalse("nothing is given back to a session that is over", screens.onReturned());
    }
}
