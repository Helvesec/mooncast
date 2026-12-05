package tv.mooncast.receiver.media;

/**
 * Where what stands at the bottom of a video while it waits stands: the message that its
 * network is lost (state 27 of the design) and the disc of a wait in its
 * course (state 26). Each stands a share of the height of the screen above its bottom, as
 * the design lays it over a picture alone, unless the HUD is up: it then stands above the
 * band of the HUD, where the captions stand, and the message no longer hides the line of
 * progress and the times. Captions stand above the message
 * while it shows: the two said the same place.
 *
 * <p>The screen measures; this decides, in whatever unit the screen gives its sizes.
 * Knows nothing of Android.
 */
public final class BottomPlace {
    private BottomPlace() {}

    /**
     * How far above the bottom of the screen the glass of the message or the disc stands.
     *
     * @param share the share of the height it stands above the bottom over a picture alone
     * @param taken how much of the bottom the HUD that is up takes, as captions leave it
     *     ({@code CaptionRoom.below}); 0 when none is up
     */
    public static int above(int screenHeight, float share, int taken) {
        return Math.max(Math.round(screenHeight * share), taken);
    }

    /**
     * How much of the bottom of the screen captions stay above.
     *
     * @param below what they leave to the HUD
     * @param messageUp the message that the network is lost shows
     * @param messageTop how far above the bottom the glass of that message ends
     */
    public static int captions(int below, boolean messageUp, int messageTop) {
        return messageUp ? Math.max(below, messageTop) : below;
    }
}
