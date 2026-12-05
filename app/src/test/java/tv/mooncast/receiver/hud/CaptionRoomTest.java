package tv.mooncast.receiver.hud;

import static org.junit.Assert.assertEquals;

import org.junit.Test;
import tv.mooncast.receiver.media.Overlay.Hud;

/**
 * What of the bottom of a television captions leave to what is laid over the video, at
 * 2 px a dp: the band of the HUD 135 dp high, the minimal HUD 120 dp.
 */
public class CaptionRoomTest {
    private static final int HUD = 270;
    private static final int MINIMAL = 240;

    /** the reference layout: while the HUD is up, captions stand 135 dp high. */
    @Test public void captionsStandAboveTheBandOfTheHud() {
        assertEquals(HUD, CaptionRoom.below(Hud.FULL, HUD, MINIMAL));
    }

    /**
     * the reference layout: over the minimal HUD, whose button ends 98 dp above the
     * bottom, captions stand 120 dp high.
     */
    @Test public void captionsStandAboveTheMinimalHudAsHighAsInReferenceLayout() {
        assertEquals(MINIMAL, CaptionRoom.below(Hud.MINIMAL, HUD, MINIMAL));
    }

    @Test public void withNothingUpCaptionsKeepTheWholeScreen() {
        assertEquals(0, CaptionRoom.below(Hud.HIDDEN, HUD, MINIMAL));
    }

    /**
     * The top band keeps 21 dp above
     * and under an arrow 34 dp high, 76 dp in all, which captions stay under while the HUD
     * is up, and only then.
     */
    @Test public void captionsStayUnderTheBandOfTheTopWhileTheHudIsUp() {
        assertEquals(76, CaptionRoom.above(Hud.FULL, 21, 34));
        assertEquals(0, CaptionRoom.above(Hud.HIDDEN, 21, 34));
        assertEquals("the minimal HUD has nothing at the top", 0,
                CaptionRoom.above(Hud.MINIMAL, 21, 34));
    }
}
