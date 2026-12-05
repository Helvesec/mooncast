package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;
import static tv.mooncast.receiver.AndroidBoundaries.field;

import org.junit.Test;
import tv.mooncast.receiver.AndroidBoundaries;
import tv.mooncast.receiver.music.CardMarks;
import tv.mooncast.receiver.music.CardRemote;

public final class MusicBubbleLayoutTest {
    @Test public void theBubbleMatchesTheReferenceWithoutShrinkingItsWords() {
        MusicBubbleLayout at = MusicBubbleLayout.at(810);
        assertEquals(232, at.height, 0);
        assertEquals(106, 73 + at.paddingStart, 0);
        assertEquals(164, at.cover, 0);
        assertEquals(614, 580 + (at.height - at.cover) / 2, 0);
        assertEquals(312, 73 + at.textLeft(), 0);
        assertEquals(779, 73 + at.width - at.paddingEnd - at.round, 0);
        assertEquals(657, 580 + (at.height - at.round) / 2 - at.roundRise, 0);
        assertEquals(64, at.round, 0);
        assertEquals(313, 73 + at.textLeft() + at.barStartOffset, 0);
        assertEquals(833, 73 + at.progressRight(), 0);
        assertEquals(6.5, at.barHeight, 0);
        assertEquals(15, at.dot, 0);
        assertEquals(35, at.sign, 0);
        assertEquals(1.2f, MusicBubbleLayout.TEXT_SCALE, 0);
        assertTrue(at.ring < at.round);
    }

    @Test public void theHeightFitsOrdinaryWordsAndExpandsForALargeState() {
        MusicBubbleLayout at = MusicBubbleLayout.at(810);
        assertEquals(21.5, at.verticalPadding(189), 0);
        assertEquals(232, 189 + 2 * at.verticalPadding(189), 0);
        assertEquals(16, at.verticalPadding(260), 0);
        assertEquals(292, 260 + 2 * at.verticalPadding(260), 0);
        assertTrue("the enlarged point and its mark fit inside the window",
                at.verticalPadding(260) > at.dot / 2);
        MusicBubbleLayout twice = MusicBubbleLayout.at(1620);
        assertEquals(at.cover * 2, twice.cover, 0);
        assertEquals(at.dot * 2, twice.dot, 0);
        assertEquals(at.minimumVerticalPadding * 2, twice.minimumVerticalPadding, 0);
    }

    @Test public void anExtraStateKeepsTheButtonAboveTheRailWithoutMovingTheMusicGroup() {
        MusicBubbleLayout at = MusicBubbleLayout.at(810);
        float musicHeight = 189, railBelowMiddle = 47;
        for (float extra : new float[] {0, 32, 58, 110}) {
            float content = musicHeight + extra;
            float height = content + 2 * at.verticalPadding(content);
            float railTop = height / 2 - extra / 2 + railBelowMiddle;
            float buttonBottom = height / 2 - at.roundRise(extra) + at.round / 2;
            assertEquals("a state cannot close the gap under the round", 22,
                    railTop - buttonBottom, .001f);
        }
        assertEquals("without a progress block there is no additional row to avoid",
                at.roundRise, at.roundRise(0), 0);
    }

    @Test public void theRemoteMarkCoversTheExtendedRailAndTheRaisedButton() {
        MusicBubbleLayout at = MusicBubbleLayout.at(810);
        float room = Math.max(4 * 810 / 451.2f, at.dot / 2);
        CardMarks marks = new CardMarks(22, room, 8);
        CardMarks.Box card = new CardMarks.Box(0, 0, at.width, at.height, 22);
        CardMarks.Box bar = new CardMarks.Box(at.textLeft(), 160, at.progressRight(), 210, 0);
        CardMarks.Box round = new CardMarks.Box(706, 77, 770, 141, 32);
        CardMarks.Box mark = marks.of(CardRemote.Stop.BAR, card, bar, bar, round);
        assertTrue(mark.left <= bar.left + at.progressStartMargin());
        assertTrue(mark.right >= bar.right - at.progressEndMargin());
        mark = marks.of(CardRemote.Stop.BUTTON, card, bar, bar, round);
        assertEquals(round.top, mark.top, 0);
        assertEquals(at.round, mark.height(), 0);
        assertEquals(at.round / 2, mark.radius, 0);
    }

