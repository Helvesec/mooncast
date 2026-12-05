package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class LetterboxLayoutTest {
    @Test public void aPictureOfTheSameShapeFillsTheScreen() {
        LetterboxLayout layout = LetterboxLayout.fit(1280, 720, 1920, 1080);
        assertEquals(1920, layout.width);
        assertEquals(1080, layout.height);
    }

    @Test public void aPortraitPhoneGetsBarsLeftAndRight() {
        LetterboxLayout layout = LetterboxLayout.fit(886, 1920, 1920, 1080);
        assertEquals(498, layout.width);
        assertEquals(1080, layout.height);
    }

    @Test public void aWiderPictureGetsBarsAboveAndBelow() {
        LetterboxLayout layout = LetterboxLayout.fit(1920, 800, 1920, 1080);
        assertEquals(1920, layout.width);
        assertEquals(800, layout.height);
    }

    @Test public void aFourByThreeTabletIsNotStretched() {
        LetterboxLayout layout = LetterboxLayout.fit(1440, 1080, 1920, 1080);
        assertEquals(1440, layout.width);
        assertEquals(1080, layout.height);
    }

    @Test public void anUnknownPictureSizeLeavesTheContainerSize() {
        LetterboxLayout layout = LetterboxLayout.fit(0, 0, 1920, 1080);
        assertEquals(1920, layout.width);
        assertEquals(1080, layout.height);
    }
}
