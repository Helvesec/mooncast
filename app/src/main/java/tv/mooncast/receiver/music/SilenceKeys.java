package tv.mooncast.receiver.music;

import android.view.KeyEvent;

/**
 * The keys that command playback or a track change while the music shows
 * ({@link NowPlaying#onViewerKey}). On its screen, which has the focus: play/pause,
 * play, pause, and the centre of the pad or Enter, as the screen always took them. Through
 * the media session of Android while its card is laid: the media keys only, since the
 * pad and Enter belong to the app under the card.
 */
public final class SilenceKeys {
    private SilenceKeys() {}

    /** Whether {@code keyCode} commands playback on the screen of the music. */
    public static boolean onScreen(int keyCode) {
        return throughSession(keyCode) || keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                || keyCode == KeyEvent.KEYCODE_ENTER;
    }

    /** Whether {@code keyCode}, given to the media session of the card, does. */
    public static boolean throughSession(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                || keyCode == KeyEvent.KEYCODE_MEDIA_PLAY
                || keyCode == KeyEvent.KEYCODE_MEDIA_PAUSE
                || keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS
                || keyCode == KeyEvent.KEYCODE_MEDIA_NEXT
                || keyCode == KeyEvent.KEYCODE_MEDIA_REWIND
                || keyCode == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD;
    }

    /**
     * Whether an order given to the media session of the card is the viewer's, and may
     * command playback: only while Android says the device is awake. As the device goes to sleep, the
     * assistant of Google TV mutes it and orders the session to pause, again at each time the
     * output of the sound is opened anew, once a second: each order turned the sound, 33 to 41
     * times, and the viewer found the music silent at the wake one time in two, having touched
     * nothing; the assistant unmutes the device as it wakes, and gives no order to play. This is
     * the whole rule for a key of the remote; an order with no key just after the sleep is held
     * to {@link CardOrders} as well.
     *
     * @param deviceAwake Android says, as the order comes, that the device is awake
     */
    public static boolean fromViewer(boolean deviceAwake) {
        return deviceAwake;
    }
}
