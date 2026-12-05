package tv.mooncast.receiver.card;

/**
 * How large a card is drawn, without Android. All sizes in pixels unless a method says
 * otherwise.
 *
 * <p>The card of the music is drawn larger in the middle of its own screen than in the
 * corner of another app, as large as asked, unless the screen is too small for that; then
 * as large as the screen allows, and never smaller than in the corner. A screen narrower
 * than the card narrows its glass instead ({@link #box}), so that no word falls under
 * the 12 sp of the minimum text-size rule.
 *
 * <p>A card in a window of its own, as the card of a failure, on a screen narrower than
 * the design, which is drawn for a television: a telephone held upright is 360 to 411 dp
 * wide, less than a wide card. The card then keeps a margin from either edge ({@link #box}),
 * and its words wrap within it; on a screen too low for it, what it holds scrolls
 * ({@link #tallest}). Its window is the card alone: its shadow, drawn under it by its
 * screen, may pass the edges of the screen, which cut it.
 */
public final class CardFit {
    /**
     * What a card keeps from either edge of a screen narrower than it, in dp. The design,
     * drawn for a television only, has no such screen; the telephones are the eighth step of
     * the study, which may set it otherwise.
     */
    public static final float MARGIN_DP = 16;

    /**
     * How much larger the card of the music is in the middle of a screen of MoonCast than in
     * the corner of another app: "en grand". The design
     * draws it at one size only.
     */
    public static final float FULL_SCALE = 1.5f;

    private CardFit() {}

    /**
     * The scale of a card whose glass is {@code width} by {@code height}, its shadow left
     * out, asked {@code wanted} times its size, in a room {@code roomWidth} by
     * {@code roomHeight}; every size in the same unit. Never more than asked, never less
     * than 1, and 1 for a card that has no size yet. Counting the shadow in, and letting
     * the scale fall under 1, drew the card of a telephone upright at 0.6, smaller than
     * the one laid over the other apps, its words at 7.2 sp.
     */
    public static float scale(float wanted, float width, float height, float roomWidth,
            float roomHeight) {
        if (width <= 0 || height <= 0) return 1;
        return Math.max(1, Math.min(wanted, Math.min(roomWidth / width, roomHeight / height)));
    }

    /** The length of a room {@code length} long that keeps {@code side} of it free on each side. */
    public static float within(float length, float side) {
        return length * (1 - 2 * side);
    }

    /**
     * Where the window of a card laid over the other apps starts, from the edge of a
     * screen {@code screen} long: its glass {@code share} of that length from the edge,
     * its shadow {@code shadow} beyond the glass. Below 0 when the shadow reaches past
     * the edge of the screen, which the window is let do.
     */
    public static int windowOffset(int screen, float share, int shadow) {
        return Math.round(screen * share) - shadow;
    }

    /**
     * How wide the box of a card is, which would be {@code wanted} wide, on a screen
     * {@code screen} wide, keeping {@code margin} from either edge: the one sum of the width
     * of every card. Each keeps its own margin: 16 dp for a failure ({@link #MARGIN_DP}), a
     * gutter for the home card, a room of each side for the code, a share of the screen for
     * the music ({@link #side}), which may be a share of a pixel.
     */
    public static int box(int wanted, int screen, float margin) {
        return Math.max(0, Math.min(wanted, Math.round(screen - 2 * margin)));
    }

    /** The margin of a screen {@code screen} long that keeps {@code share} of it free. */
    public static float side(int screen, float share) {
        return screen * share;
    }

    /**
     * How high the window of a card may be on a screen {@code screen} high that keeps
     * {@code above} free at its top and {@code below} at its bottom: what the card holds
     * beyond that scrolls in its glass. A telephone held on its side is 360 dp high, less
     * than the card of a refusal with the room of its shadow, which lost its "Close" there;
     * the window of a card
     * holds no shadow now, and is never higher than this.
     */
    public static int tallest(int screen, int above, int below) {
        return Math.max(0, screen - above - below);
    }

    /**
     * How high the card in a window may be measured, at its own size, when the window draws
     * it {@code scale} times larger: no higher than {@code tallest} ({@link #tallest}) nor
     * than {@code given}, the height Android gives the window; 0 for either sets no limit,
     * and 0 back lets the card be as high as it wants. Measured without the first, the card
     * of a refusal on a telephone on its side lost its "Close".
     */
    public static int heightAtMost(int tallest, int given, float scale) {
        int most = tallest == 0 ? given : given == 0 ? tallest : Math.min(tallest, given);
        return (int) (most / scale);
    }

    /**
     * How wide a card is at its own size in a window {@code window} wide that draws it
     * {@code scale} times larger.
     */
    public static int ownWidth(int window, float scale) {
        return Math.round(window / scale);
    }
}
