package tv.mooncast.receiver.media;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Where the captions of a video are drawn over its picture, line by line. The screen
 * draws what this says: the sums are here, tested without a screen.
 *
 * <ul>
 * <li>A caption that names no place stands in the middle at the foot of the
 * picture.</li>
 * <li>A caption that names a place stands there: a share of the picture, or a line of
 * text counted from its top or from its bottom, as closed captions give theirs and as
 * the subtitles of a stream are handed over when they name none: on the last line.</li>
 * <li>None comes closer than {@link #EDGE} to an edge of the picture, where a
 * television may cut, nor lower than the limit given at the bottom: the top of the bar of
 * the video while that bar is up, nor higher than the one given at the top: the bottom of
 * the band of the top of the HUD while it is up, where its arrow is. One that would is
 * moved, whole, the least that keeps it clear; of the two limits, the one at the bottom
 * is kept, the last line being the last one read.</li>
 * <li>A picture narrower than the screen has black bands beside it, and its text is no
 * smaller for that: a line is as long as the screen holds it, and broken no sooner. A
 * caption wider than the picture covers it from one free edge to the other and runs
 * over the bands, as far as the edge left free of the screen.</li>
 * <li>None covers another. Of two that would stand at the same place the second stands
 * on the first, which does not move when the second comes; when there is no room left
 * above for it, it stands under it, as two kept under the band of the top of the HUD do;
 * when there is none there either, it is drawn where it stands.</li>
 * </ul>
 */
public final class CaptionLayout {
    /** The share of the picture left free along each of its edges. */
    public static final float EDGE = 0.05f;
    /**
     * The height of the text as a share of the height of the picture: fifteen lines,
     * which closed captions count on, in the four fifths of it that are safe.
     */
    public static final float TEXT = 0.8f / 15;
    /**
     * The least the text is, as a share of the shorter side of the screen, for a picture
     * that is a band across it: read from across a room all the same.
     */
    public static final float LEAST_TEXT = 0.035f;
    /**
     * The narrowest picture that size of text is made for, its width to its height: the
     * fifteen lines of closed captions are thirty-two characters long across one.
     */
    public static final float NARROWEST = 4f / 3;

    /** One line of a caption: its words and where they begin. */
    public static final class Line {
        public final String text;
        /** The left end of the words. */
        public final float left;
        /** The top of the line, which is as high as every line. */
        public final float top;
        public final float width;

        Line(String text, float left, float top, float width) {
            this.text = text;
            this.left = left;
            this.top = top;
            this.width = width;
        }
    }

    /** One caption, laid out: the ground behind all its lines, and the lines. */
    public static final class Block {
        public final float left;
        public final float top;
        public final float right;
        public final float bottom;
        public final List<Line> lines;

        Block(float left, float top, float right, float bottom, List<Line> lines) {
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
            this.lines = Collections.unmodifiableList(lines);
        }
    }

    /**
     * The picture of a video on its screen, in whose middle it is, and what follows
     * from where it is for its captions: how high their text is, and how much of the
     * screen is beside the picture for a line longer than the picture is wide.
     */
    public static final class Frame {
        public final float left;
        public final float top;
        public final float right;
        public final float bottom;
        private final float screenWidth;
        private final float screenHeight;

        Frame(float left, float top, float right, float bottom, float screenWidth,
                float screenHeight) {
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
            this.screenWidth = screenWidth;
            this.screenHeight = screenHeight;
        }

        /** The height of the text over this picture: see {@link CaptionLayout#textSize}. */
        public float textSize(float scale) {
            return CaptionLayout.textSize(bottom - top, screenWidth, screenHeight, scale);
        }

        /**
         * The captions laid out over this picture: see {@link CaptionLayout#of}.
         *
         * @param clearBelow how much of the bottom of the screen what is laid over the video
         *     takes, which captions stay above; 0 for none
         * @param clearAbove how much of the top of the screen it takes, which captions stay
         *     under; 0 for none
         */
        public List<Block> lay(List<Caption> said, float clearBelow, float clearAbove,
                float lineHeight, float pad, CueLines.Measure measure) {
            return lay(said, clearBelow, clearAbove, 0, lineHeight, pad, measure);
        }

        /**
         * As {@link #lay(List, float, float, float, float, CueLines.Measure)}, with
         * {@code clearRight} of the right of the screen taken by a panel of the HUD, which
         * captions stay left of: their lines are broken and moved the least that keeps them
         * there; 0 for none.
         */
        public List<Block> lay(List<Caption> said, float clearBelow, float clearAbove,
                float clearRight, float lineHeight, float pad, CueLines.Measure measure) {
            // The picture is in the middle: as much of the screen is on either side of it.
            return of(said, left, top, right, bottom, left, screenHeight - clearBelow,
                    clearAbove, screenWidth - clearRight, lineHeight, pad, measure);
        }

        /**
         * How high above the bottom of the screen the captions said stand laid out with
         * {@code clearBelow} and {@code clearAbove} taken ({@link CaptionLayout#heights}),
         * whatever the screen takes now: the screen tells the title of the HUD how high they
         * stand under the full HUD, up or not, so that the title is in its place as soon as
         * the HUD rises, as the reference layout's is.
         */
        public float[] heightsUnder(List<Caption> said, float clearBelow, float clearAbove,
                float lineHeight, float pad, CueLines.Measure measure) {
            return heightsUnder(said, clearBelow, clearAbove, 0, lineHeight, pad, measure);
        }

        /** As the above, with {@code clearRight} taken as {@link #lay} takes it. */
        public float[] heightsUnder(List<Caption> said, float clearBelow, float clearAbove,
                float clearRight, float lineHeight, float pad, CueLines.Measure measure) {
            return heights(lay(said, clearBelow, clearAbove, clearRight, lineHeight, pad,
                    measure), screenHeight);
        }
    }

    private CaptionLayout() {}

    /**
     * Where a picture is on its screen.
     *
     * @param pictureWidth how wide the picture is drawn, and so for its height; 0 while
     *     nobody knows, and the picture is then taken to cover the screen
     */
    public static Frame frame(float screenWidth, float screenHeight, float pictureWidth,
            float pictureHeight) {
        boolean sized = pictureWidth > 0 && pictureHeight > 0;
        float width = sized ? Math.min(pictureWidth, screenWidth) : screenWidth;
        float height = sized ? Math.min(pictureHeight, screenHeight) : screenHeight;
        float left = (screenWidth - width) / 2;
        float top = (screenHeight - height) / 2;
        return new Frame(left, top, left + width, top + height, screenWidth, screenHeight);
    }

    /**
     * The height of the text: by the height of the picture, counted no taller than the
     * narrowest picture the text is made for would be across this screen. A screen held
     * upright gives lines its width to be written in, not its height, whatever stands
     * taller on it: the picture, or the screen itself.
     *
     * @param scale what the size of the subtitles the viewer chose multiplies it by, 1 for
     *     Medium ({@link SubtitleStyle#scale})
     */
    public static float textSize(float pictureHeight, float screenWidth, float screenHeight,
            float scale) {
        float sized = Math.min(pictureHeight, screenWidth / NARROWEST) * TEXT;
        float least = Math.min(screenWidth, screenHeight) * LEAST_TEXT;
        return Math.max(sized, least) * scale;
    }

    /**
     * @param said the captions shown now, in the order the player gives them
     * @param left the left edge of the picture on the screen, and so on for the others
     * @param beside how wide the screen is on either side of the picture, which is in
     *     its middle: 0 for a picture as wide as the screen
     * @param lowest what nothing is drawn under: the bottom of the picture, or less
     * @param ceiling what nothing is drawn over: the top of the screen, or more
     * @param lineHeight how high a line of text is
     * @param pad the ground left free on either side of the words of a line
     */
    public static List<Block> of(List<Caption> said, float left, float top, float right,
            float bottom, float beside, float lowest, float ceiling, float lineHeight,
            float pad, CueLines.Measure measure) {
        return of(said, left, top, right, bottom, beside, lowest, ceiling,
                Float.POSITIVE_INFINITY, lineHeight, pad, measure);
    }

    /**
     * As the above, with nothing drawn right of {@code wall}: the left edge of a panel of
     * the HUD, or more.
     */
    public static List<Block> of(List<Caption> said, float left, float top, float right,
            float bottom, float beside, float lowest, float ceiling, float wall,
            float lineHeight, float pad, CueLines.Measure measure) {
        float width = right - left;
        float height = bottom - top;
        float leftmost = left + EDGE * width;
        float rightmost = right - EDGE * width;
        // The same share of the screen is left free: its edges are what may be cut.
        float screen = width + 2 * beside;
        float farLeft = left - beside + EDGE * screen;
        float farRight = Math.min(right + beside - EDGE * screen, wall);
        float highest = Math.max(top + EDGE * height, ceiling);
        float floor = Math.min(lowest, bottom - EDGE * height);
        List<Block> blocks = new ArrayList<>();
        for (Caption caption : said) {
            List<String> texts = CueLines.of(caption.text, farRight - farLeft - 2 * pad, measure);
            if (texts.isEmpty()) continue;
            float[] widths = new float[texts.size()];
            float widest = 0;
            for (int i = 0; i < widths.length; i++) {
                widths[i] = measure.width(texts.get(i));
                widest = Math.max(widest, widths[i]);
            }
            float blockWidth = widest + 2 * pad;
            float blockHeight = widths.length * lineHeight;
            float blockLeft = from(Float.isNaN(caption.position) ? left + width / 2
                    : left + clamp(caption.position, 0, 1) * width, blockWidth,
                    Float.isNaN(caption.position) ? Caption.Anchor.MIDDLE
                            : caption.positionAnchor);
            // Within the free edges of the picture when it holds it; over both when
            // it does not, so that one a little too wide stands where the last stood.
            float held = rightmost - blockWidth;
            blockLeft = clamp(blockLeft, Math.min(leftmost, held), Math.max(leftmost, held));
            blockLeft = clamp(blockLeft, farLeft, farRight - blockWidth);
            float blockTop;
            if (Float.isNaN(caption.line)) {
                blockTop = floor - blockHeight;
            } else if (!caption.lineCounted) {
                blockTop = from(top + clamp(caption.line, 0, 1) * height, blockHeight,
                        caption.lineAnchor);
            } else {
                // The caption begins with the line counted, ends with it, or has its
                // middle in the middle of it.
                float counted = (caption.line >= 0 ? top : bottom) + caption.line * lineHeight;
                float within = caption.lineAnchor == Caption.Anchor.START ? 0
                        : caption.lineAnchor == Caption.Anchor.END ? lineHeight : lineHeight / 2;
                blockTop = from(counted + within, blockHeight, caption.lineAnchor);
            }
            // Its foot is kept clear before its head: the last line is the last one read.
            blockTop = Math.min(Math.max(blockTop, highest), floor - blockHeight);
            float stacked = stacked(blocks, blockLeft, blockTop, blockWidth, blockHeight,
                    highest, floor, true);
            if (Float.isNaN(stacked)) {
                stacked = stacked(blocks, blockLeft, blockTop, blockWidth, blockHeight,
                        highest, floor, false);
            }
            if (!Float.isNaN(stacked)) blockTop = stacked;
            List<Line> lines = new ArrayList<>();
            for (int i = 0; i < widths.length; i++) {
                float free = blockWidth - 2 * pad - widths[i];
                float indent = caption.align == Caption.Anchor.START ? 0
                        : caption.align == Caption.Anchor.END ? free : free / 2;
                lines.add(new Line(texts.get(i), blockLeft + pad + indent,
                        blockTop + i * lineHeight, widths[i]));
            }
            blocks.add(new Block(blockLeft, blockTop, blockLeft + blockWidth,
                    blockTop + blockHeight, lines));
        }
        return blocks;
    }

    /**
     * How high above the bottom of a screen {@code screenHeight} high each block stands, two
     * numbers for each: its foot, then its head. The title of the HUD stands above those
     * that would reach it ({@link tv.mooncast.receiver.hud.HudTitle#bottom}).
     */
    public static float[] heights(List<Block> blocks, float screenHeight) {
        float[] heights = new float[2 * blocks.size()];
        for (int i = 0; i < blocks.size(); i++) {
            heights[2 * i] = screenHeight - blocks.get(i).bottom;
            heights[2 * i + 1] = screenHeight - blocks.get(i).top;
        }
        return heights;
    }

    /**
     * Where a block that stands at {@code top} covers none laid before it: there, or on
     * them ({@code up}) or under them, each it would cover in turn; NaN when it would go
     * over {@code highest} or under {@code floor} first.
     */
    private static float stacked(List<Block> laid, float left, float top, float width,
            float height, float highest, float floor, boolean up) {
        // Each move takes it past one block: as many moves as blocks take it past all.
        for (int moves = 0; moves <= laid.size(); moves++) {
            Block under = covered(laid, left, top, width, height);
            if (under == null) return top;
            top = up ? under.top - height : under.bottom;
            if (top < highest || top + height > floor) return Float.NaN;
        }
        return Float.NaN;
    }

    /** The first block laid that one of this place and size would cover, or null. */
    private static Block covered(List<Block> laid, float left, float top, float width,
            float height) {
        for (Block block : laid) {
            if (left < block.right && block.left < left + width && top < block.bottom
                    && block.top < top + height) {
                return block;
            }
        }
        return null;
    }

    /** Where what is {@code size} long begins when its anchor stands at {@code at}. */
    private static float from(float at, float size, Caption.Anchor anchor) {
        return anchor == Caption.Anchor.START ? at
                : anchor == Caption.Anchor.END ? at - size : at - size / 2;
    }

    /** {@code least} when the two limits cross: the beginning is what is kept. */
    private static float clamp(float value, float least, float most) {
        return Math.max(least, Math.min(value, most));
    }
}
