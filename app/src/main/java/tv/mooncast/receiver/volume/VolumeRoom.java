package tv.mooncast.receiver.volume;

/**
 * Where the column of the volume stands on a screen of a given height, and how long its
 * line is there, without Android. Every length is in one unit, the pixels of the screen.
 *
 * <p>On a television, 540 dp high, the whole column stands in the middle of the height,
 * hud_band_spacing clear of the bands of the full HUD.
 * A lower screen, as a telephone on its side (640 by 360 dp), has no room for it there: the
 * column is moved the least that keeps it as clear of both bands, its line shortened to the
 * room left, never under {@link Sizes#leastLine}; with no room for such a line, the button
 * stands alone; with no room for the button, nothing is drawn. The same rule holds on every
 * screen. Videos supply the current measured band, including stacked choices; other screens
 * use the band estimate from the HUD dimensions.
 *
 * <p>Beside something it must not cover, as the card in the middle of the screen of the
 * music, the column is not drawn when it would come nearer to it than that spacing
 * ({@link #clearOf}), after it or, written from right to left, before it.
 */
public final class VolumeRoom {
    /** The lengths the room of the column is made of. */
    public static final class Sizes {
        /** The band of the top of the full HUD, from the top edge. */
        final float topBand;
        /** The band of the bottom of the full HUD, from the bottom edge. */
        final float bottomBand;
        /** What the column keeps from each band, and from what it must not cover. */
        final float clearance;
        final float button;
        /** Between the line and the button. */
        final float spacing;
        /** The whole line. */
        final float line;
        /** The shortest line drawn: under it the button stands alone. */
        final float leastLine;

        public Sizes(float topBand, float bottomBand, float clearance, float button,
                float spacing, float line, float leastLine) {
            this.topBand = topBand;
            this.bottomBand = bottomBand;
            this.clearance = clearance;
            this.button = button;
            this.spacing = spacing;
            this.line = line;
            this.leastLine = leastLine;
        }

        /** The same column, kept above the current measured HUD, including large text. */
        public Sizes withBottomBand(float measured) {
            return measured <= 0 || measured == bottomBand ? this
                    : new Sizes(topBand, measured, clearance, button, spacing, line, leastLine);
        }

        /**
         * The room of the column from the values of the HUD and of the volume, in one unit.
         * The bands are those of the full HUD: at the top its arrow with what is above and
         * under it, at the bottom its button with what is above and under it, the spacing
         * of its choices and those choices. This is an initial estimate: a video replaces
         * the bottom band with its measured height. The column keeps the band spacing
         * from each.
         */
        public static Sizes ofHud(float topPadding, float iconBox, float bandPadding,
                float playSize, float bandSpacing, float quickHeight, float button,
                float spacing, float line, float leastLine) {
            return new Sizes(2 * topPadding + iconBox,
                    2 * bandPadding + playSize + bandSpacing + quickHeight, bandSpacing, button,
                    spacing, line, leastLine);
        }
    }

    /**
     * What the column must not come near, from where it starts to where it ends, from the
     * left: the glass of a card in the middle of the screen, or nothing.
     */
    public static final class Avoided {
        /** Nothing: it starts after every place and ends before every place. */
        public static final Avoided NOTHING =
                new Avoided(Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY);

        public final float start;
        public final float end;

        public Avoided(float start, float end) {
            this.start = start;
            this.end = end;
        }

        /**
         * This while {@code seen}, nothing otherwise: the scene of a card gone from its
         * screen, for a video or a photo after a sound, hides nothing, and the column kept
         * clear of where its card was would stay hidden.
         */
        public Avoided whileSeen(boolean seen) {
            return seen ? this : NOTHING;
        }
    }

    /** Whether the column is drawn on this screen at all. */
    public final boolean fits;
    /** How long its line is; 0 for the button alone, with no spacing above it. */
    public final int line;
    /** How far its top is below the place that centres it in the height; above when negative. */
    public final int shift;

    private VolumeRoom(boolean fits, int line, int shift) {
        this.fits = fits;
        this.line = line;
        this.shift = shift;
    }

    /** The room of the column on a screen {@code height} high. */
    public static VolumeRoom of(Sizes sizes, float height) {
        float highest = sizes.topBand + sizes.clearance;
        float lowest = height - sizes.bottomBand - sizes.clearance;
        float room = lowest - highest;
        float line = Math.min(sizes.line, room - sizes.spacing - sizes.button);
        if (line < sizes.leastLine) line = 0;
        float column = line > 0 ? line + sizes.spacing + sizes.button : sizes.button;
        if (column > room) return new VolumeRoom(false, 0, 0);
        float centred = (height - column) / 2;
        float top = Math.max(highest, Math.min(centred, lowest - column));
        // Rounded away from the middle, away from the band it is moved from.
        double shift = top < centred ? Math.floor(top - centred) : Math.ceil(top - centred);
        return new VolumeRoom(true, (int) Math.floor(line), (int) shift);
    }

    /**
     * Whether the column is drawn: a level is shown, its screen has room for it or is not
     * measured yet ({@code room} null), and once it is laid out it stays clear of what
     * stands from {@code otherStart} to {@code otherEnd} ({@link #clearOf}).
     *
     * @param laidOut the column has a width: before, where it stands is not known
     * @param start where the column starts, from the left; {@code end} where it ends
     */
    public static boolean drawn(boolean shown, VolumeRoom room, Sizes sizes, boolean laidOut,
            float start, float end, float otherStart, float otherEnd) {
        boolean fits = room == null || room.fits;
        boolean clear = !laidOut || clearOf(start, end, otherStart, otherEnd, sizes.clearance);
        return shown && fits && clear;
    }

    /**
     * Whether a column from {@code start} to {@code end} stays {@code clearance} clear of
     * what stands from {@code otherStart} to {@code otherEnd}, after it or before it.
     */
    public static boolean clearOf(float start, float end, float otherStart, float otherEnd,
            float clearance) {
        return start >= otherEnd + clearance || end <= otherStart - clearance;
    }

    /**
     * Where the start of something {@code width} wide falls once it is drawn {@code scale}
     * times its size about its middle, at {@code middle}.
     */
    public static float startOf(float middle, float scale, float width) {
        return middle - scale * width / 2;
    }

    /**
     * Where the end of something {@code width} wide falls once it is drawn {@code scale}
     * times its size about its middle, at {@code middle}.
     */
    public static float endOf(float middle, float scale, float width) {
        return middle + scale * width / 2;
    }

    @Override public boolean equals(Object other) {
        if (!(other instanceof VolumeRoom)) return false;
        VolumeRoom room = (VolumeRoom) other;
        return fits == room.fits && line == room.line && shift == room.shift;
    }

    @Override public int hashCode() {
        return (fits ? 1 : 0) + 31 * (line + 31 * shift);
    }

    @Override public String toString() {
        return fits ? "line " + line + ", shift " + shift : "no room";
    }
}
