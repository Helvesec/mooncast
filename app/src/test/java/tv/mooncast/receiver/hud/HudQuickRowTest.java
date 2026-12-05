package tv.mooncast.receiver.hud;

import static org.junit.Assert.*;
import android.widget.LinearLayout;
import org.junit.Test;

public final class HudQuickRowTest {
    @Test public void fullSizedChoicesUseOneRowOnlyWhenTheyFit() {
        assertEquals(LinearLayout.HORIZONTAL, HudQuickRow.orientation(false, 882, 800, 3, 16));
        assertEquals(LinearLayout.VERTICAL, HudQuickRow.orientation(false, 882, 860, 3, 16));
        assertEquals(LinearLayout.VERTICAL, HudQuickRow.orientation(true, 328, 250, 3, 16));
        assertEquals(LinearLayout.HORIZONTAL, HudQuickRow.orientation(false, 882, 882, 1, 16));
    }
}
