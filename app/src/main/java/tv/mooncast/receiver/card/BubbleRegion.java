package tv.mooncast.receiver.card;

import java.util.Objects;

/** A preferred overlay box, in fractions of the physical screen, from its top left. */
public final class BubbleRegion {
    public enum Shape { BUBBLE, CARD }

    public static final int FRACTION_SCALE = 10_000;
    public final float left, top, right, bottom;
    public final Shape shape;
    public final boolean launcherFrame;

    /** The ordinary bubble fits in this area at its measured size. */
    public BubbleRegion(float left, float top, float right, float bottom) {
        this(left, top, right, bottom, Shape.BUBBLE);
    }

    /** A card fills the area; a bubble keeps its ordinary size. */
    public BubbleRegion(float left, float top, float right, float bottom, Shape shape) {
        this(left, top, right, bottom, shape, false);
    }

    /** A launcher that supplies the card frame leaves MoonCast to draw its contents. */
    public BubbleRegion(float left, float top, float right, float bottom, Shape shape,
            boolean launcherFrame) {
        if (!Float.isFinite(left) || !Float.isFinite(top) || !Float.isFinite(right)
                || !Float.isFinite(bottom) || left < 0 || top < 0 || right > 1 || bottom > 1
                || left >= right || top >= bottom) {
            throw new IllegalArgumentException("invalid bubble region");
        }
        this.left = left;
        this.top = top;
        this.right = right;
        this.bottom = bottom;
        this.shape = Objects.requireNonNull(shape);
        if (launcherFrame && shape != Shape.CARD) {
            throw new IllegalArgumentException("only a card can use a launcher frame");
        }
        this.launcherFrame = launcherFrame;
    }

    /** Pixel edges round inward, so a rounded box cannot extend beyond the requested area. */
    boolean fits(int screenWidth, int screenHeight, int width, int height) {
        return screenWidth > 0 && screenHeight > 0 && width > 0 && height > 0
                && width <= widthAt(screenWidth) && height <= heightAt(screenHeight);
    }

    public int widthAt(int screenWidth) {
        return Math.max(0, edgeAt(right, screenWidth, false) - leftAt(screenWidth));
    }

    public int heightAt(int screenHeight) {
        return Math.max(0, edgeAt(bottom, screenHeight, false) - topAt(screenHeight));
    }

    int leftAt(int screenWidth) { return edgeAt(left, screenWidth, true); }
    int topAt(int screenHeight) { return edgeAt(top, screenHeight, true); }

    private int edgeAt(float fraction, int pixels, boolean roundUp) {
        if (shape == Shape.BUBBLE) {
            float edge = fraction * pixels;
            return (int) (roundUp ? Math.ceil(edge) : Math.floor(edge));
        }
        // Card frames use the wire's exact fixed-point edges, even at integer pixel boundaries.
        long scaled = (long) Math.round(fraction * FRACTION_SCALE) * pixels;
        return (int) ((scaled + (roundUp ? FRACTION_SCALE - 1 : 0)) / FRACTION_SCALE);
    }
}
