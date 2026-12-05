package tv.mooncast.receiver;

/**
 * The screen size announced to senders. A sender encodes for the size it is told, and the
 * televisions this runs on decode 1080p reliably but not always more, so a larger panel is
 * announced as the largest size of the same proportions within 1920x1080.
 */
public final class DisplaySize {
    public static final int MAX_WIDTH = 1920;
    public static final int MAX_HEIGHT = 1080;

    public final int width;
    public final int height;

    private DisplaySize(int width, int height) {
        this.width = width;
        this.height = height;
    }

    public static DisplaySize announcedFor(int panelWidth, int panelHeight) {
        if (panelWidth <= 0 || panelHeight <= 0) return new DisplaySize(MAX_WIDTH, MAX_HEIGHT);
        if (panelWidth <= MAX_WIDTH && panelHeight <= MAX_HEIGHT) {
            return new DisplaySize(panelWidth, panelHeight);
        }
        long width;
        long height;
        if ((long) panelWidth * MAX_HEIGHT >= (long) MAX_WIDTH * panelHeight) {
            width = MAX_WIDTH;
            height = (long) MAX_WIDTH * panelHeight / panelWidth;
        } else {
            height = MAX_HEIGHT;
            width = (long) MAX_HEIGHT * panelWidth / panelHeight;
        }
        // Video sizes are even; round down so the result still fits.
        return new DisplaySize((int) Math.max(2, width & ~1L), (int) Math.max(2, height & ~1L));
    }
}
