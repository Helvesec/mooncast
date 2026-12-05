package tv.mooncast.receiver.card;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The mark of the stop that holds the remote on the card of the music ({@link MusicCard#mark}),
 * which draws with Android and is read from its source:
 * the halo of the bar or the round under what the card holds, the rim over it, on every stop.
 * Without the rim the card can hold the remote without a visible focus mark.
 */
public class MusicCardMarkTest {
    @Test public void theHaloIsDrawnUnderWhatTheCardHoldsAndTheRimOverIt() throws Exception {
        String draw = CardSource.body("MusicCard", "@Override protected void dispatchDraw(");
        int halo = draw.indexOf("if (mark != null && mark.halo) drawMark(canvas, mark, true);");
        int held = draw.indexOf("super.dispatchDraw(canvas);");
        int rim = draw.indexOf("if (mark != null) drawMark(canvas, mark, false);");
        assertTrue(draw, halo > 0 && held > halo && rim > held);
    }

    /** The halo is the one of a control behind it, the rim the one over it, where the mark is. */
    @Test public void theHaloAndTheRimAreThoseOfTheFocusHalo() throws Exception {
        String mark = CardSource.body("MusicCard", "private void drawMark(");
        int moved = mark.indexOf("canvas.translate(mark.left, mark.top);");
        int behind = mark.indexOf("if (behind) { halo.behind(canvas, mark.width(), "
                + "mark.height(), mark.radius, STILL, 1);");
        int over = mark.indexOf("} else { halo.rim(canvas, mark.width(), mark.height(), "
                + "mark.radius, STILL, 1); }");
        int restored = mark.indexOf("canvas.restoreToCount(saved);");
        assertTrue(mark, moved > 0 && behind > moved && over > behind && restored > over);
    }

    /**
     * While the times of a new song are awaited, the block of the bar is INVISIBLE and keeps
     * its place: the mark of the bar stays on its line rather than going round all the words
     * for the second or two until the sender's report plays. Only a track without a length,
     * whose block is GONE, marks the words.
     */
    @Test public void theMarkOfTheBarStaysOnItsLineWhileTheTimesAreAwaited() throws Exception {
        String refresh = CardSource.body("MusicCard", "public void refresh(");
        assertTrue(refresh, refresh.contains(
                "progressBlock.setVisibility(times ? VISIBLE : expected ? INVISIBLE : GONE);"));
        String draw = CardSource.body("MusicCard", "@Override protected void dispatchDraw(");
        assertTrue(draw, draw.contains(
                "progressBlock.getVisibility() != GONE ? boxOf(progressView) : null"));
    }

    /** A new stop, or none, draws the card again. */
    @Test public void aNewMarkDrawsTheCardAgain() throws Exception {
        String mark = CardSource.body("MusicCard", "public void mark(");
        assertTrue(mark, mark.contains("if (at == marked) return; marked = at;"));
        assertTrue(mark, mark.trim().endsWith("invalidate();"));
    }
}
