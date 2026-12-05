package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import tv.mooncast.receiver.R;

/**
 * The thin ring of a wait as the design draws it: a faint circle
 * whose top border, a quarter between the upper diagonals, is light and turns clockwise
 * once a second.
 */
public class ThinRingTest {
    @Test public void atRestTheLightQuarterIsTheTopOne() {
        // From 45 degrees before twelve o'clock to 45 after, in degrees of Android.
        assertEquals(225, ThinRing.arcStart(0), 0);
        assertEquals(90, ThinRing.ARC_SWEEP, 0);
        assertEquals(270, ThinRing.arcStart(0) + ThinRing.ARC_SWEEP / 2, 0);
    }

    @Test public void itTurnsClockwiseAndComesBackWhereItStarted() {
        assertEquals(315, ThinRing.arcStart(0.25f), 1e-4);
        assertEquals(45, ThinRing.arcStart(0.5f), 1e-4);
        assertEquals(135, ThinRing.arcStart(0.75f), 1e-4);
        assertEquals(225, ThinRing.arcStart(1), 1e-4);
        assertEquals(225, ThinRing.arcStart(-1), 1e-4);
    }

    /**
     * When Android moves nothing, the ring stands still, lighter: "animation:none" and
     * "border-color:#ffffff30;border-top-color:#e5effc".
     */
    @Test public void whenAndroidMovesNothingTheRingStandsStillAndLighter() {
        assertEquals(ThinRing.Look.TURNING, ThinRing.look(true));
        assertEquals(ThinRing.Look.STILL, ThinRing.look(false));
        assertTrue(ThinRing.Look.TURNING.turns);
        assertFalse(ThinRing.Look.STILL.turns);
        assertEquals(R.color.card_ring_track, ThinRing.Look.TURNING.track);
        assertEquals(R.color.card_ring_arc, ThinRing.Look.TURNING.arc);
        assertEquals(R.color.card_ring_track_still, ThinRing.Look.STILL.track);
        assertEquals(R.color.card_ring_arc_still, ThinRing.Look.STILL.arc);
    }

    /**
     * The drawable asks Android whether it moves things each time the ring starts to turn,
     * takes the colours of the look that answer gives, and stands still when it says so.
     * Read from the source of ThinRingDrawable.
     */
    @Test public void theRingTakesTheLookOfWhatAndroidSays() throws Exception {
        String turn = CardSource.body("ThinRingDrawable", "private void turn()");
        assertTrue(turn.contains(
                "ThinRing.Look look = ThinRing.look(ValueAnimator.areAnimatorsEnabled());"));
        assertTrue(turn.contains("colour(looks.get(look));"));
        assertTrue(turn.contains("if (!look.turns) { turned = 0; invalidateSelf(); return; }"));
        String draw = CardSource.body("ThinRingDrawable", "@Override public void draw(");
        assertTrue(draw.contains("ThinRing.arcStart(turned), ThinRing.ARC_SWEEP"));
    }

    /** "width:2.6cqw … border:2px": 50 px across with its border, 2 px of stroke. */
    @Test public void theStrokeIsInsideTheSizeOfTheRing() {
        assertEquals(24, ThinRing.radius(50, 2), 0);
        assertEquals(12, ThinRing.radius(25, 1), 0);
    }

    @Test public void aFadedColourKeepsItsHueAndScalesItsAlpha() {
        assertEquals(0x25FFFFFF, ThinRing.faded(0x25FFFFFF, 255));
        assertEquals(0x13FFFFFF, ThinRing.faded(0x25FFFFFF, 128));
        assertEquals(0x00D9E8F8, ThinRing.faded(0xFFD9E8F8, 0));
        assertEquals(0x80D9E8F8, ThinRing.faded(0xFFD9E8F8, 128));
    }
}
