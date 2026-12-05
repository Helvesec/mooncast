package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.view.WindowManager;
import org.junit.Test;

public class CardOverlayTouchTest {
    @Test public void placedGlassPassesTouchAndNeverTakesFocus() {
        CardOverlayTouch policy = CardOverlayTouch.forObscuringLimit(.8f);
        int atCorner = CardLayers.glassFlags(CardLayers.Host.OVER_APPS, false);
        int placed = policy.glassFlags(atCorner, true);
        assertEquals(atCorner | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, placed);
        assertEquals(atCorner, policy.glassFlags(placed, false));
    }

    @Test public void bothOverlayWindowsStayWithinTheSystemsTouchOpacityLimit() {
        for (float limit : new float[] {0, .3f, .8f, 1}) {
            CardOverlayTouch policy = CardOverlayTouch.forObscuringLimit(limit);
            float glass = policy.glassAlpha(1, true);
            assertTrue(glass >= 0 && policy.shadeAlpha >= 0);
            assertTrue(1 - (1 - glass) * (1 - policy.shadeAlpha) <= limit);
            assertEquals(glass / 2, policy.glassAlpha(.5f, true), 0);
            assertEquals(1, policy.glassAlpha(1, false), 0);
        }
    }
}
