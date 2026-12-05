package tv.mooncast.receiver.media;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import tv.mooncast.receiver.media.Overlay.Hud;

/**
 * A touch of the screen of a video, on a telephone: the reference layout has a remote only, and its HUD
 * is touched here as its keys work it. A touch raises the full HUD that is hidden or
 * minimal, as Up does, but for the button of the minimal HUD, which pauses or goes on as OK
 * does there; with the full HUD up, it works the control it touched: the arrow
 * hides the HUD, the round button pauses or goes on, the bar moves the video to the place
 * touched ({@link Jumps#at}), each keeping the HUD up as a key does; a touch beside them
 * hides the HUD, as on the players of a telephone. A sound keeps its card, which has no
 * control. Where a control is touched is {@link #reaches} and {@link #along}; the screen
 * says which it touched and carries out what this gives.
 */
public final class HudTouch {
    /** What a touch reached on the HUD drawn. */
    public enum Target {
        /**
         * No playback control: the picture, title, times or choice pills. With the full HUD
         * up a tap there hides it; with the minimal HUD or none it raises the full HUD
         * ({@link #tapped}). An open list or side panel takes its own taps.
         */
        NOTHING,
        /** The arrow at the top on the left. */
        HIDE,
        /** The round button, of the full HUD or of the minimal one. */
        PLAY,
        /** The bar of progress. */
        BAR
    }

    /** What the screen does with one touch. */
    public static final class Touched {
        /** The orders to carry out, in turn. */
        public final List<ViewerCommand> orders;
        /** The video moves to the place of the bar the touch reached, after the orders. */
        public final boolean moves;

        Touched(List<ViewerCommand> orders, boolean moves) {
            this.orders = Collections.unmodifiableList(orders);
            this.moves = moves;
        }
    }

    private static final Touched RAISES =
            new Touched(Collections.singletonList(ViewerCommand.SHOW_HUD), false);
    private static final Touched HIDES =
            new Touched(Collections.singletonList(ViewerCommand.HIDE_HUD), false);
    private static final Touched PLAYS =
            new Touched(Collections.singletonList(ViewerCommand.PLAY_PAUSE), false);

    private HudTouch() {}

    /**
     * What a touch does over this much of the HUD drawn.
     *
     * @param controls the HUD drawn has controls: a video, not a sound
     * @param touched what it reached of the HUD drawn
     */
    public static Touched tapped(Hud drawn, boolean controls, Target touched) {
        // As OK on the minimal HUD (ViewerKeys): the pause raises the full HUD itself.
        if (drawn == Hud.MINIMAL && controls && touched == Target.PLAY) return PLAYS;
        if (drawn != Hud.FULL || !controls) return RAISES;
        switch (touched) {
            case PLAY:
                return new Touched(
                        Arrays.asList(ViewerCommand.SHOW_HUD, ViewerCommand.PLAY_PAUSE), false);
            case BAR:
                return new Touched(Collections.singletonList(ViewerCommand.SHOW_HUD), true);
            default:
                return HIDES;
        }
    }

    /**
     * How far along the line of the bar, from {@code left} to {@code right}, a touch at
     * {@code x} is, in thousandths: one beside an end, still on the place of the focus of
     * the bar, is at that end.
     */
    public static int along(float x, float left, float right) {
        if (right <= left) return 0;
        float part = (x - left) / (right - left);
        return Math.round(Math.max(0, Math.min(1, part)) * 1000);
    }

    /**
     * A touch at ({@code x}, {@code y}) reaches a control within its bounds, grown evenly
     * on both sides to {@code least} where it is narrower or lower than that: a finger
     * needs more than an arrow of 34 dp or a bar of 27 dp.
     *
     * @param beside how far beyond its left and its right the control is still reached,
     *     whatever its width: half of {@code least} for the bar, whose ends a finger beside
     *     them goes to ({@link #along}); none for the arrow and the button
     */
    public static boolean reaches(float x, float y, float left, float top, float right,
            float bottom, float least, float beside) {
        float wider = Math.max(beside, Math.max(0, least - (right - left)) / 2);
        float higher = Math.max(0, least - (bottom - top)) / 2;
        return x >= left - wider && x <= right + wider && y >= top - higher
                && y <= bottom + higher;
    }
}
