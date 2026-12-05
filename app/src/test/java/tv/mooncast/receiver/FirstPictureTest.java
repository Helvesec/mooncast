package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.PixelCopy;
import org.junit.Test;

/** The pill of the mirror screen before its first picture, state 17 of the design. */
public class FirstPictureTest {
    @Test public void theScreenWaitsUntilSomethingIsDrawn() {
        FirstPicture first = new FirstPicture();
        assertTrue(first.waiting());

        assertTrue(first.copied(FirstPicture.Copy.NOTHING_YET));
        assertTrue(first.copied(FirstPicture.Copy.NOTHING_YET));
        assertTrue(first.waiting());
        assertFalse(first.copied(FirstPicture.Copy.DRAWN));

        assertFalse(first.waiting());
        assertFalse("only the first picture is waited for",
                first.copied(FirstPicture.Copy.NOTHING_YET));
    }

    /** A surface that cannot be read is taken as drawn: the words never stay over a picture. */
    @Test public void whatCannotBeReadEndsTheWait() {
        FirstPicture first = new FirstPicture();

        assertFalse(first.copied(FirstPicture.Copy.UNREADABLE));

        assertFalse(first.waiting());
    }

    /** What PixelCopy answers: a copy made, nothing drawn yet, or anything else. */
    @Test public void theAnswersOfAndroidAreRead() {
        assertEquals(FirstPicture.Copy.DRAWN, FirstPicture.Copy.of(PixelCopy.SUCCESS));
        assertEquals(FirstPicture.Copy.NOTHING_YET,
                FirstPicture.Copy.of(PixelCopy.ERROR_SOURCE_NO_DATA));
        assertEquals(FirstPicture.Copy.UNREADABLE,
                FirstPicture.Copy.of(PixelCopy.ERROR_SOURCE_INVALID));
        assertEquals(FirstPicture.Copy.UNREADABLE, FirstPicture.Copy.of(PixelCopy.ERROR_TIMEOUT));
    }
}