    @Test public void onlyTheOverlayInstallsTheGeometryAndKeepsRealBoundsForMarks()
            throws Exception {
        String bubble = CardSource.body("MusicCard", "public MusicCardGlassDrawable dressForBubble(");
        assertTrue(bubble.contains("dressBubbleLayout();"));
        assertFalse(CardSource.body("MusicCard", "public void dressForWindow(")
                .contains("dressBubbleLayout"));
        String layout = CardSource.body("MusicCard", "private void dressBubbleLayout(");
        assertTrue(layout.contains("size(cover, bubbleLayout.cover)"));
        assertTrue(layout.contains("size(round, bubbleLayout.round)"));
        assertTrue(layout.contains("size(signView, bubbleLayout.sign)"));
        assertTrue(layout.contains("size(waitView, bubbleLayout.ring)"));
        assertTrue(layout.contains("stateView.setMinLines(1)"));
        assertTrue(layout.contains("button.topMargin = -Math.round(bubbleLayout.roundRise)"));
        assertTrue(layout.contains("volume.topMargin = button.topMargin"));
        assertTrue(layout.contains("block.setMarginEnd(-Math.round(bubbleLayout.progressExtension))"));
        assertTrue("the card must not clip the wider progress block to the words column",
                layout.contains(" setClipChildren(false);"));
        assertTrue(layout.contains("column.setClipChildren(false)"));
        assertTrue(layout.contains("progress.setClipChildren(false)"));
        assertTrue(layout.contains("progressView.dimensions(bubbleLayout.barHeight, bubbleLayout.dot)"));
        assertFalse(layout.contains("setTextSize"));
        assertFalse(layout.contains("setTranslation"));
        String measured = CardSource.body("MusicCard", "@Override protected void onMeasure(");
        assertTrue(measured.contains("if (bubbleLayout == null) { super.onMeasure(widthSpec, "
                + "heightSpec); return; }"));
        assertTrue(measured.contains("bubbleLayout.verticalPadding(getMeasuredHeight())"));
        assertTrue(measured.contains("stateView.getVisibility() != GONE "
                + "&& progressBlock.getVisibility() != GONE"));
        assertTrue(measured.contains("stateView.getMeasuredHeight() "
                + "+ state.topMargin + state.bottomMargin : 0"));
        assertTrue(measured.contains("bubbleLayout.roundRise(extra)"));
        assertTrue(measured.contains("button.topMargin = volume.topMargin = -rise"));
        assertTrue(measured.indexOf("button.topMargin = volume.topMargin = -rise")
                < measured.indexOf("bubbleLayout.verticalPadding(getMeasuredHeight())"));
        String marks = CardSource.body("MusicCard", "public void mark(");
        assertTrue(marks.contains("bubbleLayout == null ? 0 : bubbleLayout.dot / 2"));
        String drawn = CardSource.body("MusicCard", "@Override protected void dispatchDraw(");
        assertTrue("the bar is marked on its real line", drawn.contains("boxOf(progressView)"));
        assertFalse("never on the block that holds its times",
                drawn.contains("boxOf(progressBlock)"));
    }

    @Test public void changingTheRealProgressGeometryKeepsItsPositionAndRequestsMeasurement()
            throws Exception {
        AndroidBoundaries runtime = new AndroidBoundaries(name ->
                name.equals("tv.mooncast.receiver.card.CardProgress"))
                .replace("android.view.View", ProgressView.class)
                .replace("android.graphics.Paint", MusicBubbleStyleTest.Paint.class);
        Class<?> type = runtime.loadClass("tv.mooncast.receiver.card.CardProgress");
        Object progress = allocate(type);
        field(progress, "share", .375f);
        type.getMethod("dimensions", float.class, float.class).invoke(progress, 6.5f, 15f);
        for (String name : new String[] {"share", "thickness", "dot"}) {
            java.lang.reflect.Field value = type.getDeclaredField(name);
            value.setAccessible(true);
            float expected = name.equals("share") ? .375f : name.equals("thickness") ? 6.5f : 15f;
            assertEquals(expected, value.getFloat(progress), .0001f);
        }
        assertEquals(1, runtime.loadClass("android.view.View")
                .getField("measurements").getInt(progress));
    }

    public static class ProgressView extends MusicScreenClockTest.RecordingView {
        public int measurements;
        public ProgressView(android.content.Context context, android.util.AttributeSet attributes) {
            super(context, attributes);
        }
        public void requestLayout() { measurements++; }
    }
}
