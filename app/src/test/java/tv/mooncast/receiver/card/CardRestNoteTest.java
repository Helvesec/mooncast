package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * What a card says in the log of where its window rests ({@link CardRestNote}): the place
 * the app knows, which tells, if the card is seen in a corner again, whether its window was
 * there or only its surface. A place is said once it held.
 */
public class CardRestNoteTest {
    private static final String MUSIC = "MoonCast music";
    private static final long HELD = CardRestNote.HOLD_MS;

    private static String tv(CardRestNote note, int top, int height, long nowMs) {
        return note.at(MUSIC, true, 283, top, 1353, height, 1920, 1080, nowMs);
    }

    private static String turned(CardRestNote note, int left, int top, int width, int height,
            long nowMs) {
        return note.at(MUSIC, true, left, top, width, height, 1080, 1920, nowMs);
    }

    /** The card of the music at rest in the middle of a television, said once it held. */
    @Test public void aCardSaysWhereItRestsOnceItHeld() {
        assertEquals(250, CardRestNote.HOLD_MS);
        CardRestNote note = new CardRestNote();
        assertNull(tv(note, 306, 468, 1000));
        assertTrue(note.waits());
        assertNull(tv(note, 306, 468, 1000 + HELD - 1));
        assertEquals("The card MoonCast music rests at 283,306, 1353 x 468, on a screen of "
                + "1920 x 1080", tv(note, 306, 468, 1000 + HELD));
        assertFalse(note.waits());
        assertNull(tv(note, 306, 468, 5000));
        assertFalse(note.waits());
    }

    /** A new line, of the album or « Paused », moves the window: said again once it held. */
    @Test public void aCardSaysItAgainOnceItRestsElsewhere() {
        CardRestNote note = new CardRestNote();
        tv(note, 306, 468, 0);
        tv(note, 306, 468, HELD);
        assertNull(tv(note, 273, 534, 1000));
        assertEquals("The card MoonCast music rests at 283,273, 1353 x 534, on a screen of "
                + "1920 x 1080", tv(note, 273, 534, 1000 + HELD));
        // A telephone turned: the same window on another screen.
        assertNull(note.at(MUSIC, true, 283, 273, 1353, 534, 1080, 1920, 2000));
        assertEquals("The card MoonCast music rests at 283,273, 1353 x 534, on a screen of "
                + "1080 x 1920", note.at(MUSIC, true, 283, 273, 1353, 534, 1080, 1920,
                2000 + HELD));
    }

    /**
     * A place held for one frame is not said: as a line of the card comes, its window is
     * drawn 335 pixels high, then 336 20 ms later; one line
     * only, of the last.
     */
    @Test public void aPlaceHeldForOneFrameIsNotSaid() {
        CardRestNote note = new CardRestNote();
        assertNull(turned(note, 54, 792, 972, 335, 0));
        assertNull(turned(note, 54, 792, 972, 336, 20));
        assertNull(turned(note, 54, 792, 972, 336, 20 + HELD - 1));
        assertEquals("The card MoonCast music rests at 54,792, 972 x 336, on a screen of "
                + "1080 x 1920", turned(note, 54, 792, 972, 336, 20 + HELD));
        // Away for one frame, and back where it was said: nothing.
        assertNull(turned(note, 54, 812, 972, 294, 1000));
        assertNull(turned(note, 54, 792, 972, 336, 1017));
        assertFalse(note.waits());
        assertNull(turned(note, 54, 792, 972, 336, 2000));
    }

    /** As it moves, nothing is said, and nothing waits: each frame is a new place. */
    @Test public void aMovingCardSaysNothing() {
        CardRestNote note = new CardRestNote();
        assertNull(note.at(MUSIC, false, 283, 315, 1353, 468, 1920, 1080, 0));
        assertFalse(note.waits());
        assertNull(tv(note, 306, 468, 100));
        // It moves again before the place held: the wait starts over once it rests.
        assertNull(note.at(MUSIC, false, 283, 310, 1353, 468, 1920, 1080, 200));
        assertFalse(note.waits());
        assertNull(tv(note, 306, 468, 400));
        assertNull(tv(note, 306, 468, 400 + HELD - 1));
        assertEquals("The card MoonCast music rests at 283,306, 1353 x 468, on a screen of "
                + "1920 x 1080", tv(note, 306, 468, 400 + HELD));
        // Not laid out yet.
        CardRestNote laid = new CardRestNote();
        assertNull(laid.at(MUSIC, true, 0, 0, 0, 0, 1920, 1080, 0));
        assertFalse(laid.waits());
    }

    /**
     * Once its window shows again, after a video or under another card, it says where it
     * rests, though it rests where it did; the window of a telephone turned under the video
     * is first drawn at 0,693 and as wide as the screen was, then at its place 40 ms later:
     * that its window shows again is said of that place.
     */
    @Test public void aCardSaysWhereItRestsOnceItsWindowShowsAgain() {
        CardRestNote note = new CardRestNote();
        tv(note, 306, 468, 0);
        tv(note, 306, 468, HELD);
        note.seen(false);
        note.seen(true);
        assertNull(tv(note, 306, 468, 1000));
        assertTrue(note.waits());
        assertEquals("The card MoonCast music rests at 283,306, 1353 x 468, on a screen of "
                + "1920 x 1080, its window shown again", tv(note, 306, 468, 1000 + HELD));
        assertNull(tv(note, 306, 468, 5000));
        // Shown again while it moves: said once it rests, and held.
        note.seen(false);
        note.seen(true);
        assertNull(note.at(MUSIC, false, 283, 315, 1353, 468, 1920, 1080, 6000));
        assertNull(tv(note, 306, 468, 6100));
        assertEquals("The card MoonCast music rests at 283,306, 1353 x 468, on a screen of "
                + "1920 x 1080, its window shown again", tv(note, 306, 468, 6100 + HELD));
        // Turned under the video.
        note.seen(false);
        note.seen(true);
        assertNull(turned(note, 0, 693, 1353, 534, 9000));
        assertNull(turned(note, 54, 768, 972, 384, 9040));
        assertEquals("The card MoonCast music rests at 54,768, 972 x 384, on a screen of "
                + "1080 x 1920, its window shown again", turned(note, 54, 768, 972, 384,
                9040 + HELD));
        assertNull(turned(note, 54, 768, 972, 384, 9900));
    }

    /** Its window shown the first time, or while it was not hidden, is not shown again. */
    @Test public void aWindowShownTheFirstTimeIsNotShownAgain() {
        CardRestNote note = new CardRestNote();
        note.seen(true);
        tv(note, 306, 468, 0);
        assertEquals("The card MoonCast music rests at 283,306, 1353 x 468, on a screen of "
                + "1920 x 1080", tv(note, 306, 468, HELD));
        note.seen(true);
        assertNull(tv(note, 306, 468, 1000));
        assertFalse(note.waits());
    }
}
