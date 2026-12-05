package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import tv.mooncast.receiver.airplay.PlaybackStatus;

/**
 * What the screen of a video shows of its HUD, from the overlays the rules give and the
 * focus the remote has: the minimal HUD alone at the start, the full one with its focus,
 * nothing after a clear nor over a sound.
 */
public class HudLookTest {
    private static final long LENGTH = 45_000;
    private final OverlayRules rules = new OverlayRules();

    private Overlay at(long nowMs, PlaybackStatus status, long positionMs) {
        return rules.at(nowMs, status, positionMs, LENGTH, null, false);
    }

    private static void none(HudLook look) {
        assertFalse(look.toString(), look.full());
        assertFalse(look.toString(), look.minimal());
        assertNull(look.toString(), look.fullFocus());
        assertFalse(look.toString(), look.minimalFocused());
    }

    @Test public void nothingShowsBeforeTheFirstOverlay() {
        none(HudLook.NONE);
        none(HudLook.NONE.focused(HudFocus.Control.PLAY));
    }

    /** At the start of a video, the button and the line alone, the button with the focus. */
    @Test public void theMinimalHudAloneShowsAtTheStartItsButtonWithTheFocus() {
        HudLook start = HudLook.NONE.shown(at(0, PlaybackStatus.PLAYING, 0));
        assertTrue(start.minimal());
        assertFalse("no controls of the full HUD under the minimal one", start.full());
        assertFalse("the focus shows before the remote has it", start.minimalFocused());
        HudLook focused = start.focused(HudFocus.Control.PLAY);
        assertTrue(focused.minimalFocused());
        assertNull("a control of the full HUD shows the focus", focused.fullFocus());
        assertFalse("the minimal HUD has its button alone",
                start.focused(HudFocus.Control.BAR).minimalFocused());
        none(focused.shown(at(OverlayRules.MINIMAL_MS, PlaybackStatus.PLAYING, 2_000)));
    }

    /** The full HUD shows the focus where the remote has it, and the minimal HUD is gone. */
    @Test public void theFullHudShowsTheFocusOnItsControl() {
        HudLook start = HudLook.NONE.shown(at(0, PlaybackStatus.PLAYING, 0))
                .focused(HudFocus.Control.PLAY);
        // A pause the viewer did not ask for shows the full HUD once it lasted half a second.
        at(500, PlaybackStatus.PAUSED, 500);
        HudLook paused = start.shown(at(1_000, PlaybackStatus.PAUSED, 500));
        assertTrue(paused.full());
        assertFalse(paused.minimal());
        assertFalse(paused.minimalFocused());
        assertEquals(HudFocus.Control.PLAY, paused.fullFocus());
        assertEquals(HudFocus.Control.BAR, paused.focused(HudFocus.Control.BAR).fullFocus());
        assertEquals(HudFocus.Control.HIDE, paused.focused(HudFocus.Control.HIDE).fullFocus());
        assertNull(paused.focused(null).fullFocus());
    }

    /** A clear takes it all away, and a focus told after it shows nowhere. */
    @Test public void nothingShowsAfterAClear() {
        HudLook up = HudLook.NONE.shown(at(0, PlaybackStatus.PLAYING, 0))
                .focused(HudFocus.Control.PLAY);
        assertTrue(up.minimalFocused());
        HudLook cleared = HudLook.NONE;
        none(cleared);
        none(cleared.focused(HudFocus.Control.PLAY));
    }

    /** A sound keeps its card: no HUD of a video shows over it, nor any focus. */
    @Test public void nothingOfTheHudOfAVideoShowsOverASound() {
        Overlay sound = rules.at(0, PlaybackStatus.PLAYING, 0, 200_000, "Sinnerman", true);
        none(HudLook.NONE.shown(sound).focused(HudFocus.Control.PLAY));
    }
}
