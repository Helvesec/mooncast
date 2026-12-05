package tv.mooncast.receiver;

import static org.junit.Assert.*;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.hud.HudTitle;
import tv.mooncast.receiver.media.Caption;
import tv.mooncast.receiver.media.CaptionLayout;

public final class HudCaptionBoundaryTest {
    @Test public void captionsRestFourteenDpAboveTheButtonAndLiftTheTitle() {
        for (int band : new int[] {302, 398, 556}) {
            float rest = HudMotion.captionBottom(band, 60, 28);
            assertEquals(28, rest - (band - 60), 0);
            float titleBottom = band + 24;
            List<CaptionLayout.Block> laid = CaptionLayout.frame(1920, 1080, 1920, 1080)
                    .lay(List.of(Caption.atTheFoot("Caption under a video title")),
                            rest, 0, 58, 14, words -> words.length() * 22);
            CaptionLayout.Block cue = laid.get(0);
            float risen = HudTitle.bottom(titleBottom,
                    new float[] {1080 - cue.bottom, 1080 - cue.top}, 24);
            assertTrue("title did not clear caption ink", risen >= 1080 - cue.top + 24);
            assertTrue("the title must rise above this bottom caption", risen > titleBottom);
        }
    }

    @Test public void captionsFollowTheWholeJourneyButDoNotSettleAtItsDistance() {
        float rest = HudMotion.captionBottom(302, 60, 28);
        float travel = HudMotion.distance(302, 270, 24);
        for (int ms = 0; ms <= 300; ms += 16) {
            float room = tv.mooncast.receiver.card.CardCurve.EASE_OUT.at(ms / 300f);
            int boundary = HudMotion.captionBoundary(rest, travel, room);
            assertEquals(Math.max(0, Math.round(rest - travel * (1 - room))), boundary);
        }
        assertEquals(270, HudMotion.captionBoundary(rest, travel, 1));
        assertEquals(0, HudMotion.captionBoundary(rest, travel, 0));
    }
}
