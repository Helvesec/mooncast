package tv.mooncast.receiver.card;

import android.annotation.SuppressLint;
import android.os.Build;
import android.util.Log;
import android.view.Gravity;
import android.view.WindowManager;
import java.lang.reflect.Method;
import tv.mooncast.receiver.LogcatLog;

/**
 * How the windows of a card are laid. {@link CardWindow} lays them.
 *
 * <p>A card is two layers. The glass is a window of its own, just as large as the card, its
 * background the glass in the form of a window ({@link CardGlass.Form#WINDOW}): Android blurs
 * behind that window within its rounded box, and nowhere else. The ground is under it and
 * draws the shadow of the card ({@link CardShade}): the window of the activity that holds the
 * card, or, for a card the service lays over the other apps, a second window of its own.
 */
public final class CardLayers {
    /** Who holds the card. */
    public enum Host {
        /** A screen of the app: the card is laid over its window, in its middle. */
        ACTIVITY,
        /** The service: the card is laid over the other apps, from a corner of the screen. */
        OVER_APPS
    }

    /** Window opacity of the overlay shadow before Android 12. */
    public static final float SHADE_WINDOW_ALPHA = 0.8f;

    /**
     * The first Android whose windows can be told to play no move of their own, Android 14
     * (WindowManager.LayoutParams.setCanPlayMoveAnimation).
     */
    public static final int FIRST_SDK_WITHOUT_OWN_MOVES = 34;

    private static final int OVER_EVERYTHING = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;

    private CardLayers() {}

    /**
     * The flags of the window of the glass. In a screen of the app, a card with buttons takes
     * the keys, and a card without lets them to its screen. Over the other apps the card
     * never takes the focus. {@link CardOverlayTouch} changes whether it receives touch
     * as the overlay moves between its own corner and a launcher placement.
     *
     * @throws IllegalArgumentException for a card over the other apps that would take the keys
     */
    public static int glassFlags(Host host, boolean takesKeys) {
        if (host == Host.ACTIVITY) {
            return takesKeys ? 0 : WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        }
        if (takesKeys) {
            throw new IllegalArgumentException("a card over the other apps takes no keys");
        }
        return WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL | OVER_EVERYTHING;
    }

    /**
     * The flags of the window of the shadow of a card laid over the other apps: no focus,
     * and every touch through to the app under it.
     */
    public static int shadeFlags() {
        return WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | OVER_EVERYTHING;
    }

    /**
     * Whether the windows of a card are told to play no move of their own on Android
     * {@code sdk}. On the bench (Android 16), Android played a move of its own on the window
     * of a card laid in a screen, in the middle of it, each time the card moved it: at each
     * frame of its own move, and each time its height changed. It moved the glass a second
     * time, 0.4 s behind its shadow, and for that move put the surface of the window at 0, 0
     * of a leash that carried its place. That is the suspected way to the card of the music
     * was observed in the top left corner of the screen after a video (18 November 2026),
     * which the bench never showed: a surface let go of its leash without its place given
     * back would look just so. No such move was seen on Android 16 on the two windows of a
     * card over the other apps; they are told as well, as a precaution. The windows of the
     * screens are told already by Android itself. Below Android 14 nothing can tell it.
     */
    public static boolean movedByTheAppAlone(int sdk) {
        return sdk >= FIRST_SDK_WITHOUT_OWN_MOVES;
    }

    /** Uses the app's own motion on Android versions that expose this control. */
    static void playNoMoveOfItsOwn(WindowManager.LayoutParams place) {
        if (!movedByTheAppAlone(Build.VERSION.SDK_INT)) return;
        try {
            Method tell = WindowManager.LayoutParams.class.getMethod("setCanPlayMoveAnimation",
                    boolean.class);
            tell.invoke(place, false);
        } catch (ReflectiveOperationException | RuntimeException absent) {
            Log.w(LogcatLog.TAG, "Android plays its own move on the windows of the card", absent);
        }
    }

    /** Where the window of the glass stands: in the middle of a screen, or from its bottom left. */
    @SuppressLint("RtlHardcoded") // The overlay is positioned in physical screen coordinates.
    public static int gravity(Host host) {
        return host == Host.ACTIVITY ? Gravity.CENTER : Gravity.BOTTOM | Gravity.LEFT;
    }

    /**
     * How many times more opaque the shadow is drawn in a window {@code windowAlpha} whole,
     * so that it shows as dark as it would in a whole one: 1.25 at 0.8.
     */
    public static float shadeGain(float windowAlpha) {
        return windowAlpha > 0 ? 1 / windowAlpha : 1;
    }

    /**
     * The box the shadow of a card is drawn in: the box of its glass ({@code glassBox}, left,
     * top, right, bottom) widened by the room of its shadow ({@code room}, the same order,
     * {@link CardGlass#shadowRoom}).
     */
    public static int[] shadeBox(int[] glassBox, int[] room) {
        return new int[] {glassBox[0] - room[0], glassBox[1] - room[1], glassBox[2] + room[2],
                glassBox[3] + room[3]};
    }

    /**
     * The y of the window of the glass, which stands {@code below} pixels under its place
     * {@code restY} as it moves. The y of a window laid from the middle grows downwards, that
     * of a window laid from the bottom grows upwards.
     */
    public static int windowY(Host host, int restY, float below) {
        int down = Math.round(below);
        return host == Host.ACTIVITY ? restY + down : restY - down;
    }

    /**
     * Where a card {@code windowHeight} high stands in a room {@code height} high, as the y
     * of a window laid from its middle: in the middle where that keeps it {@code above}
     * pixels from the top, else just that far from the top, as on the scene of MoonCast,
     * where the card stays under the row of its name and its clock. A telephone held on its
     * side, where the card of the permission used to pass under the end of the name of
     * MoonCast. Android puts the top of such a window at {@code (height - windowHeight) / 2}
     * plus its y, the division of whole numbers.
     */
    public static int middleY(int height, int windowHeight, int above) {
        return Math.max(0, above - (height - windowHeight) / 2);
    }
}
