package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.Test;

/** The dissolve follows the launcher's tween and the Android animation switch. */
public class CardLandscapeMotionTest {
    @Test public void theDissolveUsesFastOutSlowInAcrossItsElevenHundredMilliseconds() {
        Fixture f = new Fixture();
        f.startFade();
        // Independently solved Bézier (0.4, 0, 0.2, 1), using Newton's method.
        int[] elapsed = {0, 110, 275, 550, 770, 990, 1100};
        float[] alpha = {0, .0258630f, .2365874f, .7755613f, .9382455f, .9943539f, 1};
        for (int i = 0; i < elapsed.length; i++) {
            f.now = 30_000 + elapsed[i];
            assertEquals("elapsed " + elapsed[i], alpha[i], f.sequence.reveal(), .00001f);
        }
    }

    @Test public void disabledAnimationsReplaceThePhotoAndCreditWithoutKeepingAFade() {
        Fixture f = new Fixture();
        f.enabled = false;
        f.startFade();
        assertEquals(1, f.sequence.reveal(), 0);
        assertNull(f.sequence.departing());
        assertEquals(CardLandscape.COAST.credit, f.sequence.credit());
        assertEquals(1, f.released.size());
        assertEquals(30_000, f.sequence.delay());
    }

    @Test public void disablingAnimationsDuringAFadeSettlesOnTheNextTurn() {
        Fixture f = new Fixture();
        f.startFade();
        f.now = 30_110;
        assertTrue(f.sequence.reveal() < .5f);
        f.enabled = false;
        assertEquals(1, f.sequence.reveal(), 0);
        f.sequence.advance();
        assertNull(f.sequence.departing());
        assertEquals(1, f.released.size());
        assertEquals(CardLandscape.COAST.credit, f.sequence.credit());
        assertEquals(29_890, f.sequence.delay());
    }

    @Test public void returningToAPausedFadeHonoursAnimationsDisabledWhileItWasHidden() {
        Fixture f = new Fixture();
        f.startFade();
        f.now = 30_110;
        f.sequence.show(false, 1920, 1080);
        f.enabled = false;
        f.now = 90_000;
        f.sequence.show(true, 1920, 1080);
        assertNull(f.sequence.departing());
        assertEquals(1, f.sequence.reveal(), 0);
        assertEquals(1, f.released.size());
        assertEquals(29_890, f.sequence.delay());
    }

    @Test public void theSharedAndroidSequenceReadsTheSystemAnimationSwitch() throws Exception {
        String shared = CardSource.body("CardSceneLandscapes", "static CardLandscapeScenes<Bitmap> shared(");
        assertTrue(shared.contains("ValueAnimator::areAnimatorsEnabled"));
    }

    private static final class Fixture {
        long now;
        boolean enabled = true;
        Consumer<Object> pending;
        final List<Object> released = new ArrayList<>();
        final CardLandscapeSequence<Object> sequence = new CardLandscapeSequence<>(
                (photo, width, height, completed) -> {
                    assertNull(pending);
                    pending = completed;
                }, released::add, () -> now, () -> enabled, () -> {});

        void startFade() {
            sequence.show(true, 1920, 1080);
            complete();
            now = 30_000;
            sequence.advance();
            complete();
        }
        void complete() {
            Consumer<Object> reply = pending;
            pending = null;
            reply.accept(new Object());
        }
    }
}
