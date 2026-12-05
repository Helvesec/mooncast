package tv.mooncast.receiver.volume;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class VolumeColumnTest {
    /** The line is sixteen steps of 9 dp, 144 dp: the red of a level is so many of them. */
    private static double redDp(VolumeColumn column) {
        return 144.0 * column.level / VolumeColumn.WHOLE_LEVEL;
    }

    @Test public void nothingIsDrawnForNoLevel() {
        VolumeColumn column = VolumeColumn.of(null);
        assertFalse(column.shown);
        assertFalse(column.line);
    }

    /** At 60 %, ten steps: 90 dp of red, 54 dp of the ground of the line above it. */
    @Test public void tenStepsOfSixteenAreNinetyDpOfRed() {
        VolumeColumn column = VolumeColumn.of(VolumeShown.of(-12));
        assertTrue(column.shown);
        assertTrue(column.line);
        assertEquals(VolumeColumn.Sign.SOUND, column.sign);
        assertEquals(6_250, column.level);
        assertEquals(90, redDp(column), 0);
    }

    @Test public void eachStepIsNineDpOfRed() {
        for (int steps = 1; steps <= VolumeShown.STEPS; steps++) {
            VolumeColumn column = VolumeColumn.of(VolumeShown.of(-1.875 * (16 - steps)));
            assertTrue(column.line);
            assertEquals(9.0 * steps, redDp(column), 0);
        }
        assertEquals(VolumeColumn.WHOLE_LEVEL, VolumeColumn.of(VolumeShown.of(0)).level);
    }

    /** No step: the button alone, its loudspeaker struck through, and no line at all. */
    @Test public void noStepIsTheButtonAloneStruckThrough() {
        for (double decibels : new double[] {-30, -144}) {
            VolumeColumn column = VolumeColumn.of(VolumeShown.of(decibels));
            assertTrue(column.shown);
            assertFalse(column.line);
            assertEquals(0, column.level);
            assertEquals(VolumeColumn.Sign.SILENT, column.sign);
        }
    }

    /** A single step is a line, with its loudspeaker: only silence strikes it through. */
    @Test public void oneStepIsALineAndASound() {
        VolumeColumn column = VolumeColumn.of(VolumeShown.of(-28.125));
        assertTrue(column.line);
        assertEquals(VolumeColumn.Sign.SOUND, column.sign);
        assertEquals(9, redDp(column), 0);
    }

    /**
     * A window that holds a SurfaceView tells the system which of it is clear only when it is
     * laid out: the column coming, going, or losing or finding its line must be laid out, or
     * the system can keep omitting that part of the window over a mirrored picture.
     * A level that moves within its line, or a
     * sign that changes in its button, needs nothing of the sort.
     */
    @Test public void whatComesGoesOrChangesItsShapeIsLaidOutAnew() {
        VolumeColumn none = VolumeColumn.of(null);
        VolumeColumn ten = VolumeColumn.of(VolumeShown.of(-12));
        VolumeColumn nine = VolumeColumn.of(VolumeShown.of(-13.875));
        VolumeColumn silent = VolumeColumn.of(VolumeShown.of(-144));
        VolumeColumn silentToo = VolumeColumn.of(VolumeShown.of(-30));
        assertTrue(ten.reshapes(none));
        assertTrue(none.reshapes(ten));
        assertTrue(silent.reshapes(ten));
        assertTrue(ten.reshapes(silent));
        assertTrue(silent.reshapes(none));
        assertFalse(nine.reshapes(ten));
        assertFalse(silentToo.reshapes(silent));
        assertFalse(none.reshapes(VolumeColumn.of(null)));
    }
}
