package tv.mooncast.receiver.card;

import static org.junit.Assert.*;
import org.junit.Test;

/** The actual layout never puts a moving word over a readable panel, including reversals. */
public final class MusicControlsSequenceTest {
    @Test public void fadesBeforeDescendingAndRisesBeforeRevealing() {
        MusicControlsVisibility controls = new MusicControlsVisibility(0);
        assertEquals(0, controls.rest(10550, true), 0);
        assertTrue(controls.alpha(10550, true) > 0);
        assertEquals(0, controls.alpha(11100, true), 0);
        assertEquals(0, controls.rest(11100, true), 0);
        assertTrue(controls.rest(11650, true) > 0);
        assertEquals(1, controls.rest(12200, true), 0);
        assertFalse(controls.moving(12200, true));
        controls.remote(13000, true);
        assertEquals(0, controls.alpha(13200, true), 0);
        assertTrue(controls.rest(13200, true) > 0);
        assertEquals(0, controls.rest(13400, true), 0);
        assertEquals(0, controls.alpha(13400, true), 0);
        assertTrue(controls.alpha(13600, true) > 0);
        assertEquals(1, controls.alpha(13800, true), 0);
        assertFalse(controls.moving(13800, true));
    }

    @Test public void everyInterruptionPreservesBothCoordinatesAndKeepsThePanelClear() {
        for (long wake : new long[] {10050, 10500, 11099, 11100, 11500, 12199, 13000}) {
            MusicControlsVisibility controls = new MusicControlsVisibility(0);
            for (long now = 0; now < wake; now += 16) clear(controls, now);
            float alpha = controls.alpha(wake, true), rest = controls.rest(wake, true);
            controls.remote(wake, true);
            assertEquals(alpha, controls.alpha(wake, true), 0);
            assertEquals(rest, controls.rest(wake, true), 0);
            for (long now = wake; now <= wake + 13000; now += 16) clear(controls, now);
        }
    }

    @Test public void disabledAnimationsSwitchBothCoordinatesTogether() {
        MusicControlsVisibility controls = new MusicControlsVisibility(0);
        assertEquals(1, controls.alpha(9999, false), 0);
        assertEquals(0, controls.rest(9999, false), 0);
        assertEquals(0, controls.alpha(10000, false), 0);
        assertEquals(1, controls.rest(10000, false), 0);
        controls.remote(13000, false);
        assertEquals(1, controls.alpha(13000, false), 0);
        assertEquals(0, controls.rest(13000, false), 0);
        assertFalse(controls.moving(13000, false));
    }

    private static void clear(MusicControlsVisibility controls, long now) {
        float alpha = controls.alpha(now, true), rest = controls.rest(now, true);
        for (float font : new float[] {1, 2}) {
            var at = MusicScreenDrawing.layout(1920, 1080, 2 * font);
            float bottom = at.album().bottom() + MusicScreenDrawing.contentOffset(at, 1 - rest);
            if (alpha > 0) {
                assertEquals("a visible panel has no moving group", 0, rest, 0);
                assertTrue("font " + font + " at " + now, bottom < at.panel().top());
            }
        }
    }
}
