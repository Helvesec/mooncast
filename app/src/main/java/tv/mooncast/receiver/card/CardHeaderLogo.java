package tv.mooncast.receiver.card;

/** The official wordmark's exact outline bounds, shared by the scene and its render tests. */
public final class CardHeaderLogo {
    private CardHeaderLogo() {}

    public static final int VIEWPORT_WIDTH = 158880;
    public static final int VIEWPORT_HEIGHT = 40167;

    /** One scale for both axes preserves the handwritten outline at any screen density. */
    public static float scale(float height) {
        return height / VIEWPORT_HEIGHT;
    }

    public static float width(float height) {
        return VIEWPORT_WIDTH * scale(height);
    }
}
