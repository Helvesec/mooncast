package tv.mooncast.receiver.card;

import tv.mooncast.receiver.R;

/**
 * The sums of the glass of a card (.glass, the design), without Android: which of
 * its two fills it takes, the line its gradient is drawn along, and how a blur of CSS is
 * told to Android. {@link CardGlassDrawable} draws it.
 *
 * <p>One card, two fills (the focus and fallback-fill rule). Where Android blurs what is behind a
 * window, the card has the gradient of the design, 77 % to 87 % opaque, over that blur.
 * Everywhere else, the same gradient at 92 % and 96 %, which reads as well with nothing
 * blurred behind it. Android blurs behind a window from Android 12, when the device has it
 * and has it on ({@link WindowBlur}): every card is a window of its own for that
 * ({@link CardWindow}), over the other apps or over the scene of MoonCast alike. The
 * pills laid on a video or a mirror are views of its screen, whose picture nothing blurs.
 *
 * <p>The glass takes one of two forms ({@link Form}): as the background of a window that
 * is the card, the card alone, so that the blur behind the window stops at the edge of the
 * card, its shadow drawn apart under it ({@link CardShade}); in a view, the card and the
 * room of its shadow, for the pills and the card of a sound in the screen of a video.
 */
public final class CardGlass {
    /** Android 12, the first that blurs behind a window. */
    public static final int FIRST_BLURRING_SDK = 31;

    /** How Skia turns the radius of a blur into the deviation of its Gaussian. */
    private static final double SKIA_SIGMA_PER_RADIUS = 0.57735;
    private static final double SKIA_SIGMA_BASE = 0.5;
    /** How many deviations of its Gaussian a shadow is drawn over. */
    private static final float SHADOW_DEVIATIONS = 3;

    /** The two fills of the one card, each with the colours its gradient runs between. */
    public enum Fill {
        /** The gradient of the design, 77 % to 87 %, over what Android blurs behind it. */
        BLURRED(R.color.card_glass_start_blurred, R.color.card_glass_end_blurred),
        /** The same gradient, 92 % to 96 %, over what is behind it as it is. */
        PLAIN(R.color.card_glass_start, R.color.card_glass_end);

        /** The colour of the top left corner, a resource of the app. */
        public final int start;
        /** The colour from where the gradient ends to the bottom right corner. */
        public final int end;

        Fill(int start, int end) {
            this.start = start;
            this.end = end;
        }
    }

    /**
     * Where the glass is laid, which decides where the card stands in its bounds and whether
     * its shadow is drawn.
     */
    public enum Form {
        /**
         * The background of a view, which holds the card in its middle and the room of its
         * shadow around it: the glass draws the shadow there and gives that room as its
         * padding, so that the card fades with its shadow when Android draws the view apart.
         */
        VIEW(true),
        /**
         * The background of a window that is the card: the card on all its bounds, its
         * outline those bounds, and no shadow. Android blurs behind a window the whole of
         * its background and takes from its outline the radius of the corners alone; a
         * window of Theme.Material is cut to that outline, which would cut a shadow away.
         */
        WINDOW(false);

        /** Whether the glass keeps room around the card and draws its shadow there. */
        public final boolean shadowed;

        Form(boolean shadowed) {
            this.shadowed = shadowed;
        }
    }

    private CardGlass() {}

    /**
     * The room the glass in {@code form} keeps around the card for its shadow, dropped
     * {@code drop} and blurred {@code cssBlur}, as left, top, right and bottom in whole
     * pixels: all the shadow that is seen in a view, nothing in a window.
     */
    public static int[] shadowRoom(Form form, float drop, float cssBlur) {
        if (!form.shadowed) return new int[4];
        int beside = (int) Math.ceil(shadowBeside(cssBlur));
        int aboveAndBelow = (int) Math.ceil(shadowAboveAndBelow(drop, cssBlur));
        return new int[] {beside, aboveAndBelow, beside, aboveAndBelow};
    }

    /**
     * The box of the card in the bounds {@code left}, {@code top}, {@code right},
     * {@code bottom} of its glass, which keeps {@code room} around it (left, top, right,
     * bottom): the bounds less that room.
     */
    public static float[] cardBox(int left, int top, int right, int bottom, int[] room) {
        return new float[] {left + room[0], top + room[1], right - room[2], bottom - room[3]};
    }

