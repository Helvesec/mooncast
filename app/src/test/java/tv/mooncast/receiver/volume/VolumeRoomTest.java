package tv.mooncast.receiver.volume;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Lengths in dp, 1 px a dp, then 2 px a dp as on a television of 1920 by 1080 px. The bands
 * of the full HUD: 76 dp at the top, 151 dp at the bottom, the column 11 dp clear of each.
 */
public class VolumeRoomTest {
    private static VolumeRoom.Sizes sizes(float px) {
        return new VolumeRoom.Sizes(76 * px, 151 * px, 11 * px, 51 * px, 18 * px, 144 * px,
                48 * px);
    }

    private static final VolumeRoom.Sizes DP = sizes(1);

    /** Top and bottom of the column a room places on a screen {@code height} high. */
    private static float[] column(VolumeRoom room, float height) {
        float length = room.line > 0 ? room.line + 18 + 51 : 51;
        float top = (height - length) / 2 + room.shift;
        return new float[] {top, top + length};
    }

    /** Within a pixel, which the centring of the screen rounds in any case. */
    private static void clearOfTheBands(VolumeRoom room, float height) {
        float[] column = column(room, height);
        assertTrue(room + ": the top band", column[0] >= 76 + 11 - 1);
        assertTrue(room + ": the bottom band", column[1] <= height - 151 - 11 + 1);
    }

    /** The place of the specification, unchanged: y = 163.5 to 376.5 dp. */
    @Test public void theMeasuredHudBandKeepsLargeTypeClearOfTheVolumeButton() {
        for (int band : new int[] {151, 218, 278, 325}) {
            VolumeRoom.Sizes sizes = new VolumeRoom.Sizes(78, 151, 11, 51, 20, 163, 40)
                    .withBottomBand(band);
            VolumeRoom room = VolumeRoom.of(sizes, 540);
            if (!room.fits) continue;
            float column = room.line > 0 ? room.line + sizes.spacing + sizes.button : sizes.button;
            float bottom = (540 + column) / 2 + room.shift;
            assertTrue("volume reached the measured HUD", bottom <= 540 - band - 11);
            assertEquals(band, sizes.bottomBand, 0);
        }
    }

    @Test public void aTelevisionHasTheWholeColumnInTheMiddleOfItsHeight() {
        VolumeRoom room = VolumeRoom.of(DP, 540);
        assertTrue(room.fits);
        assertEquals(144, room.line);
        assertEquals(0, room.shift);
        assertEquals(163.5, column(room, 540)[0], 0);
        VolumeRoom pixels = VolumeRoom.of(sizes(2), 1080);
        assertEquals(288, pixels.line);
        assertEquals(0, pixels.shift);
    }

    /** A telephone held upright, and a tablet: higher than a television, the same column. */
    @Test public void aHigherScreenHasTheSameColumnInTheMiddle() {
        for (float height : new float[] {640, 740, 800, 1280}) {
            VolumeRoom room = VolumeRoom.of(DP, height);
            assertEquals(144, room.line);
            assertEquals(0, room.shift);
        }
    }

    /**
     * A telephone on its side, 640 by 360 dp: the whole column, centred, came over the times
     * and the end of the bar of the HUD up. The
     * 111 dp between the bands leave a line of 42 dp, shorter than 48: the button alone,
     * 11 dp above the bottom band, which starts at 209 dp.
     */
    @Test public void aTelephoneOnItsSideHasTheButtonAloneClearOfTheBands() {
        VolumeRoom room = VolumeRoom.of(DP, 360);
        assertTrue(room.fits);
        assertEquals(0, room.line);
        assertEquals(-8, room.shift);
        clearOfTheBands(room, 360);
        assertEquals(198, column(room, 360)[1], 0.5);
    }

    /** Lower than a television, higher than that telephone: a shorter line, moved up. */
    @Test public void aScreenSomewhatLowerHasAShorterLineClearOfTheBands() {
        VolumeRoom room = VolumeRoom.of(DP, 411);
        assertEquals(93, room.line);
        clearOfTheBands(room, 411);
        VolumeRoom almost = VolumeRoom.of(DP, 500);
        assertEquals(144, almost.line);
        assertTrue(almost.shift < 0);
        clearOfTheBands(almost, 500);
    }

    /** Every height from that of the button alone between the bands up: never over a band. */
    @Test public void noHeightPutsTheColumnOverABand() {
        for (int height = 300; height <= 1200; height++) {
            VolumeRoom room = VolumeRoom.of(DP, height);
            assertTrue(height + " dp", room.fits);
            assertTrue(height + " dp", room.line == 0 || room.line >= 48);
            assertTrue(height + " dp", room.line <= 144);
            clearOfTheBands(room, height);
        }
    }

    @Test public void withNoRoomForTheButtonNothingIsDrawn() {
        assertFalse(VolumeRoom.of(DP, 299).fits);
        assertFalse(VolumeRoom.of(DP, 0).fits);
    }

