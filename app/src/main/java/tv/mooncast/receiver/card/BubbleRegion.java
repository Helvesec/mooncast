package tv.mooncast.receiver.card;

/** A preferred glass box, in fractions of the physical screen, from its top left. */
public final class BubbleRegion {
    public final float left, top, right, bottom;

    /** Invalid or empty boxes are rejected rather than clipped or used to shrink the card. */
    public BubbleRegion(float left, float top, float right, float bottom) {
        if (!Float.isFinite(left) || !Float.isFinite(top) || !Float.isFinite(right)
                || !Float.isFinite(bottom) || left < 0 || top < 0 || right > 1 || bottom > 1
                || left >= right || top >= bottom) {
            throw new IllegalArgumentException("invalid bubble region");
        }
        this.left = left;
        this.top = top;
        this.right = right;
        this.bottom = bottom;
    }

    /** Pixel edges round inward, so a rounded box cannot extend beyond the requested area. */
    boolean fits(int screenWidth, int screenHeight, int width, int height) {
        return screenWidth > 0 && screenHeight > 0 && width > 0 && height > 0
                && width <= (int) Math.floor(right * screenWidth) - leftAt(screenWidth)
                && height <= (int) Math.floor(bottom * screenHeight) - topAt(screenHeight);
    }

    int leftAt(int screenWidth) { return (int) Math.ceil(left * screenWidth); }
    int topAt(int screenHeight) { return (int) Math.ceil(top * screenHeight); }
}
