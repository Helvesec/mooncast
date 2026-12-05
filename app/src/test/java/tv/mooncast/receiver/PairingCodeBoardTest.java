package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.junit.Test;

public class PairingCodeBoardTest {
    private static final class FakeScreen implements PairingCodeBoard.Screen {
        String code;
        int gone;

        @Override public void onCode(String shown) {
            code = shown;
        }

        @Override public void onCodeGone() {
            code = null;
            gone++;
        }
    }

    private final java.util.List<String> dismissed = new java.util.ArrayList<>();
    /** What was told of a code being shown, in order. */
    private final java.util.List<Boolean> told = new java.util.ArrayList<>();
    private final PairingCodeBoard board = new PairingCodeBoard(dismissed::add, told::add);
    private final FakeScreen screen = new FakeScreen();

    @Test public void watchingCodesDoesNotUncoverAFailureThatAlreadyHidesTheMusic() {
        boolean[] covered = {true};
        board.watchCover(opaque -> covered[0] = opaque);
        assertTrue("without a code its board owns no coverage", covered[0]);
        board.show("4071");
        assertFalse("a code replacing the failure starts translucent", covered[0]);
        board.attach(screen);
        board.cover(screen, true);
        java.util.List<Boolean> replacement = new java.util.ArrayList<>();
        PairingCodeBoard.Under next = replacement::add;
        board.watchCover(next);
        assertEquals("an existing code reports its actual opacity", List.of(true), replacement);
        board.unwatchCover(next);
        board.hide();
        assertEquals("the old music screen is no longer retained", List.of(true), replacement);
    }

    @Test public void onlyTheCurrentScreensOpaqueFramesCoverTheMusic() {
        java.util.List<Boolean> cover = new java.util.ArrayList<>();
        board.watchCover(cover::add);
        board.show("4071");
        assertEquals(List.of(false), cover);
        board.attach(screen);
        board.cover(screen, false);
        board.cover(screen, true);
        board.cover(new FakeScreen(), false);
        assertEquals(List.of(false, true), cover);
        board.cover(screen, false);
        assertTrue("the departing code remains valid until it leaves", board.showsCode());
        assertEquals(List.of(false, true, false), cover);
    }

    @Test public void anOpaqueCodeServingOrDetachingReleasesItsCoverage() {
        for (boolean serves : new boolean[] {true, false}) {
            java.util.List<Boolean> cover = new java.util.ArrayList<>();
            board.watchCover(cover::add);
            board.show("4071");
            board.attach(screen);
            board.cover(screen, true);
            if (serves) board.hide(); else board.detach(screen);
            assertEquals(List.of(false, true, false), cover);
            board.cover(screen, true);
            assertEquals("an old screen cannot cover a newer one", 3, cover.size());
        }
    }

    @Test public void aCodeOpensAScreenWhichShowsItUntilItHasServed() {
        assertTrue("a screen is to be opened", board.show("4071"));
        assertTrue(board.attach(screen));
        assertEquals("4071", screen.code);
        board.hide();
        assertEquals("the screen is told to close", 1, screen.gone);
        assertNull(screen.code);
    }

    @Test public void aNewCodeReplacesTheOneOnTheScreenThatIsUp() {
        board.show("4071");
        board.attach(screen);
        assertFalse("the screen is already there", board.show("0038"));
        assertEquals("0038", screen.code);
        assertEquals(0, screen.gone);
    }

    @Test public void aScreenIsAskedForOnceWhileItIsOnItsWay() {
        assertTrue(board.show("4071"));
        assertFalse("the one asked for has not come yet", board.show("0038"));
        assertTrue(board.attach(screen));
        assertEquals("it shows the code current when it comes", "0038", screen.code);
    }