    /**
     * The box within a rim {@code rim} wide drawn along the inside of {@code box} (left, top,
     * right, bottom), where CSS draws an inset shadow such as the gleam of the glass.
     */
    public static float[] withinRim(float[] box, float rim) {
        return new float[] {box[0] + rim, box[1] + rim, box[2] - rim, box[3] - rim};
    }

    /**
     * {@code box} lowered by {@code by}. The gleam of the glass, an inset shadow of CSS
     * "0 1px" unblurred, is the box within the rim less itself lowered by the width of the
     * gleam: a thin moon just under the rim along the top that dies along the sides.
     */
    public static float[] lowered(float[] box, float by) {
        return new float[] {box[0], box[1] + by, box[2], box[3] + by};
    }

    /**
     * The fill of a card in a window of its own on Android {@code sdk}, where the device
     * says whether it blurs behind windows now: it can stop, to save power.
     */
    public static Fill fill(int sdk, boolean blursBehindWindows) {
        return sdk >= FIRST_BLURRING_SDK && blursBehindWindows ? Fill.BLURRED : Fill.PLAIN;
    }

    /**
     * The colours of the gradient of the glass, from {@code start} to {@code end}, and on
     * at {@code end} to the far corner: "linear-gradient(135deg, start, end 70%)".
     */
    public static int[] gradientColours(int start, int end) {
        return new int[] {start, end, end};
    }

    /** Where those colours stand along the line, the gradient ending at {@code endAt}. */
    public static float[] gradientStops(float endAt) {
        return new float[] {0, endAt, 1};
    }

    /**
     * Where a linear-gradient of CSS at {@code degrees} starts and ends in a box
     * {@code width} by {@code height}, as x0, y0, x1, y1 from its top left: through its
     * middle, along the angle (0 points up, 90 right), as long as the box is seen along
     * it, so that its corners take the first and the last colour (CSS Images 3, 3.1.1).
     */
    public static float[] gradientLine(float width, float height, float degrees) {
        double angle = Math.toRadians(degrees);
        double towardsX = Math.sin(angle);
        double towardsY = -Math.cos(angle);
        double half = (Math.abs(width * towardsX) + Math.abs(height * towardsY)) / 2;
        double middleX = width / 2.0;
        double middleY = height / 2.0;
        return new float[] {(float) (middleX - towardsX * half),
                (float) (middleY - towardsY * half), (float) (middleX + towardsX * half),
                (float) (middleY + towardsY * half)};
    }

    /**
     * How far beside a card its shadow of CSS blurred {@code cssBlur} is still seen: three
     * deviations of its Gaussian, half the blur each. Beyond them it is less than a part in
     * seven hundred of its shade, under half a level of 255 for the shadow of the glass.
     */
    public static float shadowBeside(float cssBlur) {
        return SHADOW_DEVIATIONS * cssBlur / 2;
    }

    /**
     * How far above and below a card its shadow, dropped {@code drop} and blurred
     * {@code cssBlur}, is still seen. Seen above, it stops shorter; the same room is kept
     * on both sides, so that the card stays in the middle of what holds it.
     */
    public static float shadowAboveAndBelow(float drop, float cssBlur) {
        return drop + shadowBeside(cssBlur);
    }

    /**
     * The radius of the corners of what is inside a border {@code border} wide, around a box
     * whose corners are {@code corner}: CSS takes the width of the border off the radius,
     * down to square (CSS Backgrounds 3, 5.2). The gleam of the glass is drawn in there.
     */
    public static float innerCorner(float corner, float border) {
        return Math.max(0, corner - border);
    }

    /**
     * The radius to give a blur of Android (BlurMaskFilter, Paint.setShadowLayer) for the
     * blur {@code css} of a shadow of CSS, both in pixels. CSS blurs by a Gaussian whose
     * deviation is half its blur (CSS Backgrounds 3, 7.1.1); Skia takes a radius and
     * makes it a deviation of 0.57735 times it plus half a pixel. Nothing under that half.
     */
    public static float blurRadius(float css) {
        return (float) Math.max(0, (css / 2.0 - SKIA_SIGMA_BASE) / SKIA_SIGMA_PER_RADIUS);
    }
}
