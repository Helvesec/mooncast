package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class NotificationAskTest {
    private static final int ANDROID_11 = 30;
    private static final int ANDROID_12 = 32;
    private static final int ANDROID_13 = 33;
    private static final int ANDROID_16 = 36;

    @Test public void thePermissionNameIsAvailableBeforeTheApiThatIntroducedIt() {
        assertEquals("android.permission.POST_NOTIFICATIONS", NotificationAsk.PERMISSION);
    }

    @Test public void theAppOnAndroid13OrLaterAsks() {
        assertTrue(NotificationAsk.asks(ANDROID_13, false, false));
        assertTrue(NotificationAsk.asks(ANDROID_16, false, false));
    }

    /** Before Android 13 there is no such permission, and no dialog to show. */
    @Test public void anEarlierAndroidIsNeverAsked() {
        for (boolean granted : new boolean[] {false, true}) {
            for (boolean refused : new boolean[] {false, true}) {
                assertFalse(NotificationAsk.asks(ANDROID_11, granted, refused));
                assertFalse(NotificationAsk.asks(ANDROID_12, granted, refused));
            }
        }
    }

    @Test public void anAppThatMayShowNotificationsDoesNotAsk() {
        assertFalse(NotificationAsk.asks(ANDROID_13, true, false));
        assertFalse(NotificationAsk.asks(ANDROID_16, true, true));
    }

    /** Once: a viewer who said no is left alone, at every later opening of the app. */
    @Test public void aRefusalIsNotAskedAboutAgain() {
        assertFalse(NotificationAsk.asks(ANDROID_13, false, true));
        assertFalse(NotificationAsk.asks(ANDROID_16, false, true));
    }

    @Test public void onlyOneCombinationAsks() {
        int asking = 0;
        for (boolean granted : new boolean[] {false, true}) {
            for (boolean refused : new boolean[] {false, true}) {
                if (NotificationAsk.asks(ANDROID_16, granted, refused)) asking++;
            }
        }
        assertEquals(1, asking);
    }

    @Test public void theLogTellsTheThreeAnswersApart() {
        assertTrue(NotificationAsk.answer(true).contains("allowed"));
        assertTrue(NotificationAsk.answer(false).contains("refused"));
        assertTrue(NotificationAsk.answer(false).endsWith("does not ask again"));
        assertTrue(NotificationAsk.answer(null).endsWith("unanswered"));
    }
}