    /**
     * The system dropped the screen of the code, another app in front without the
     * permission: the next code asks for one again, and the code shown stays good.
     */
    @Test public void aCodeAfterAScreenThatDidNotComeAsksForAScreenAgain() {
        assertTrue(board.show("4071"));
        board.onMissed(PairingCodeActivity.class);
        assertTrue("the code is still good", board.showsCode());
        assertTrue("a screen is asked for again", board.show("0038"));
        assertFalse("once while it is on its way", board.show("5512"));
        assertTrue(board.attach(screen));
        assertEquals("5512", screen.code);
        assertEquals(List.of(true, false, true), told);
        assertEquals(List.of(), dismissed);
    }

    /** Another screen that did not come leaves the screen of the code on its way. */
    @Test public void anotherScreenThatDidNotComeChangesNothing() {
        assertTrue(board.show("4071"));
        board.onMissed(MusicActivity.class);
        assertFalse(board.show("0038"));
    }

    /** A screen that comes late after all shows the code still good. */
    @Test public void aScreenThatComesAfterItWasMissedShowsTheCode() {
        board.show("4071");
        board.onMissed(PairingCodeActivity.class);
        assertTrue(board.attach(screen));
        assertEquals("4071", screen.code);
        assertFalse(board.show("0038"));
        assertEquals("0038", screen.code);
    }

    @Test public void aScreenThatComesAfterTheCodeHasServedDoesNotStay() {
        board.show("4071");
        board.hide();
        assertFalse(board.attach(screen));
        assertNull(screen.code);
        assertEquals(0, screen.gone);
        // The next code opens a screen of its own.
        assertTrue(board.show("0038"));
    }

    /**
     * The viewer who pressed Back took the code off the screen, and the code stayed good
     * for two minutes: who sent away a code that was not asked for cancelled nothing.
     */
    @Test public void aCodeTheViewerSendsAwayIsWithdrawn() {
        board.show("4071");
        board.attach(screen);
        board.detach(screen);
        assertEquals("the receiver is told which code went", java.util.List.of("4071"),
                dismissed);
        // The receiver then says that there is no code: nothing more happens.
        board.hide();
        assertEquals(0, screen.gone);
        assertEquals("what the screen showed last is its own affair", "4071", screen.code);
        assertEquals(1, dismissed.size());
        // A code that comes later opens a screen again.
        assertTrue(board.show("0038"));
        assertTrue(board.attach(screen));
        assertEquals("0038", screen.code);
    }

    @Test public void aCodeThatHasServedIsNotSentAwayByTheScreenThatCloses() {
        board.show("4071");
        board.attach(screen);
        board.hide();
        board.detach(screen);
        assertEquals(java.util.List.of(), dismissed);
    }

    @Test public void aScreenThatIsNotTheOneAttachedChangesNothingByLeaving() {
        board.show("4071");
        board.attach(screen);
        board.detach(new FakeScreen());
        assertEquals("the code stays", java.util.List.of(), dismissed);
        board.hide();
        assertEquals(1, screen.gone);
    }

    /**
     * Whoever holds the card of the music hears when a code comes and when none is shown any
     * more, however it goes: that card went over the veil of the code and hid its sentence.
     */
    @Test public void aCodeShownAndHiddenIsToldOnce() {
        board.show("4071");
        board.attach(screen);
        board.show("0038");
        assertEquals("a new code in its place changes nothing", java.util.List.of(true), told);

        board.hide();
        board.hide();
        assertEquals("coverage stays through departure", java.util.List.of(true), told);
        board.detach(screen);

        assertEquals(java.util.List.of(true, false), told);
    }

    @Test public void aCodeTheViewerSendsAwayIsToldGone() {
        board.show("4071");
        board.attach(screen);

        board.detach(screen);

        assertEquals(java.util.List.of(true, false), told);
        board.detach(screen);
        assertEquals("told once", java.util.List.of(true, false), told);
    }

    @Test public void aCodeThatServedBeforeItsScreenCameIsToldGone() {
        board.show("4071");

        board.hide();

        assertEquals(java.util.List.of(true, false), told);
        assertFalse(board.attach(screen));
        assertEquals(java.util.List.of(true, false), told);
    }
}
