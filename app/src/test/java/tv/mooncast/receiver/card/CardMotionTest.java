package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import tv.mooncast.receiver.R;

/**
 * How a card comes and goes: the curves of CSS, and what a frame of each move is.
 * The reference points of the curves were computed apart, by Newton's method.
 */
public class CardMotionTest {
    private static final float NEAR = 1e-4f;

    @Test public void theCurvesAreThoseOfCss() {
        float[] at = {0.25f, 0.5f, 0.75f};
        float[] out = {0.37814f, 0.68464f, 0.90654f};
        float[] in = {0.09346f, 0.31536f, 0.62186f};
        float[] ease = {0.40851f, 0.80240f, 0.96046f};
        for (int i = 0; i < at.length; i++) {
            assertEquals(out[i], CardCurve.EASE_OUT.at(at[i]), NEAR);
            assertEquals(in[i], CardCurve.EASE_IN.at(at[i]), NEAR);
            assertEquals(ease[i], CardCurve.EASE.at(at[i]), NEAR);
        }
    }

    @Test public void aCurveStartsAtNothingAndEndsWhole() {
        for (CardCurve curve : CardCurve.values()) {
            assertEquals(0, curve.at(0), 0);
            assertEquals(1, curve.at(1), 0);
            assertEquals(0, curve.at(-0.5f), 0);
            assertEquals(1, curve.at(1.5f), 0);
            assertEquals(0, curve.at(Float.NaN), 0);
            float before = 0;
            for (int i = 1; i <= 100; i++) {
                float now = curve.at(i / 100f);
                assertTrue(curve + " goes back at " + i, now >= before);
                before = now;
            }
        }
    }

    /**
     * "from{opacity:0;transform:translateY(.45cqw)}to{opacity:1;transform:translateY(0)}",
     * 180 ms: from below, so rising.
     */
    @Test public void aCardComesInFromNothingRisingIntoItsPlace() {
        CardMotion.Move enter = CardMotion.Move.ENTER;
        assertEquals(0, enter.alpha(0), 0);
        assertEquals(1, enter.below(0), 0);
        assertEquals(1, enter.alpha(1), 0);
        assertEquals(0, enter.below(1), 0);
        // Half its time gone, it is more than half there: it comes in fast, then slows.
        assertEquals(0.68464f, enter.alpha(0.5f), NEAR);
        assertEquals(1 - 0.68464f, enter.below(0.5f), NEAR);
        assertEquals(R.integer.card_enter_millis, enter.millis);
        assertEquals(CardMotion.NONE, enter.delay);
        assertEquals(R.dimen.card_enter_rise, enter.distance);
    }

    /** "to{opacity:0;transform:translateY(.35cqw)}", 180 ms: sinking. */
    @Test public void aCardGoesToNothingSinking() {
        CardMotion.Move leave = CardMotion.Move.LEAVE;
        assertEquals(1, leave.alpha(0), 0);
        assertEquals(0, leave.below(0), 0);
        assertEquals(0, leave.alpha(1), 0);
        assertEquals(1, leave.below(1), 0);
        // Half its time gone, it has gone less than half: it leaves slowly, then fast.
        assertEquals(1 - 0.31536f, leave.alpha(0.5f), NEAR);
        assertEquals(0.31536f, leave.below(0.5f), NEAR);
        assertEquals(R.integer.card_leave_millis, leave.millis);
        assertEquals(CardMotion.NONE, leave.delay);
        assertEquals(R.dimen.card_leave_fall, leave.distance);
    }

    /** "indicator-in 200ms 500ms ease": nothing for 500 ms, then a fade, in place. */
    @Test public void aWaitShowsNothingAWhileThenFadesInOnTheCurveOfCss() {
        CardMotion.Move wait = CardMotion.Move.WAIT;
        assertEquals(0, wait.alpha(0), 0);
        assertEquals(0.80240f, wait.alpha(0.5f), NEAR);
        assertEquals(1, wait.alpha(1), 0);
        assertEquals(0, wait.below(0.5f), 0);
        assertEquals(R.integer.card_wait_delay_millis, wait.delay);
        assertEquals(R.integer.card_wait_fade_millis, wait.millis);
        assertEquals(CardMotion.NONE, wait.distance);
    }

