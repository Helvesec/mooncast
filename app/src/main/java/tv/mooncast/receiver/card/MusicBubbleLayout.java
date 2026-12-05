package tv.mooncast.receiver.card;

/** Overlay proportions; the ordinary card keeps its XML geometry and text sizes. */
public final class MusicBubbleLayout {
    public static final float TEXT_SCALE = 1.2f;
    public final float width;
    public final float height;
    public final float paddingStart;
    public final float paddingEnd;
    public final float minimumVerticalPadding;
    public final float cover;
    public final float coverGap;
    public final float round;
    public final float sign;
    public final float ring;
    public final float roundGap;
    public final float roundRise;
    public final float barHeight;
    public final float dot;
    public final float progressExtension;
    public final float barStartOffset;

    private MusicBubbleLayout(float width) {
        float unit = width / 810;
        this.width = width;
        height = 232 * unit;
        paddingStart = 33 * unit;
        paddingEnd = 40 * unit;
        minimumVerticalPadding = 16 * unit;
        cover = 164 * unit;
        coverGap = 42 * unit;
        round = 64 * unit;
        sign = 35 * unit;
        ring = 36 * unit;
        roundGap = 26 * unit;
        roundRise = 7 * unit;
        barHeight = 6.5f * unit;
        dot = 15 * unit;
        progressExtension = 80 * unit;
        barStartOffset = unit;
    }

    public static MusicBubbleLayout at(float width) {
        if (!(width > 0)) throw new IllegalArgumentException("Empty music bubble");
        return new MusicBubbleLayout(width);
    }

    /** A taller text setting or state expands the card instead of clipping its words. */
    public float verticalPadding(float contentHeight) {
        return Math.max(minimumVerticalPadding, (height - contentHeight) / 2);
    }

    /** An extra state under the times moves the music group up by half that row. */
    public float roundRise(float stateRowHeight) {
        return roundRise + Math.max(0, stateRowHeight) / 2;
    }

    public float textLeft() { return paddingStart + cover + coverGap; }
    public float textRight() { return width - paddingEnd - round - roundGap; }
    /** The width of the column of the words. */
    public float textWidth() { return textRight() - textLeft(); }
    public float progressRight() { return textRight() + progressExtension; }
    public float progressStartMargin() { return barStartOffset - dot / 2; }
    public float progressEndMargin() { return -dot / 2; }
}
