package tv.mooncast.receiver.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import tv.mooncast.receiver.music.CardMarks.Box;
import tv.mooncast.receiver.music.CardRemote.Stop;

/**
 * Where the card that holds the remote draws the mark of each stop, from the boxes of the
 * card, of its bar and of its round. The mark of the bar goes around its line alone, never
 * around the times under it, and leaves them clear.
 */
public class CardMarksTest {
    private static final float DELTA = 0.001f;
    /** A card of 900 by 270, its corners of 34.6 (17.3 dp at a density of 2). */
    private static final Box CARD = new Box(0, 0, 900, 270, 0);
    /** The line of the bar, as high as its dot of 7.2 dp; its times 8.2 dp under it. */
    private static final Box BAR = new Box(225, 175, 770, 189.4f, 0);
    private static final Box TIMES = new Box(225, 205.8f, 770, 240, 0);
    private static final Box COLUMN = new Box(225, 30, 770, 240, 0);
    private static final Box ROUND = new Box(808, 104, 870, 166, 0);
    /** 4 dp of room around the line of the bar, corners of 6 dp, at a density of 2. */
    private final CardMarks marks = new CardMarks(34.6f, 8, 12);

    private static void assertBox(float left, float top, float right, float bottom,
            float radius, Box box) {
        assertEquals(left, box.left, DELTA);
        assertEquals(top, box.top, DELTA);
        assertEquals(right, box.right, DELTA);
        assertEquals(bottom, box.bottom, DELTA);
        assertEquals(radius, box.radius, DELTA);
    }

    /** The frame is the whole card, on its rounded corners: its rim only, inside it. */
    @Test public void theFrameIsMarkedOnTheEdgeOfTheCard() {
        Box frame = marks.of(Stop.FRAME, CARD, BAR, COLUMN, ROUND);
        assertBox(0, 0, 900, 270, 34.6f, frame);
        assertFalse(frame.halo);
    }

    /** The bar is marked around its line alone, 4 dp around it, with its halo. */
    @Test public void theBarIsMarkedAroundItsLineAlone() {
        Box bar = marks.of(Stop.BAR, CARD, BAR, COLUMN, ROUND);
        assertBox(217, 167, 778, 197.4f, 12, bar);
        assertTrue(bar.halo);
        assertTrue("the mark stays clear of the times", bar.bottom < TIMES.top);
    }

    /**
     * The card gives the marks the box of the line of its bar, never that of the block that
     * holds the line and its times.
     */
    @Test public void theCardMarksTheLineOfItsBarWithoutItsTimes() throws Exception {
        String source = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(
                "src/main/java/tv/mooncast/receiver/card/MusicCard.java")),
                java.nio.charset.StandardCharsets.UTF_8);
        int start = source.indexOf("protected void dispatchDraw(");
        String marking = source.substring(start, source.indexOf("super.dispatchDraw", start));
        assertTrue(marking, marking.contains("? boxOf(progressView) : null"));
        assertFalse(marking, marking.contains("boxOf(progressBlock)"));
    }

    /** A track whose length is not said shows no bar: the words stand where it would be. */
    @Test public void aCardWithoutItsBarMarksItsWords() {
        Box bar = marks.of(Stop.BAR, CARD, null, COLUMN, ROUND);
        assertBox(217, 22, 778, 248, 12, bar);
        assertTrue(bar.halo);
    }

    /** The button is its round, with its halo. */
    @Test public void theButtonIsMarkedOnItsRound() {
        Box button = marks.of(Stop.BUTTON, CARD, BAR, COLUMN, ROUND);
        assertBox(808, 104, 870, 166, 31, button);
        assertTrue(button.halo);
    }

    @Test public void noStopNoMark() {
        assertNull(marks.of(null, CARD, BAR, COLUMN, ROUND));
    }
}
