package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class SoundPlaceTest {
    /** Over another app, with the permission: the card, and MoonCast draws nothing else. */
    @Test public void overAnotherAppASoundShowsInItsCard() {
        assertEquals(SoundPlace.CARD, SoundPlace.of(true, false, false));
    }

    /**
     * Without the permission no card can be laid; over the home screen of the app none is
     * laid, its words under it; a telephone has that home screen in front: the screen.
     */
    @Test public void otherwiseASoundShowsOnItsScreen() {
        assertEquals(SoundPlace.SCREEN, SoundPlace.of(false, false, false));
        assertEquals(SoundPlace.SCREEN, SoundPlace.of(true, true, false));
        assertEquals(SoundPlace.SCREEN, SoundPlace.of(false, true, false));
    }

    /**
     * Nor over the screen of the music, the other scene of MoonCast with a card in its
     * middle: the card of the sound lay on that card for the whole sound.
     */
    @Test public void overTheScreenOfTheMusicASoundShowsOnItsScreen() {
        assertEquals(SoundPlace.SCREEN, SoundPlace.of(true, false, true));
        assertEquals(SoundPlace.SCREEN, SoundPlace.of(false, false, true));
        assertEquals(SoundPlace.SCREEN, SoundPlace.of(true, true, true));
    }
}
