package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Coordinates are checked together: moving only the text must fail just like moving its pill. */
public class CardLandscapeCreditTest {
    @Test public void thePillAndTextStayAtBottomRightAcrossScreenAndCreditSizes() {
        for (float[] screen : new float[][] {{1920, 1080}, {1280, 720}, {3840, 2160},
                {320, 180}, {100, 80}}) {
            for (float textWidth : new float[] {140, 220, 480}) {
                float ascent = -11;
                float descent = 3;
                float margin = 18;
                float inset = 8;
                CardLandscapeCredit.Placement p = CardLandscapeCredit.place(screen[0], screen[1],
                        textWidth, ascent, descent, margin, inset);
                assertEquals(screen[0] - margin, p.right(), .001f);
                assertEquals(screen[1] - margin, p.bottom(), .001f);
                assertTrue(p.left() >= margin - .001f);
                assertTrue(p.top() >= 0);
                assertEquals(p.left() + inset, p.textLeft(), .001f);
                assertEquals(p.right() - inset, p.textLeft() + textWidth * p.scale(), .001f);
                assertEquals(p.top() + inset / 2, p.baseline() + ascent * p.scale(), .001f);
                assertEquals(p.bottom() - inset / 2, p.baseline() + descent * p.scale(), .001f);
            }
        }
    }

    @Test public void aLongCreditShrinksAsOneLineWithoutMovingItsBottomRightCorner() {
        CardLandscapeCredit.Placement p = CardLandscapeCredit.place(320, 180, 480, -11, 3, 18, 8);
        assertEquals(268f / 480, p.scale(), .00001f);
        assertEquals(18, p.left(), .001f);
        assertEquals(302, p.right(), .001f);
        assertEquals(162, p.bottom(), .001f);
    }
}
