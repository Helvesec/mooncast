package tv.mooncast.receiver.hud;

import tv.mooncast.receiver.media.Overlay.Hud;

/**
 * What of the bottom and of the top of the screen the captions of a video leave to what is
 * laid over it. The screen measures; this decides.
 *
 * <ul>
 * <li>The full HUD of a video is up: captions stand above its band, as high as the reference layout
 * lays them while its HUD is up.</li>
 * <li>The minimal HUD of a video is up: captions stand above its button and its line, as
 * high as the reference layout lays them over it.</li>
 * <li>Nothing is up, or a sound without pictures plays, whose card stands in the middle:
 * they keep the whole screen.</li>
 * <li>At the top, the full HUD of a video is up: captions stand under its band of the top,
 * where the arrow that hides it is, the only way to hide it without leaving. the reference layout has
 * no rule here: its captions are only ever at the bottom.</li>
 * </ul>
 */
public final class CaptionRoom {
    private CaptionRoom() {}

    /**
     * @param videoHud how much of the HUD of a video is up: {@link Hud#HIDDEN} over a sound
     * @param hudBand how high above the bottom captions stand while the full HUD is up
     * @param minimalBand how high they stand while the minimal HUD is up
     * @return how much of the bottom of the screen captions stay above, in the unit of the
     *     sizes given; 0 for none
     */
    public static int below(Hud videoHud, int hudBand, int minimalBand) {
        if (videoHud == Hud.FULL) return hudBand;
        if (videoHud == Hud.MINIMAL) return minimalBand;
        return 0;
    }

    /**
     * @param topPadding what the band of the top of the HUD leaves above and under its arrow
     * @param iconBox how high the arrow is
     * @return how much of the top of the screen captions stay under: the band of the top
     *     while the full HUD is up, its arrow and what is around it; 0 for none, the
     *     minimal HUD having nothing at the top
     */
    public static int above(Hud videoHud, int topPadding, int iconBox) {
        return videoHud == Hud.FULL ? 2 * topPadding + iconBox : 0;
    }
}
