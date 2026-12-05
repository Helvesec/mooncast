package tv.mooncast.receiver.card;

import static org.junit.Assert.*;
import org.junit.Test;

/** Requested areas never resize the glass; its measured size decides whether it fits. */
public final class BubblePlaceTest {
    @Test public void everyCoordinateMustBeFiniteInsideTheScreenAndOrdered() {
        for (float bad : new float[] {Float.NaN, Float.NEGATIVE_INFINITY,
                Float.POSITIVE_INFINITY, -0.01f, 1.01f}) {
            rejects(bad, 0, .8f, .8f);
            rejects(0, bad, .8f, .8f);
            rejects(0, 0, bad, .8f);
            rejects(0, 0, .8f, bad);
        }
        rejects(.5f, .1f, .5f, .8f);
        rejects(.1f, .5f, .8f, .5f);
        new BubbleRegion(0, 0, 1, 1);
    }

    @Test public void theDefaultCornerDoesNotDependOnCardHeight() {
        Rig rig = new Rig();
        for (int height : new int[] {232, 292, 600}) {
            rig.place(810, height, false);
            assertEquals(96, rig.x);
            assertEquals(130, rig.y);
        }
    }

    @Test public void theFirstMeasuredFrameAlreadyUsesTheRequestedPlace() {
        Rig rig = new Rig();
        rig.place(810, 0, false);
        rig.place.region(new BubbleRegion(.05f, .15f, .55f, .75f));
        rig.place(810, 292, false);
        assertEquals(96, rig.x);
        assertEquals(1080 - 162 - 292, rig.y);
        assertEquals(0, rig.runs);
    }

    @Test public void largeFontsAndLaterRowsMustFitWithoutShrinkingTheGlass() {
        Rig rig = new Rig();
        rig.place.region(new BubbleRegion(.05f, .1f, .55f, .5f));
        for (float font : new float[] {1, 1.5f, 2}) {
            int measured = Math.round(232 * font);
            rig.place(810, measured, false);
            assertEquals(font < 2 ? 1080 - 108 - measured : 130, rig.y);
        }
        rig.place(961, 232, false);
        assertEquals("the regular width does not fit, so restore the corner", 130, rig.y);
        rig.place(810, 232, false);
        assertEquals(740, rig.y);
        rig.place.region(null);
        rig.place(810, 232, false);
        assertEquals(130, rig.y);
    }

    @Test public void inwardPixelRoundingNeverBorrowsPixelsOutsideTheArea() {
        BubbleRegion region = new BubbleRegion(.1001f, .1001f, .5001f, .5001f);
        assertTrue(region.fits(1000, 1000, 399, 399));
        assertFalse(region.fits(1000, 1000, 400, 399));
        assertFalse(region.fits(1000, 1000, 399, 400));
    }

    @Test public void aNewRequestAndItsWithdrawalStartAtTheCurrentFrame() {
        Rig rig = new Rig();
        rig.place(810, 232, false);
        assertFalse(rig.place.passesTouch());
        rig.place.region(new BubbleRegion(.2f, .1f, .8f, .8f));
        rig.place(810, 232, true);
        assertEquals(96, rig.x);
        assertEquals(130, rig.y);
        BubblePlace.Frame retired = rig.frame;
        rig.atBottom(200, 400);
        assertTrue(rig.place.passesTouch());
        rig.place.region(null);
        rig.place(810, 232, true);
        assertEquals(200, rig.fromX);
        assertEquals(448, rig.fromY);
        retired.at(384, 740);
        assertEquals(200, rig.x);
        assertEquals(400, rig.y);
        rig.atBottom(160, 350);
        assertTrue(rig.place.passesTouch());
        rig.frame.at(rig.toX, rig.toY);
        assertEquals(96, rig.x);
        assertEquals(130, rig.y);
        assertFalse(rig.place.passesTouch());
        rig.place.close();
        rig.frame.at(900, 900);
        assertEquals(96, rig.x);
    }

