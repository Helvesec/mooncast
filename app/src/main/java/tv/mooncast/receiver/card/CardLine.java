package tv.mooncast.receiver.card;

import android.widget.TextView;

/**
 * The height of a line of a card, as the style sheet of the design gives it: CSS makes a
 * line {@code line-height} times the size of its text, whatever the font. The line Android
 * would multiply is the one the font asks for, 1.22 times the size of Instrument Sans: every
 * card sets its lines here instead, so that a sentence stands as high on one card as on
 * another.
 */
public final class CardLine {
    private CardLine() {}

    /** The height of a line {@code share} times the size {@code size} of its text, in pixels. */
    public static int height(float share, float size) {
        return Math.round(share * size);
    }

    /** Sets the lines of {@code text} {@code share} times the size of its text as it is now. */
    public static void set(TextView text, float share) {
        text.setLineHeight(height(share, text.getTextSize()));
    }
}
