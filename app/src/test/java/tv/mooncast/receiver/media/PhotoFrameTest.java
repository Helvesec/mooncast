package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class PhotoFrameTest {
    @Test public void aPhotoOfAPhoneLeavesBlackOnBothSidesOfATelevision() {
        PhotoFrame frame = PhotoFrame.fit(4032, 3024, 0, 1920, 1080);
        assertEquals(1440, frame.width);
        assertEquals(1080, frame.height);
    }

    @Test public void aPhotoStoredLyingDownIsFramedUpright() {
        // Held upright, the phone stores 4032x3024 and says: turn it a quarter.
        PhotoFrame frame = PhotoFrame.fit(4032, 3024, 90, 1920, 1080);
        assertEquals(810, frame.width);
        assertEquals(1080, frame.height);
        PhotoFrame other = PhotoFrame.fit(4032, 3024, 270, 1920, 1080);
        assertEquals(810, other.width);
        assertEquals(1080, other.height);
    }

    @Test public void aHalfTurnKeepsTheSides() {
        PhotoFrame frame = PhotoFrame.fit(4032, 3024, 180, 1920, 1080);
        assertEquals(1440, frame.width);
        assertEquals(1080, frame.height);
    }

    @Test public void aPanoramaLeavesBlackAboveAndBelow() {
        PhotoFrame frame = PhotoFrame.fit(8000, 2000, 0, 1920, 1080);
        assertEquals(1920, frame.width);
        assertEquals(480, frame.height);
    }

    @Test public void aSmallPhotoIsEnlargedToTheScreen() {
        PhotoFrame frame = PhotoFrame.fit(320, 240, 0, 1920, 1080);
        assertEquals(1440, frame.width);
        assertEquals(1080, frame.height);
    }

    @Test public void aPhotoOfTheScreenProportionsFillsIt() {
        PhotoFrame frame = PhotoFrame.fit(3840, 2160, 0, 1920, 1080);
        assertEquals(1920, frame.width);
        assertEquals(1080, frame.height);
    }

    @Test public void theDecoderShrinksByThePowerOfTwoThatStillCoversTheFrame() {
        // 4032x3024 in a frame of 1440x1080: by 2 gives 2016x1512, by 4 would give 1008x756.
        assertEquals(2, PhotoFrame.sampleSize(4032, 3024, 0, 1920, 1080));
        // Turned a quarter, the frame is 810x1080 and the stored image covers 1080x810: by 2
        // gives 2016x1512, by 4 would leave 1008 for the 1080 it must cover.
        assertEquals(2, PhotoFrame.sampleSize(4032, 3024, 90, 1920, 1080));
        assertEquals(4, PhotoFrame.sampleSize(8064, 6048, 0, 1920, 1080));
        assertEquals(2, PhotoFrame.sampleSize(3840, 2160, 0, 1920, 1080));
    }

    @Test public void aPhotoNoLargerThanItsFrameIsReadWhole() {
        assertEquals(1, PhotoFrame.sampleSize(1920, 1080, 0, 1920, 1080));
        assertEquals(1, PhotoFrame.sampleSize(320, 240, 0, 1920, 1080));
        assertEquals(1, PhotoFrame.sampleSize(2000, 1500, 0, 1920, 1080));
    }

    @Test public void onlyWholeQuarterTurnsCount() {
        assertEquals(0, PhotoFrame.quarterTurns(0));
        assertEquals(1, PhotoFrame.quarterTurns(90));
        assertEquals(3, PhotoFrame.quarterTurns(-90));
        assertEquals(2, PhotoFrame.quarterTurns(540));
        assertEquals(0, PhotoFrame.quarterTurns(45));
    }

    @Test public void theOrientationOfTheFileGivesTheTurn() {
        assertEquals(0, PhotoFrame.rotationOfOrientation(1));
        assertEquals(180, PhotoFrame.rotationOfOrientation(3));
        assertEquals(90, PhotoFrame.rotationOfOrientation(6));
        assertEquals(270, PhotoFrame.rotationOfOrientation(8));
        assertEquals(0, PhotoFrame.rotationOfOrientation(0));
        assertEquals(0, PhotoFrame.rotationOfOrientation(2));
    }
}
