package tv.mooncast.receiver.card;

import static org.junit.Assert.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.Test;
import tv.mooncast.receiver.R;

/** A code has no visible tail discarded when its window closes. */
public final class CodeDepartureTest {
    @Test public void theFinalFrameFallsByLessThanTwoPercentAtEachTvCadence() {
        CardMotion.Move move = CardMotion.Move.SOFT_LEAVE;
        assertEquals(R.integer.card_leave_millis, move.millis);
        assertEquals(R.dimen.card_leave_fall, move.distance);
        for (double frame : new double[] {16, 1000.0 / 60, 20}) {
            float before = move.alpha((float) (1 - frame / 180));
            assertTrue("last frame at " + frame + " ms: " + before, before < .02f);
            assertEquals(0, move.alpha(1), 0);
            assertEquals(1, move.alpha(0), 0);
        }
    }

    @Test public void anInterruptedDepartureRestartsAtItsActualOpacity() {
        for (float alpha : new float[] {0, .01f, .15f, .4f, .8f, 1}) {
            float fraction = CardMotion.Move.SOFT_LEAVE.fractionAt(alpha);
            assertEquals(alpha, CardMotion.Move.SOFT_LEAVE.alpha(fraction), .000001f);
            assertEquals(alpha, CardMotion.Move.ENTER.alpha(
                    CardMotion.Move.ENTER.fractionAt(alpha)), .000001f);
        }
        assertEquals(0, CardMotion.remaining(180, 1));
    }

    @Test public void onlyTheCodeSelectsTheSoftDeparture() throws Exception {
        String window = CardSource.body("CardWindow", "private void take(");
        assertTrue(window.contains("softDeparture ? motion.leaveSoftly(moved, alpha, left)"));
        assertTrue(window.contains(": motion.leave(moved, alpha, left)"));
        assertTrue(CardSource.body("CardMotion", "public Animator leaveSoftly(")
                .contains("run(moved, Move.SOFT_LEAVE, Move.SOFT_LEAVE.fractionAt(from), gone)"));
        for (String activity : new String[] {"PairingCodeActivity", "FailureCardActivity",
                "MainActivity", "MusicActivity"}) {
            String source = new String(Files.readAllBytes(Paths.get(
                    "src/main/java/tv/mooncast/receiver/" + activity + ".java")),
                    StandardCharsets.UTF_8);
            assertEquals(activity, activity.equals("PairingCodeActivity"),
                    source.contains("window.softenDeparture();"));
        }
        assertEquals(CardCurve.EASE_IN, CardMotion.Move.LEAVE.curve);
    }
}
