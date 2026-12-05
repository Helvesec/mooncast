package tv.mooncast.receiver;

import static org.junit.Assert.*;

import android.view.View;
import org.junit.Test;
import tv.mooncast.receiver.card.CardCurve;
import tv.mooncast.receiver.media.HudFocus;
import tv.mooncast.receiver.media.Overlay;

/**
 * The veil of the HUD at each 16 ms frame, through the production HUD and its two motions:
 * the minimal HUD that each video start and each jump shows lays it as the full HUD does,
 * and a relay between the two keeps one veil, never darker than whole, never lighter on
 * the way.
 */
public final class HudVeilTest {
    private static final int ENTER = 300, LEAVE = 250, FRAME = 16;

    @Test public void theMinimalHudFadesInAndOutWithTheVeil() throws Exception {
        HudFocusDepartureTest.Rig r = new HudFocusDepartureTest.Rig();
        r.apply(Overlay.Hud.MINIMAL, HudFocus.Control.PLAY);
        for (int ms = 0; ms <= ENTER + FRAME - 1; ms += FRAME) {
            float at = Math.min(ms, ENTER) / (float) ENTER;
            r.frameAll(at);
            assertEquals("the veil is not laid under the minimal HUD at " + ms, View.VISIBLE,
                    r.veil.visibility);
            assertEquals("the veil does not fade in with the minimal HUD at " + ms,
                    r.minimal.alpha, r.veil.alpha, 0);
            assertEquals(CardCurve.EASE_OUT.at(at), r.veil.alpha, .0001);
            assertEquals("the minimal HUD no longer rises as before at " + ms,
                    334 * (1 - CardCurve.EASE_OUT.at(at)), r.minimal.y, .0001);
        }
        r.finishAll();
        assertEquals(1, r.veil.alpha, 0);
        r.apply(Overlay.Hud.HIDDEN, null);
        for (int ms = 0; ms <= LEAVE + FRAME - 1; ms += FRAME) {
            float at = Math.min(ms, LEAVE) / (float) LEAVE;
            r.frameAll(at);
            assertEquals("the veil does not fade out with the minimal HUD at " + ms,
                    r.minimal.alpha, r.veil.alpha, 0);
            assertEquals(1 - CardCurve.EASE_IN.at(at), r.veil.alpha, .0001);
        }
        r.finishAll();
        assertEquals(0, r.veil.alpha, 0);
        assertEquals(View.INVISIBLE, r.veil.visibility);
    }

    @Test public void theRelayToTheFullHudKeepsOneStillVeil() throws Exception {
        HudFocusDepartureTest.Rig r = new HudFocusDepartureTest.Rig();
        r.apply(Overlay.Hud.MINIMAL, HudFocus.Control.PLAY);
        r.finishAll();
        r.apply(Overlay.Hud.FULL, HudFocus.Control.PLAY);
        for (int ms = 0; ms <= ENTER + FRAME - 1; ms += FRAME) {
            r.frameAll(Math.min(ms, ENTER) / (float) ENTER);
            assertEquals("the veil flashed or darkened twice in the relay at " + ms, 1,
                    r.veil.alpha, .0001);
            assertEquals(View.VISIBLE, r.veil.visibility);
        }
        r.finishAll();
        assertEquals(1, r.veil.alpha, 0);
        assertEquals(View.VISIBLE, r.veil.visibility);
        assertEquals(View.INVISIBLE, r.minimal.visibility);
        // The full HUD then leaves alone, its veil with it.
        r.apply(Overlay.Hud.HIDDEN, null);
        for (int ms = 0; ms <= LEAVE + FRAME - 1; ms += FRAME) {
            r.frameAll(Math.min(ms, LEAVE) / (float) LEAVE);
            assertEquals(r.controls.alpha, r.veil.alpha, 0);
        }
        r.finishAll();
        assertEquals(View.INVISIBLE, r.veil.visibility);
    }

    @Test public void anEarlyRelayOnlyDeepensTheVeilToWhole() throws Exception {
        HudFocusDepartureTest.Rig r = new HudFocusDepartureTest.Rig();
        r.apply(Overlay.Hud.MINIMAL, HudFocus.Control.PLAY);
        r.frameAll(80f / ENTER);
        float before = r.veil.alpha;
        assertTrue(before > 0 && before < 1);
        r.apply(Overlay.Hud.FULL, HudFocus.Control.PLAY);
        for (int ms = 0; ms <= ENTER + FRAME - 1; ms += FRAME) {
            r.frameAll(Math.min(ms, ENTER) / (float) ENTER);
            assertTrue("the veil lightened in the relay at " + ms, r.veil.alpha >= before);
            assertTrue("the veil darkened twice at " + ms, r.veil.alpha <= 1);
            assertEquals(Math.min(1, r.controls.alpha + r.minimal.alpha), r.veil.alpha, .0001);
            before = r.veil.alpha;
        }
        r.finishAll();
        assertEquals(1, r.veil.alpha, 0);
    }

    @Test public void backDuringTheRelayTakesTheVeilAwayOnce() throws Exception {
        HudFocusDepartureTest.Rig r = new HudFocusDepartureTest.Rig();
        r.apply(Overlay.Hud.MINIMAL, HudFocus.Control.PLAY);
        r.finishAll();
        r.apply(Overlay.Hud.FULL, HudFocus.Control.PLAY);
        r.frameAll(64f / ENTER);
        r.apply(Overlay.Hud.HIDDEN, null);
        float before = r.veil.alpha;
        assertEquals(1, before, .0001);
        for (int ms = 0; ms <= LEAVE + FRAME - 1; ms += FRAME) {
            r.frameAll(Math.min(ms, LEAVE) / (float) LEAVE);
            assertTrue("the veil came back while leaving at " + ms, r.veil.alpha <= before);
            assertTrue(r.veil.alpha <= 1);
            before = r.veil.alpha;
        }
        r.finishAll();
        assertEquals(0, r.veil.alpha, 0);
        assertEquals(View.INVISIBLE, r.veil.visibility);
    }

    @Test public void animationsOffLayAndLiftTheVeilAtOnce() throws Exception {
        HudFocusDepartureTest.Rig r = new HudFocusDepartureTest.Rig();
        r.animations(false);
        r.apply(Overlay.Hud.MINIMAL, HudFocus.Control.PLAY);
        assertEquals(View.VISIBLE, r.veil.visibility);
        assertEquals(1, r.veil.alpha, 0);
        r.apply(Overlay.Hud.FULL, HudFocus.Control.PLAY);
        assertEquals(View.VISIBLE, r.veil.visibility);
        assertEquals(1, r.veil.alpha, 0);
        r.apply(Overlay.Hud.MINIMAL, HudFocus.Control.PLAY);
        assertEquals(View.VISIBLE, r.veil.visibility);
        assertEquals(1, r.veil.alpha, 0);
        r.apply(Overlay.Hud.HIDDEN, null);
        assertEquals(View.INVISIBLE, r.veil.visibility);
        assertEquals(0, r.veil.alpha, 0);
        assertEquals(0, r.made().size());
    }
}
