package tv.mooncast.receiver.media;

/**
 * One caption of a video as its player hands it over, at one moment: its words, with
 * their line breaks, and where the stream wants them. Most say nothing of a place and
 * stand at the foot of the picture; closed captions and some subtitles name a line and a
 * side, to stand by who speaks or off a title in the picture. Words only: a caption that
 * is an image is not one of these. Immutable.
 */
public final class Caption {
    /** Which point of the words a place is the place of. */
    public enum Anchor { START, MIDDLE, END }

    /** The words, a line break ('\n') between two lines. */
    public final String text;
    /**
     * Where the words stand from top to bottom, or NaN for the foot of the picture. A
     * share of the height of the picture, 0 its top and 1 its bottom; or, when
     * {@link #lineCounted}, a count of lines of text, from the top for 0 and more and
     * from the bottom for less, -1 being the last line.
     */
    public final float line;
    public final boolean lineCounted;
    /** The part of the words that stands at {@link #line}: their top, middle or foot. */
    public final Anchor lineAnchor;
    /** Where the words stand from left to right, as a share of the width; NaN for the middle. */
    public final float position;
    /** The part of the words that stands at {@link #position}. */
    public final Anchor positionAnchor;
    /** The side the lines are set against when they differ in length. */
    public final Anchor align;

    public Caption(String text, float line, boolean lineCounted, Anchor lineAnchor,
            float position, Anchor positionAnchor, Anchor align) {
        this.text = text;
        this.line = line;
        this.lineCounted = lineCounted;
        this.lineAnchor = lineAnchor;
        this.position = position;
        this.positionAnchor = positionAnchor;
        this.align = align;
    }

    /** A caption that says nothing of its place: centred at the foot of the picture. */
    public static Caption atTheFoot(String text) {
        return new Caption(text, Float.NaN, false, Anchor.START, Float.NaN, Anchor.MIDDLE,
                Anchor.MIDDLE);
    }

    @Override public String toString() {
        return "\"" + text.replace("\n", " / ") + "\""
                + (Float.isNaN(line) ? "" : " at line " + line + (lineCounted ? "" : " of 1"));
    }
}
