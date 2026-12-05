package tv.mooncast.receiver;

/**
 * The sums of the card of a code, without Android: where its lines stand, laid out as the
 * style sheet of the design lays them. What
 * it lies on is {@link CardGround}'s, how wide it is {@code CardFit.box}'s.
 *
 * <p>CSS gives each line of text a box of its line height and sets the font in its middle:
 * what the line has more than the font, or less, is shared above and below it, the half
 * leading. A TextView of Android that does not pad its font is exactly as high as its font,
 * from its ascent to its descent. The card therefore puts the half leading of each line in
 * its margins, and lines of Android stand where those of CSS stand.
 */
final class PairingCodeCard {
    private PairingCodeCard() {}

    /**
     * What CSS adds above, and below, a font whose ascent is {@code ascent} (negative, as
     * Android gives it) and whose descent is {@code descent} in a line box {@code lineBox}
     * high: negative when the line is tighter than the font, as the figures of the code are.
     */
    static float halfLeading(float lineBox, float ascent, float descent) {
        return (lineBox - (descent - ascent)) / 2;
    }

    /**
     * The room between a block that keeps {@code below} under it and the next, which keeps
     * {@code above} over it: CSS does not add two margins that touch, it keeps the larger
     * (CSS 2, 8.3.1). The figures keep 1.9 cqw under them, the sentence 1.15 cqw over it.
     */
    static float collapsed(float below, float above) {
        return Math.max(below, above);
    }

    /**
     * A line of the card: its font at {@code size}, with its {@code ascent} (negative, as
     * Android gives it) and its {@code descent}, in a line box {@code lineHeight} times the
     * size, as the style sheet gives it.
     */
    static final class Line {
        final float size;
        final float lineHeight;
        final float ascent;
        final float descent;

        Line(float size, float lineHeight, float ascent, float descent) {
            this.size = size;
            this.lineHeight = lineHeight;
            this.ascent = ascent;
            this.descent = descent;
        }

        /** What CSS adds above the font of this line, and below it. */
        float halfLeading() {
            return PairingCodeCard.halfLeading(lineHeight * size, ascent, descent);
        }
    }

    /** The margins of the view of the figures and of that of the sentence, in px. */
    static final class Margins {
        final float figuresAbove;
        final float figuresBelow;
        final float sentenceAbove;
        final float sentenceBelow;

        Margins(float figuresAbove, float figuresBelow, float sentenceAbove,
                float sentenceBelow) {
            this.figuresAbove = figuresAbove;
            this.figuresBelow = figuresBelow;
            this.sentenceAbove = sentenceAbove;
            this.sentenceBelow = sentenceBelow;
        }
    }

    /**
     * The margins that put the {@code figures} and the {@code sentence}, each a TextView as
     * high as its font, where CSS puts their lines: the figures keep {@code figuresAbove}
     * over them and {@code figuresBelow} under them, the sentence {@code sentenceAbove} over
     * it, and each line has its half leading on both sides. The two margins between the
     * figures and the sentence collapse, as in CSS, and the half leading of each line is
     * added to the margins on its side.
     */
    static Margins margins(Line figures, Line sentence, float figuresAbove, float figuresBelow,
            float sentenceAbove) {
        float figuresLeading = figures.halfLeading();
        float sentenceLeading = sentence.halfLeading();
        return new Margins(figuresAbove + figuresLeading, figuresLeading,
                collapsed(figuresBelow, sentenceAbove) + sentenceLeading, sentenceLeading);
    }

    /**
     * The figures of {@code code} for {@code places} spans, one each, as the design sets
     * them apart. A code is four figures; one that were longer
     * would keep what is left in its last span, and one shorter would leave the last empty:
     * whatever the code, all of it is shown.
     */
    static String[] figures(String code, int places) {
        String[] figures = new String[places];
        for (int i = 0; i < places; i++) {
            int start = Math.min(i, code.length());
            int end = i == places - 1 ? code.length() : Math.min(i + 1, code.length());
            figures[i] = code.substring(start, end);
        }
        return figures;
    }

    /** Keeps all four figures at their requested font size, including accessibility scaling. */
    static int widthForFigures(int usual, float widest, float gap, int side) {
        return Math.max(usual, (int) Math.ceil(4 * widest + 3 * gap) + 2 * side);
    }

    /** What a reader of the screen says for {@code code}: its figures one by one. */
    static String spoken(String code) {
        StringBuilder spoken = new StringBuilder(2 * code.length());
        for (int i = 0; i < code.length(); i++) {
            if (i > 0) spoken.append(' ');
            spoken.append(code.charAt(i));
        }
        return spoken.toString();
    }
}
