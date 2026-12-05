package tv.mooncast.receiver.card;

import java.util.Arrays;

/**
 * What a card in a window of its own ({@link CardWindow}) says in the log of where its window
 * rests, without Android: where Android put that window for the app, its size and that of
 * the screen, each time it rests somewhere else, and once its window shows again after it was
 * hidden, as under a video or under another card. It is the place the app knows, not that of
 * the surface Android draws: if the card is seen in a corner of the screen again, a line in
 * the middle says Android drew its surface elsewhere, a line at
 * the corner that the window itself was there.
 *
 * <p>A place is said once it has held {@link #HOLD_MS}: a window laid out anew is drawn for a
 * frame at places it leaves at once, as a telephone turned (a card of the width of the screen
 * before at 0,693, then its own place 40 ms later) or as a line of the card came.
 *
 * <p>Used from the main thread only.
 */
final class CardRestNote {
    /** How long a place must hold before it is said, in milliseconds. */
    static final long HOLD_MS = 250;

    /** What the last line said: its place, its size and that of the screen. */
    private int[] said;
    /** The place at rest that waits to be said, and since when; null when none waits. */
    private int[] held;
    private long heldSince;
    private boolean hidden;
    private boolean shownAgain;

    /** The window of the card is seen, or not. */
    void seen(boolean visible) {
        if (!visible) {
            hidden = true;
        } else if (hidden) {
            hidden = false;
            shownAgain = true;
        }
    }

    /**
     * The line to log for the window of the card {@code title} at {@code nowMs}, at
     * {@code left, top} on the screen and {@code width} by {@code height}, on a screen
     * {@code screenWidth} by {@code screenHeight}; null when there is nothing to say: it
     * moves, it was never laid out, it rests where the last line said, or it has not rested
     * there {@link #HOLD_MS} yet. That its window was shown again is said on the first line
     * said after.
     */
    String at(CharSequence title, boolean resting, int left, int top, int width, int height,
            int screenWidth, int screenHeight, long nowMs) {
        int[] now = {left, top, width, height, screenWidth, screenHeight};
        if (!resting || width <= 0 || height <= 0
                || (!shownAgain && Arrays.equals(now, said))) {
            held = null;
            return null;
        }
        if (!Arrays.equals(now, held)) {
            held = now;
            heldSince = nowMs;
            return null;
        }
        if (nowMs - heldSince < HOLD_MS) return null;
        boolean again = shownAgain;
        said = now;
        held = null;
        shownAgain = false;
        return "The card " + title + " rests at " + left + "," + top + ", " + width + " x "
                + height + ", on a screen of " + screenWidth + " x " + screenHeight
                + (again ? ", its window shown again" : "");
    }

    /**
     * Whether a place waits to be said: the window is to be looked at again {@link #HOLD_MS}
     * from now, if nothing draws it before.
     */
    boolean waits() {
        return held != null;
    }
}
