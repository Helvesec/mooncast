package tv.mooncast.receiver.card;

import android.content.res.Resources;
import android.graphics.Typeface;
import android.graphics.fonts.Font;
import android.graphics.fonts.FontFamily;
import android.graphics.fonts.FontStyle;
import android.util.Log;
import java.io.IOException;
import tv.mooncast.receiver.LogcatLog;
import tv.mooncast.receiver.R;

/**
 * The weights the cards write Instrument Sans in. The font is variable: one file draws every
 * weight from 400 to 700,
 * and each use below sets its own on the axis of the font. A typeface per weight is built
 * once, the first time it is asked for, and kept for the life of the process.
 */
public enum CardFont {
    /** A sentence, the state of a card, a small line. */
    TEXT(400),
    /** The figures of a code and the words of a quiet button. */
    BOOK(450),
    /** The clock, the name of the receiver, the title of a track and of
     *  the message of the network. */
    MEDIUM(500),
    /** The title of a card. */
    TITLE(550),
    /** The words of a button. */
    BUTTON(600),
    /** The bold title of the music screen and its card. */
    LOGO(700);

    /**
     * The feature that sets every figure to one width, so that a time does not shift as it
     * runs: font-variant-numeric: tabular-nums, in the
     * syntax of CSS font-feature-settings, which Android takes.
     */
    public static final String FIGURES_OF_ONE_WIDTH = "'tnum'";

    private static final String SYSTEM_FALLBACK = "sans-serif";
    private static final Typeface[] BUILT = new Typeface[values().length];

    /** Its value on the axis wght of the font. */
    public final int weight;

    CardFont(int weight) {
        this.weight = weight;
    }

    /** This weight in the syntax of CSS font-variation-settings, which Android takes. */
    public String variation() {
        return "'wght' " + weight;
    }

    /**
     * Instrument Sans at this weight. A character the font does not have, in the name of a
     * track say, is drawn in the font of the system. The default typeface of the system
     * when the font cannot be read, which only a damaged install would do.
     */
    public Typeface typeface(Resources resources) {
        synchronized (BUILT) {
            Typeface typeface = BUILT[ordinal()];
            if (typeface == null) {
                typeface = build(resources);
                BUILT[ordinal()] = typeface;
            }
            return typeface;
        }
    }

    private Typeface build(Resources resources) {
        try {
            Font font = new Font.Builder(resources, R.font.instrument_sans)
                    .setFontVariationSettings(variation())
                    .setWeight(weight)
                    .build();
            return new Typeface.CustomFallbackBuilder(new FontFamily.Builder(font).build())
                    .setStyle(new FontStyle(weight, FontStyle.FONT_SLANT_UPRIGHT))
                    .setSystemFallback(SYSTEM_FALLBACK)
                    .build();
        } catch (IOException | RuntimeException unreadable) {
            Log.w(LogcatLog.TAG, "Instrument Sans could not be read", unreadable);
            return Typeface.create(SYSTEM_FALLBACK, Typeface.NORMAL);
        }
    }
}
