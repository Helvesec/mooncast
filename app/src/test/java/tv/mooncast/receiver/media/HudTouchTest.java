package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;
import tv.mooncast.receiver.media.HudTouch.Target;
import tv.mooncast.receiver.media.Overlay.Hud;

/**
 * A touch of the screen of a video on a telephone: what it does by how much of the HUD the
 * screen draws and by what it touched there, and where on the screen a control is touched.
 */
public class HudTouchTest {
    /** As a key that raises it: the HUD hidden, a touch anywhere raises the full HUD. */
    @Test public void aTouchRaisesTheFullHudThatIsHidden() {
        for (Target touched : Target.values()) {
            HudTouch.Touched done = HudTouch.tapped(Hud.HIDDEN, true, touched);
            assertEquals(Collections.singletonList(ViewerCommand.SHOW_HUD), done.orders);
            assertFalse(done.moves);
        }
    }

    /**
     * The button of the minimal HUD, drawn with the focus, pauses or goes on as OK there
     * does (ViewerKeys); a touch anywhere else raises the full HUD, as for a hidden one.
     */
    @Test public void theButtonOfTheMinimalHudPausesAndATouchElsewhereRaisesTheFullHud() {
        HudTouch.Touched button = HudTouch.tapped(Hud.MINIMAL, true, Target.PLAY);
        assertEquals(Collections.singletonList(ViewerCommand.PLAY_PAUSE), button.orders);
        assertFalse(button.moves);
        for (Target touched : Target.values()) {
            if (touched == Target.PLAY) continue;
            HudTouch.Touched done = HudTouch.tapped(Hud.MINIMAL, true, touched);
            assertEquals(Collections.singletonList(ViewerCommand.SHOW_HUD), done.orders);
            assertFalse(done.moves);
        }
    }

    /** The round button of the full HUD pauses and goes on, the HUD kept up as by a key. */
    @Test public void theButtonOfTheFullHudPausesAndKeepsItUp() {
        HudTouch.Touched done = HudTouch.tapped(Hud.FULL, true, Target.PLAY);
        assertEquals(Arrays.asList(ViewerCommand.SHOW_HUD, ViewerCommand.PLAY_PAUSE),
                done.orders);
        assertFalse(done.moves);
    }

    /** The arrow hides the HUD, as OK on it does. */
    @Test public void theArrowHidesTheHud() {
        HudTouch.Touched done = HudTouch.tapped(Hud.FULL, true, Target.HIDE);
        assertEquals(Collections.singletonList(ViewerCommand.HIDE_HUD), done.orders);
    }

    /** The bar moves the video to the place touched, and keeps the HUD up. */
    @Test public void theBarMovesTheVideoAndKeepsTheHudUp() {
        HudTouch.Touched done = HudTouch.tapped(Hud.FULL, true, Target.BAR);
        assertEquals(Collections.singletonList(ViewerCommand.SHOW_HUD), done.orders);
        assertTrue(done.moves);
    }

    /** As on a telephone player: a touch beside the controls of the full HUD hides it. */
    @Test public void aTouchBesideTheControlsHidesTheFullHud() {
        HudTouch.Touched done = HudTouch.tapped(Hud.FULL, true, Target.NOTHING);
        assertEquals(Collections.singletonList(ViewerCommand.HIDE_HUD), done.orders);
        assertFalse(done.moves);
    }

    /**
     * A sound keeps its card, which has no control: a touch gives it no order, whatever of
     * its HUD is said to be drawn, the minimal HUD as the full one.
     */
    @Test public void aSoundTakesNoOrderFromATouch() {
        for (Hud drawn : Hud.values()) {
            for (Target touched : Target.values()) {
                HudTouch.Touched done = HudTouch.tapped(drawn, false, touched);
                assertEquals(drawn + ", " + touched,
                        Collections.singletonList(ViewerCommand.SHOW_HUD), done.orders);
                assertFalse(done.moves);
            }
        }
    }

