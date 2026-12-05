package tv.mooncast.receiver.music;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;
import org.junit.Test;

public final class SilenceKeysTest {
    @Test public void theScreenTakesTheMediaKeysThePadAndEnter() {
        for (int key : new int[] {KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY,
                KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_PREVIOUS,
                KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_REWIND,
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER}) {
            assertTrue(String.valueOf(key), SilenceKeys.onScreen(key));
        }
        assertFalse(SilenceKeys.onScreen(KeyEvent.KEYCODE_DPAD_LEFT));
        assertFalse(SilenceKeys.onScreen(KeyEvent.KEYCODE_BACK));
    }

    /** Under the card the pad moves the app under it: only the media keys are the card's. */
    @Test public void theCardTakesTheMediaKeysOnly() {
        assertTrue(SilenceKeys.throughSession(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE));
        assertTrue(SilenceKeys.throughSession(KeyEvent.KEYCODE_MEDIA_PLAY));
        assertTrue(SilenceKeys.throughSession(KeyEvent.KEYCODE_MEDIA_PAUSE));
        for (int key : new int[] {KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_NEXT,
                KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD}) {
            assertTrue(SilenceKeys.throughSession(key));
        }
        assertFalse(SilenceKeys.throughSession(KeyEvent.KEYCODE_DPAD_CENTER));
        assertFalse(SilenceKeys.throughSession(KeyEvent.KEYCODE_ENTER));
        assertFalse(SilenceKeys.throughSession(KeyEvent.KEYCODE_DPAD_DOWN));
    }

    /**
     * An order of the media session of the card while the device is not awake is not the
     * viewer's: the assistant of Google TV orders a pause as the device sleeps, again and again,
     * and each order turned the sound.
     */
    @Test public void anOrderOfTheSessionIsTheViewersOnlyOnAnAwakeDevice() {
        assertFalse(SilenceKeys.fromViewer(false));
        assertTrue(SilenceKeys.fromViewer(true));
    }
}
