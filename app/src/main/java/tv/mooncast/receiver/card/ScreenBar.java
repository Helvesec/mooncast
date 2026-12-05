package tv.mooncast.receiver.card;

import android.view.KeyEvent;

/**
 * Whether the bar of the music screen is selected: the one row its panel of commands offers
 * the arrows. Up or Down select it while the panel shows a bar with its times, and leave it
 * again, as they leave the rows of a list; a key held down does it once. Left and Right on the
 * selected bar move the track (music/BarAim); OK and the media keys keep their play/pause.
 * A key that only brings the hidden panel back, or a panel without its bar, leaves nothing
 * selected. Only the line of the bar takes the mark, never its times
 * ({@link MusicScreenDrawing#barMark}).
 *
 * <p>Nothing of a key is read but its code and whether it repeats. Used from the main
 * thread only.
 */
public final class ScreenBar {
    private boolean marked;

    /**
     * A key of the remote went down, or repeats.
     *
     * @param repeats how many times it repeated since it went down
     * @param hidden the panel was hidden as the key came: the key brings it back
     * @param barShown the panel shows the bar of the track, with its times
     * @return whether the key does nothing more than bring the hidden panel back
     */
    public boolean key(int code, int repeats, boolean hidden, boolean barShown) {
        boolean vertical = code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN;
        if (hidden || !barShown) marked = false;
        else if (vertical && repeats == 0) marked = !marked;
        return hidden && vertical;
    }

    /** Whether the bar is selected, while the panel shows it. */
    public boolean marked(boolean barShown) {
        return marked && barShown;
    }
}