    @Test public void repeatedLayoutsDoNotRestartTheMoveAndRotationRechecksFit() {
        Rig rig = new Rig();
        rig.place(810, 232, false);
        rig.place.region(new BubbleRegion(.2f, .1f, .8f, .8f));
        rig.place(810, 232, true);
        for (int i = 0; i < 40; i++) rig.place(810, 232, true);
        assertEquals(1, rig.runs);
        rig.atBottom(200, 400);
        rig.screenHeight = 1920;
        rig.place.place(1080, 1920, 810, 232, 54, 230, true);
        assertEquals(54, rig.toX);
        assertEquals(1458, rig.toY);
    }

    @Test public void aThumbnailOwnsItsExactFrameEvenDuringAMoveToTheSameCorner() {
        Rig rig = new Rig();
        rig.place(810, 232, false);
        rig.place.region(new BubbleRegion(.20f, .15f, .70f, .65f));
        rig.place(810, 232, true);
        BubblePlace.Frame old = rig.frame;
        BubbleRegion frame = new BubbleRegion(.20f, .15f, .70f, .65f, BubbleRegion.Shape.CARD);
        rig.place.region(frame);
        rig.place(frame.widthAt(1920), frame.heightAt(1080), true);
        assertEquals(384, rig.x);
        assertEquals(1080 - 702, rig.y);
        assertTrue(rig.place.passesTouch());
        old.at(96, 720);
        assertEquals(384, rig.x);
        assertEquals(1080 - 702, rig.y);
    }

    @Test public void aRejectedPlacementKeepsTheDefaultCornerInteractive() {
        Rig rig = new Rig();
        rig.place.region(new BubbleRegion(.05f, .1f, .055f, .11f));
        rig.place(810, 232, false);
        assertEquals(96, rig.x);
        assertEquals(130, rig.y);
        assertFalse(rig.place.passesTouch());
    }

    @Test public void resizingAChosenRegionKeepsItsTopWithoutStartingAnotherMove() {
        Rig rig = new Rig();
        rig.place.region(new BubbleRegion(.1f, 0, .8f, .8f));
        rig.place(810, 292, false);
        for (int height = 292; height <= 350; height++) {
            rig.place(810, height, true);
            assertEquals(0, 1080 - rig.y - height);
        }
        assertEquals(0, rig.runs);
    }

    @Test public void motionHasTheSameCurveAsCardResizingAndNoSingleFrameJump() {
        for (double cadence : new double[] {16, 1000.0 / 60, 20}) {
            int previous = 130;
            for (double ms = cadence; ms < 250; ms += cadence) {
                int current = BubblePlace.at(130, 740, (float) (ms / 250));
                assertEquals(CardSizeChange.sizeAt(130, 740, (float) (ms / 250)), current);
                assertTrue(current >= previous);
                assertTrue(current - previous < 90);
                previous = current;
            }
        }
        assertEquals(130, BubblePlace.at(130, 740, 0));
        assertEquals(740, BubblePlace.at(130, 740, 1));
    }

    @Test public void theAndroidAnimatorKeepsTheSystemDurationScale() throws Exception {
        String source = CardSource.body("BubblePlace", "static final class AndroidMotion");
        assertTrue(source.contains("animator.setDuration(MILLIS);"));
        assertTrue(source.contains("animator.setInterpolator(new LinearInterpolator());"));
        assertFalse(source.contains("getDurationScale"));
        assertFalse(source.contains("postDelayed"));
    }

    private static void rejects(float left, float top, float right, float bottom) {
        try { new BubbleRegion(left, top, right, bottom); fail("invalid region accepted"); }
        catch (IllegalArgumentException expected) { }
    }

    private static final class Rig implements BubblePlace.Motion {
        int x, y, fromX, fromY, toX, toY, runs, height;
        int screenHeight = 1080;
        final BubblePlace place = new BubblePlace(this,
                (left, top) -> { x = left; y = screenHeight - top - height; });
        BubblePlace.Frame frame;
        void place(int width, int height, boolean animate) {
            this.height = height;
            place.place(1920, 1080, width, height, 96, 130, animate);
        }
        void atBottom(int left, int bottom) { frame.at(left, screenHeight - bottom - height); }
        @Override public void run(int fromX, int fromY, int toX, int toY, BubblePlace.Frame frame) {
            this.fromX = fromX; this.fromY = fromY; this.toX = toX; this.toY = toY;
            this.frame = frame; runs++;
        }
        @Override public void cancel() { }
    }
}