    /** How far along the line of the bar a touch is, in thousandths, its ends included. */
    @Test public void aTouchOfTheBarIsSoFarAlongItsLine() {
        assertEquals(0, HudTouch.along(100, 100, 1100));
        assertEquals(500, HudTouch.along(600, 100, 1100));
        assertEquals(1000, HudTouch.along(1100, 100, 1100));
        assertEquals(213, HudTouch.along(313.4f, 100, 1100));
        // Beside the ends, within the place of the focus of the bar: the end itself.
        assertEquals(0, HudTouch.along(90, 100, 1100));
        assertEquals(1000, HudTouch.along(1110, 100, 1100));
        // A line with no width yet goes nowhere.
        assertEquals(0, HudTouch.along(100, 100, 100));
    }

    /**
     * A control is touched within its bounds, grown to the least a finger needs where it is
     * smaller: the arrow of 34 dp and the bar of 27 dp are touched within 48 dp.
     */
    @Test public void aControlSmallerThanAFingerIsTouchedAroundIt() {
        // The arrow on a television: 68 px at 2 px a dp, from 66 to 134; 96 px are needed.
        assertTrue(HudTouch.reaches(100, 100, 66, 66, 134, 134, 96, 0));
        assertTrue(HudTouch.reaches(52, 100, 66, 66, 134, 134, 96, 0));
        assertTrue(HudTouch.reaches(148, 148, 66, 66, 134, 134, 96, 0));
        assertFalse(HudTouch.reaches(51, 100, 66, 66, 134, 134, 96, 0));
        assertFalse(HudTouch.reaches(100, 149, 66, 66, 134, 134, 96, 0));
        // A long and low control reached nowhere beside it: grown in height only.
        assertTrue(HudTouch.reaches(700, 841, 332, 862, 1726, 916, 96, 0));
        assertFalse(HudTouch.reaches(325, 889, 332, 862, 1726, 916, 96, 0));
        assertFalse(HudTouch.reaches(700, 840, 332, 862, 1726, 916, 96, 0));
    }

    /**
     * The bar is reached beside its ends as well, half of what a finger needs on each side,
     * where {@link HudTouch#along} takes the touch to that end: a telephone held upright,
     * its line from 435 to 852 px at 3 px a dp, a touch 5 dp to the left of it, at 410, or
     * to the right, at 876, went to no end and hid the HUD.
     */
    @Test public void theBarIsReachedBesideItsEnds() {
        // The bar around that line, 3 dp more on each side, 27 dp high from 1500 px.
        assertTrue(HudTouch.reaches(410, 1540, 426, 1500, 861, 1581, 144, 72));
        assertTrue(HudTouch.reaches(876, 1540, 426, 1500, 861, 1581, 144, 72));
        assertEquals(0, HudTouch.along(410, 435, 852));
        assertEquals(1000, HudTouch.along(876, 435, 852));
        assertTrue(HudTouch.reaches(354, 1540, 426, 1500, 861, 1581, 144, 72));
        assertTrue(HudTouch.reaches(933, 1540, 426, 1500, 861, 1581, 144, 72));
        assertFalse(HudTouch.reaches(353, 1540, 426, 1500, 861, 1581, 144, 72));
        assertFalse(HudTouch.reaches(934, 1540, 426, 1500, 861, 1581, 144, 72));
        // In height as before.
        assertTrue(HudTouch.reaches(600, 1469, 426, 1500, 861, 1581, 144, 72));
        assertFalse(HudTouch.reaches(600, 1468, 426, 1500, 861, 1581, 144, 72));
        // A control narrower than a finger is grown by the larger of the two.
        assertTrue(HudTouch.reaches(52, 100, 66, 66, 134, 134, 96, 10));
        assertFalse(HudTouch.reaches(51, 100, 66, 66, 134, 134, 96, 10));
    }
}
