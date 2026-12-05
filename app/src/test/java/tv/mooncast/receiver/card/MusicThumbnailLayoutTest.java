package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import tv.mooncast.receiver.card.MusicScreenDrawing.Box;

public final class MusicThumbnailLayoutTest {
    @Test public void artworkAndDiscStayInsideTheFrameAtWideAndTallRatios() {
        for (int[] size : new int[][] {{508, 360}, {640, 160}, {160, 640}, {320, 320}}) {
            MusicThumbnailLayout layout = MusicThumbnailLayout.at(size[0], size[1], false);
            assertEquals(new Box(0, 0, size[0], size[1]), layout.frame());
            for (Box art : new Box[] {layout.cover(), layout.disc(), layout.button()}) {
                assertEquals(art.width(), art.height(), .001f);
                assertTrue(art.left() >= layout.hero().left() - .001f);
                assertTrue(art.right() <= layout.hero().right());
                assertTrue(art.top() >= layout.hero().top());
                assertTrue(art.bottom() <= layout.hero().bottom());
            }
            assertTrue(layout.title().top() >= layout.hero().bottom());
            assertTrue(layout.elapsed().bottom() <= layout.frame().bottom());
        }
    }

    @Test public void rtlReflectsTheArtworkControlsAndPlaybackProgressAcrossTheWholeFrame() {
        int width = 509;
        MusicThumbnailLayout left = MusicThumbnailLayout.at(width, 361, false);
        MusicThumbnailLayout right = MusicThumbnailLayout.at(width, 361, true);
        assertMirrored(width, left.airplay(), right.airplay());
        assertMirrored(width, left.origin(), right.origin());
        assertMirrored(width, left.cover(), right.cover());
        assertMirrored(width, left.disc(), right.disc());
        assertMirrored(width, left.button(), right.button());
        assertMirrored(width, left.elapsed(), right.elapsed());
        assertMirrored(width, left.duration(), right.duration());
        for (float share : new float[] {0, .25f, 1})
            assertEquals(width, left.progressAt(share) + right.progressAt(share), .001f);
    }

    private static void assertMirrored(int screen, Box a, Box b) {
        assertEquals(screen - a.right(), b.left(), .001f);
        assertEquals(screen - a.left(), b.right(), .001f);
        assertEquals(a.top(), b.top(), 0);
        assertEquals(a.bottom(), b.bottom(), 0);
    }
}