    /**
     * Each move is run for what is left of its time, after its wait, over its distance, and
     * each frame puts what it moves where the move is then: as whole as it says, as far
     * below its place as it says, the y of Android growing downwards. Read from the source of
     * CardMotion.
     */
    @Test public void eachMoveIsRunAsItIsDescribed() throws Exception {
        String run = CardSource.body("CardMotion", "private Animator run(");
        assertTrue(run.contains("float distance = move.distance == NONE ? 0 : "
                + "resources.getDimension(move.distance);"));
        assertTrue(run.contains("frame(moved, move, distance, start);"));
        assertTrue(run.contains("ValueAnimator.ofFloat(start, 1);"));
        assertTrue(run.contains("animator.setDuration(remaining(resources.getInteger(move.millis), "
                + "start));"));
        assertTrue(run.contains("animator.setStartDelay(move.delay == NONE ? 0 : "
                + "resources.getInteger(move.delay));"));
        assertTrue(run.contains("animator.setInterpolator(new LinearInterpolator());"));
        assertTrue(run.contains("frame(moved, move, distance, (float) each.getAnimatedValue())"));
        String frame = CardSource.body("CardMotion", "private static void frame(");
        assertTrue(frame.contains("moved.frame(move.alpha(fraction), distance * move.below(fraction));"));
    }

    /** A view is moved as anything else is: faded, and lowered by a move that has a distance. */
    @Test public void aViewIsMovedAsAnythingElse() throws Exception {
        assertTrue(CardSource.body("CardMotion", "public Animator enter(View card)")
                .contains("return enter(on(card, true), 0);"));
        assertTrue(CardSource.body("CardMotion", "public Animator leave(View card,")
                .contains("return leave(on(card, true), 1, gone);"));
        assertTrue(CardSource.body("CardMotion", "public Animator appearAfterWait(")
                .contains("return run(on(wait, false), Move.WAIT, 0, null);"));
        String on = CardSource.body("CardMotion", "private static Moved on(");
        assertTrue(on, on.contains("view.setAlpha(alpha);"));
        assertTrue(on, on.contains("if (lowered) view.setTranslationY(below);"));
    }

    /** A move cancelled leaves the card to whoever cancelled it: what was to follow is not run. */
    @Test public void aMoveCancelledDoesNotRunWhatFollows() throws Exception {
        String run = CardSource.body("CardMotion", "private Animator run(");
        assertTrue(run, run.contains("public void onAnimationCancel(Animator cancelledOne) { "
                + "cancelled = true; }"));
        assertTrue(run, run.contains("if (!cancelled) then.run();"));
    }

    /**
     * A card called back as it goes, half seen: it comes in again from half, at once, and
     * takes only what is left of the time of a coming. It does not jump to nothing first.
     */
    @Test public void aCardCalledBackComesInFromWhereItIs() throws Exception {
        CardMotion.Move enter = CardMotion.Move.ENTER;
        float start = enter.fractionAt(0.5f);
        assertEquals(0.5f, enter.alpha(start), NEAR);
        long left = CardMotion.remaining(180, start);
        assertTrue(left + " ms", left > 0 && left < 180);
        // Half seen a third of the way through a coming: 0.3425, by the curve of CSS.
        assertEquals(0.3425f, start, 1e-3f);
        assertTrue(CardSource.body("CardMotion", "public Animator enter(Moved moved,")
                .contains("Move.ENTER.fractionAt(from)"));
    }

    /** A card that was not there comes in from nothing, for the whole time of a coming. */
    @Test public void aNewCardComesInFromNothing() {
        assertEquals(0, CardMotion.Move.ENTER.fractionAt(0), 0);
        assertEquals(180, CardMotion.remaining(180, 0));
        assertEquals(0, CardMotion.Move.LEAVE.fractionAt(1), 0);
        assertEquals(1, CardMotion.Move.ENTER.fractionAt(1), 1e-3f);
        assertEquals(0, CardMotion.remaining(180, CardMotion.Move.ENTER.fractionAt(1)));
    }

    /** Sent away as it comes, a quarter seen: it goes from there, as fast as a going goes. */
    @Test public void aCardSentAwayGoesFromWhereItIs() throws Exception {
        CardMotion.Move leave = CardMotion.Move.LEAVE;
        float start = leave.fractionAt(0.25f);
        assertEquals(0.25f, leave.alpha(start), NEAR);
        assertTrue(CardMotion.remaining(180, start) < 90);
        assertTrue(CardSource.body("CardMotion", "public Animator leave(Moved moved,")
                .contains("Move.LEAVE.fractionAt(from)"));
    }
}