    /**
     * The screen of the music. On a television its card, 1.5 times 451.2 dp in the middle of
     * 960 dp, ends at 818.4 dp and the column starts at 870 dp. On 640 by 360 dp the card is
     * drawn 1.28 times as large, to 608 dp, and the column would start at 550 dp, over it.
     */
    @Test public void theColumnKeepsClearOfTheCardOfTheMusic() {
        float television = VolumeRoom.endOf(480, 1.5f, 451.2f);
        assertEquals(818.4, television, 0.01);
        assertEquals(141.6, VolumeRoom.startOf(480, 1.5f, 451.2f), 0.01);
        assertTrue(VolumeRoom.clearOf(870, 921, 141.6f, television, 11));
        float telephone = VolumeRoom.endOf(320, 576 / 451.2f, 451.2f);
        assertEquals(608, telephone, 0.01);
        assertEquals(32, VolumeRoom.startOf(320, 576 / 451.2f, 451.2f), 0.01);
        assertFalse(VolumeRoom.clearOf(550, 601, 32, telephone, 11));
        assertTrue(VolumeRoom.clearOf(100, 151, 0, 89, 11));
        assertFalse(VolumeRoom.clearOf(100, 151, 0, 89.5f, 11));
    }

    /**
     * Whether the column is drawn at all: a level shown, on a screen with room for it, or not
     * measured yet, and, once laid out, clear of what it must not cover; nothing to keep
     * clear of, it is.
     */
    @Test public void theColumnIsDrawnWithALevelRoomAndClearOfTheCard() {
        VolumeRoom room = VolumeRoom.of(DP, 540);
        VolumeRoom none = VolumeRoom.of(DP, 299);
        float far = Float.POSITIVE_INFINITY;
        float near = Float.NEGATIVE_INFINITY;
        assertTrue(VolumeRoom.drawn(true, room, DP, true, 870, 921, 141.6f, 818.4f));
        assertFalse("no level", VolumeRoom.drawn(false, room, DP, true, 870, 921, far, near));
        assertFalse("no room", VolumeRoom.drawn(true, none, DP, true, 870, 921, far, near));
        assertTrue("not measured yet", VolumeRoom.drawn(true, null, DP, true, 870, 921, far,
                near));
        assertTrue("nothing to keep clear of", VolumeRoom.drawn(true, room, DP, true, 550, 601,
                far, near));
        assertFalse("over the card", VolumeRoom.drawn(true, room, DP, true, 550, 601, 32, 608));
        assertTrue("not laid out yet", VolumeRoom.drawn(true, room, DP, false, 0, 0, 32, 608));
        assertFalse("too near, by the clearance of the sizes",
                VolumeRoom.drawn(true, room, DP, true, 828, 879, 141.6f, 818.4f));
    }

    /**
     * Written from right to left, Arabic or Hebrew, the column stands at the left, 39 to
     * 90 dp: clear of the card of a television, which starts at 141.6 dp, and over the card of
     * a telephone on its side, which starts at 32. Only a column after the card was known: on
     * the left it was never drawn on the screen of the music, television included.
     */
    @Test public void writtenFromRightToLeftTheColumnKeepsClearOfTheCardOnItsLeft() {
        assertTrue(VolumeRoom.clearOf(39, 90, 141.6f, 818.4f, 11));
        assertFalse(VolumeRoom.clearOf(39, 90, 32, 608, 11));
        assertTrue(VolumeRoom.clearOf(0, 51, 62, 600, 11));
        assertFalse(VolumeRoom.clearOf(0, 51, 61.5f, 600, 11));
    }

    /**
     * The card of a sound in the middle of the screen of a video, where no card can be laid
     * over the other apps. Upright, 360 dp wide, its glass from 18 to 342 dp and the column
     * from 270 to 321; on its side, 800 by 360 dp, the glass from 61.6 to 738.4 and the column
     * from 710 to 761: the column was drawn over the card, its line through the round.
     * On a television
     * the card ends at 818.4 dp; and once the card is gone, for a video after the sound,
     * the column is drawn again where the card was.
     */
    @Test public void theColumnKeepsClearOfTheCardOfASoundWhileItIsSeen() {
        VolumeRoom room = VolumeRoom.of(DP, 540);
        VolumeRoom.Avoided upright = new VolumeRoom.Avoided(18, 342);
        assertFalse("upright", drawnBeside(room, 270, 321, upright.whileSeen(true)));
        VolumeRoom.Avoided onItsSide = new VolumeRoom.Avoided(61.6f, 738.4f);
        assertFalse("on its side", drawnBeside(room, 710, 761, onItsSide.whileSeen(true)));
        VolumeRoom.Avoided television = new VolumeRoom.Avoided(141.6f, 818.4f);
        assertTrue("television", drawnBeside(room, 870, 921, television.whileSeen(true)));
        assertTrue("the card gone", drawnBeside(room, 270, 321, upright.whileSeen(false)));
        assertTrue("the card gone", drawnBeside(room, 710, 761, onItsSide.whileSeen(false)));
        assertTrue("nothing at first", drawnBeside(room, 270, 321, VolumeRoom.Avoided.NOTHING));
    }

    private static boolean drawnBeside(VolumeRoom room, float start, float end,
            VolumeRoom.Avoided avoided) {
        return VolumeRoom.drawn(true, room, DP, true, start, end, avoided.start, avoided.end);
    }
}
