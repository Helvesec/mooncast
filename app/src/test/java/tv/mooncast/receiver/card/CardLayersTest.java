package tv.mooncast.receiver.card;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.view.Gravity;
import android.view.WindowManager;
import org.junit.Test;

/**
 * How the windows of a card are laid ({@link CardLayers}). Sizes are those of a television of
 * 1920 by 1080 at 2 px a dp, as on the bench: the room of the shadow of a card, 72 dp beside
 * it and 95 dp above and below it, is 144 and 190 px.
 */
public class CardLayersTest {
    private static final int NOT_FOCUSABLE = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
    private static final int NOT_TOUCHABLE = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
    private static final int NOT_TOUCH_MODAL = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;
    private static final int IN_SCREEN = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;
    private static final int NO_LIMITS = WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;

    /** A card with buttons takes the keys of its screen; a card without leaves them to it. */
    @Test public void inAScreenTheCardTakesTheKeysOnlyWhenItHasButtons() {
        assertEquals(0, CardLayers.glassFlags(CardLayers.Host.ACTIVITY, true));
        assertEquals(NOT_FOCUSABLE, CardLayers.glassFlags(CardLayers.Host.ACTIVITY, false));
    }

    /**
     * Over the other apps the card takes no focus and lets the touches beside it through,
     * but takes those that fall on it: with FLAG_NOT_TOUCHABLE, Android 12 draws it at 80 %.
     */
    @Test public void overTheOtherAppsTheGlassTakesTheTouchesThatFallOnIt() {
        int flags = CardLayers.glassFlags(CardLayers.Host.OVER_APPS, false);
        assertEquals(NOT_FOCUSABLE | NOT_TOUCH_MODAL | IN_SCREEN | NO_LIMITS, flags);
        for (CardLayers.Host host : CardLayers.Host.values()) {
            for (boolean keys : new boolean[] {false, true}) {
                if (host == CardLayers.Host.OVER_APPS && keys) continue;
                assertEquals(0, CardLayers.glassFlags(host, keys) & NOT_TOUCHABLE);
            }
        }
    }

    @Test public void aCardOverTheOtherAppsNeverTakesTheKeys() {
        assertThrows(IllegalArgumentException.class,
                () -> CardLayers.glassFlags(CardLayers.Host.OVER_APPS, true));
    }

    /** The window of the shadow takes nothing: every touch goes through it. */
    @Test public void theWindowOfTheShadowTakesNothing() {
        assertEquals(NOT_FOCUSABLE | NOT_TOUCHABLE | IN_SCREEN | NO_LIMITS,
                CardLayers.shadeFlags());
    }

    @Test public void aCardInAScreenStandsInItsMiddleAndOneOverTheAppsInItsCorner() {
        assertEquals(Gravity.CENTER, CardLayers.gravity(CardLayers.Host.ACTIVITY));
        assertEquals(Gravity.BOTTOM | Gravity.LEFT, CardLayers.gravity(CardLayers.Host.OVER_APPS));
    }

    /**
     * From Android 14 on, the windows of a card are told to play no move of their own: on the
     * bench Android played one on a card in a screen each time the app moved it, on top of the
     * card's own. That move is the suspected way to the glass was observed in the top left
     * corner of the screen after a video (18 November 2026), never shown on the bench; telling
     * Android is a precaution that takes it away (a leash in 72 readings of 85 before, none
     * after). Android 11 to 13 cannot be told.
     */
    @Test public void fromAndroid14TheAppAloneMovesTheWindowsOfACard() {
        assertEquals(34, CardLayers.FIRST_SDK_WITHOUT_OWN_MOVES);
        assertFalse(CardLayers.movedByTheAppAlone(30));
        assertFalse(CardLayers.movedByTheAppAlone(33));
        assertTrue(CardLayers.movedByTheAppAlone(34));
        assertTrue(CardLayers.movedByTheAppAlone(36));
    }

    /** At 0.8, the shadow is drawn 1.25 times as opaque; in a whole window, as it is. */
    @Test public void theShadowIsDrawnTheMoreOpaqueForItsWindow() {
        assertEquals(0.8f, CardLayers.SHADE_WINDOW_ALPHA, 0);
        assertEquals(1.25f, CardLayers.shadeGain(CardLayers.SHADE_WINDOW_ALPHA), 1e-6f);
        assertEquals(1f, CardLayers.shadeGain(1), 0);
    }

    /** The card of the music, 902 by 446 px, 96 px from the left: its shadow around it. */
    @Test public void theShadowTakesItsRoomAroundTheGlass() {
        assertArrayEquals(new int[] {-48, 314, 1142, 950},
                CardLayers.shadeBox(new int[] {96, 504, 998, 760}, new int[] {144, 190, 144, 190}));
        assertArrayEquals(new int[] {0, 0, 10, 10},
                CardLayers.shadeBox(new int[] {0, 0, 10, 10}, new int[4]));
        // Each side by its own room.
        assertArrayEquals(new int[] {9, 18, 34, 47},
                CardLayers.shadeBox(new int[] {10, 20, 30, 40}, new int[] {1, 2, 4, 7}));
    }

    /**
     * Halfway through its time a card that comes in is 31.5 % of its rise of 8.6 px under its
     * place, 2.7 px, so 3 whole pixels: below in a screen, whose y grows downwards; below
     * too over the other apps, laid from the bottom, whose y grows upwards.
     */
    @Test public void aMovingCardStandsUnderItsPlace() {
        float below = 8.6f * CardMotion.Move.ENTER.below(0.5f);
        assertEquals(2.71f, below, 0.01f);
        assertEquals(103, CardLayers.windowY(CardLayers.Host.ACTIVITY, 100, below));
        assertEquals(127, CardLayers.windowY(CardLayers.Host.OVER_APPS, 130, below));
        assertEquals(130, CardLayers.windowY(CardLayers.Host.OVER_APPS, 130, 0));
        assertEquals(-50, CardLayers.windowY(CardLayers.Host.ACTIVITY, -50, 0.4f));
    }

    /**
     * Where there is room, the card is in the middle of the screen, as the design has it:
     * 1080 px high, a card of 480 px kept 154 px from the top (the row of the scene).
     */
    @Test public void withRoomTheCardStaysInTheMiddle() {
        assertEquals(0, CardLayers.middleY(1080, 480, 154));
        assertEquals(0, CardLayers.middleY(1080, 480, 0));
        assertEquals(0, CardLayers.middleY(1080, 1080, 0));
    }

    /**
     * A telephone held on its side, 720 px high at 2.5 px a dp: the card of the permission,
     * taller than the room in the middle, stands just under the row of the name instead of
     * passing under it: its top 160 px down, as (720 - 500) / 2 + 50 puts it.
     */
    @Test public void aTallCardStandsUnderTheRowOfTheName() {
        assertEquals(50, CardLayers.middleY(720, 500, 160));
        assertEquals(160, (720 - 500) / 2 + CardLayers.middleY(720, 500, 160));
        // Taller than all that is left, it is as high as that, from the same place.
        assertEquals(160, (720 - 560) / 2 + CardLayers.middleY(720, 560, 160));
    }
}
