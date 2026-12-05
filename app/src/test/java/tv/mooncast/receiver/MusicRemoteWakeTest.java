package tv.mooncast.receiver;

import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;
import static tv.mooncast.receiver.AndroidBoundaries.field;

import android.content.Context;
import android.content.ContextWrapper;
import android.view.KeyEvent;
import android.view.View;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.music.ViewerElsewhere;

/** Real activity dispatch; recording Android dispatch and screen visibility boundaries. */
public final class MusicRemoteWakeTest {
    @Test public void theCardOpeningDuplicateCannotToggleTheNewMusicScreen() throws Exception {
        Rig rig = new Rig();
        rig.openCard();
        assertTrue(rig.key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER, 0, 0, 10_121));
        assertEquals(0, rig.actions());
        assertEquals(List.of("Key duplicate_ok interval_ms=121"), rig.logs());
        rig.key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER, 0, 0, 10_500);
        assertEquals(1, rig.actions());
    }

    @Test public void anOkThatRevealsHiddenCommandsStillArmsTheDuplicateWindow() throws Exception {
        for (int key : new int[] {KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE}) {
            Rig rig = new Rig();
            rig.hidden(true);
            rig.barMarked(true);
            rig.key(KeyEvent.ACTION_DOWN, key, 0, 0, 1_000);
            assertEquals(1, rig.actions());
            rig.key(KeyEvent.ACTION_UP, key, 0, 0, 1_040);
            rig.key(KeyEvent.ACTION_DOWN, key, 0, 0, 1_121);
            assertEquals(1, rig.actions());
            assertEquals(List.of("Key duplicate_ok interval_ms=121"), rig.logs());
        }
    }

    @Test public void theActualScreenBarNeverConsumesOkAsRevealOnly() {
        for (int key : new int[] {KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE}) {
            for (boolean hidden : new boolean[] {false, true}) {
                for (boolean shown : new boolean[] {false, true}) {
                    tv.mooncast.receiver.card.ScreenBar bar =
                            new tv.mooncast.receiver.card.ScreenBar();
                    assertFalse(bar.key(key, 0, hidden, shown));
                    assertFalse(bar.key(key, 1, hidden, shown));
                }
            }
        }
    }

    @Test public void lateMusicKeysKeepTheirEventTimeAndTheirCommands() throws Exception {
        Rig rig = new Rig();
        rig.deliveredAt(2_400);
        rig.key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0, 0, 1_000);
        rig.deliveredAt(3_400);
        rig.key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0, 0, 1_500);
        assertEquals(2, rig.actions());
        assertEquals(List.of("Key late late_ms=1400 code=23", "Key late late_ms=1900 code=23"),
                rig.logs());
    }

    @Test public void backAndHomeReleaseSeekSilenceAsSoonAsTheyAreReported() throws Exception {
        for (String method : new String[] {"onBackPressed", "onUserLeaveHint"}) {
            Rig rig = new Rig();
            rig.lifecycle(method);
            Object aim = rig.music.getClass().getField("aim").get(rig.music);
            assertEquals(method, 1, aim.getClass().getField("cancellations").getInt(aim));
        }
    }

    @Test public void evenAnIgnoredOkReleasesTheMusicSeekSilence() throws Exception {
        Rig rig = new Rig();
        rig.key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0, 0, 1_000);
        rig.key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0, 0, 1_121);
        Object aim = rig.music.getClass().getField("aim").get(rig.music);
        assertEquals(2, aim.getClass().getField("cancellations").getInt(aim));
        assertEquals(1, rig.actions());
    }

    @Test public void duplicateOkIsIgnoredOnTheMusicScreenUsingEventTime() throws Exception {
        for (int key : new int[] {KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE}) {
            Rig rig = new Rig();
            rig.key(KeyEvent.ACTION_DOWN, key, 0, 0, 1_000);
            rig.key(KeyEvent.ACTION_UP, key, 0, 0, 1_040);
            rig.key(KeyEvent.ACTION_DOWN, key, 0, 0, 1_121);
            assertEquals(1, rig.actions());
            assertEquals(List.of("Key duplicate_ok interval_ms=121"), rig.logs());
            rig.key(KeyEvent.ACTION_DOWN, key, 0, 0, 1_621);
            assertEquals(2, rig.actions());
        }
    }

    @Test public void okAtExactly150MillisecondsIsASecondMusicCommand() throws Exception {
        Rig rig = new Rig();
        rig.key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0, 0, 1_000);
        rig.key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER, 0, 0, 1_150);
        assertEquals(2, rig.actions());
        assertTrue(rig.logs().isEmpty());
    }

    @Test public void aPhysicalPlayDuplicateSharesTheMusicToggleWindow() throws Exception {
        for (int first : new int[] {KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_DPAD_CENTER}) {
            Rig rig = new Rig();
            rig.key(KeyEvent.ACTION_DOWN, first, 0, 0, 1_000);
            rig.key(KeyEvent.ACTION_UP, first, 0, 0, 1_060);
            rig.key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY, 0, 0, 1_121);
            assertEquals(1, rig.actions());
            assertEquals(List.of("Key duplicate_ok interval_ms=121"), rig.logs());
            rig.key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY, 0, 0, 1_500);
            assertEquals(2, rig.actions());
        }
    }

    @Test public void aPhysicalPlayTwinOfTheOpeningOkCannotToggleMusic() throws Exception {
        Rig rig = new Rig();
        rig.openCard();
        rig.key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY, 0, 0, 10_121);
        assertEquals(0, rig.actions());
        assertEquals(List.of("Key duplicate_ok interval_ms=121"), rig.logs());
    }

    @Test public void hiddenVerticalNavigationOnlyReveals() throws Exception {
        for (int key : new int[] {KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN}) {
            Rig rig = new Rig();
            rig.hidden(true);
            assertTrue(rig.key(KeyEvent.ACTION_DOWN, key, 0));
            assertTrue(rig.key(KeyEvent.ACTION_DOWN, key, 1));
            assertTrue(rig.key(KeyEvent.ACTION_UP, key, 0));
            assertEquals(List.of(), rig.forwarded());
            assertEquals(0, rig.actions());
            assertEquals(List.of(key, key), rig.wakes());
        }
    }

    @Test public void hiddenOkActsAndSidesOnlyRecallTheControls() throws Exception {
        for (int key : new int[] {KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT}) {
            Rig rig = new Rig();
            rig.hidden(true);
            assertTrue(rig.key(KeyEvent.ACTION_DOWN, key, 0));
            assertEquals(key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT,
                    rig.key(KeyEvent.ACTION_UP, key, 0));
            assertEquals(key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER
                    ? 1 : 0, rig.actions());
            assertEquals(List.of(key), rig.wakes());
        }
    }

    @Test public void aHeldSideNeverCommandsTheMusic() throws Exception {
        Rig rig = new Rig();
        int key = KeyEvent.KEYCODE_DPAD_RIGHT;
        rig.key(KeyEvent.ACTION_DOWN, key, 0, 0, 1000);
        for (int i = 1; i <= 19; i++) rig.key(KeyEvent.ACTION_DOWN, key, i, 0, 1000 + i * 50);
        assertEquals(0, rig.actions());
        assertEquals("a side away from the bar asks nothing", List.of(), rig.orders());
    }

    /** The activity passes both halves of the key and every Android repeat to the one aim. */
    @Test public void theSidesOfTheSelectedBarReachTheSharedAimWithTheirRepeats() throws Exception {
        Rig rig = new Rig();
        rig.barMarked(true);
        assertTrue(rig.key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, 0, 0, 1000));
        assertTrue(rig.key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_LEFT, 0, 0, 1100));
        assertTrue(rig.key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, 0, 0, 1500));
        assertTrue(rig.key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, 1, 0, 1900));
        assertTrue(rig.key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, 2, 0, 1950));
        assertTrue(rig.key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT, 2, 0, 1975));
        assertEquals(List.of("DOWN false 0 1000", "UP false 0 1100", "DOWN true 0 1500",
                "DOWN true 1 1900", "DOWN true 2 1950", "UP true 2 1975"), rig.orders());
        assertEquals(0, rig.actions());
    }

    @Test public void anUnmarkedPressCannotLogTheReleaseOfAnEarlierLostPress() throws Exception {
        Rig rig = new Rig();
        rig.barMarked(true);
        rig.key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, 0, 0, 1000);
        rig.barMarked(false);
        rig.key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, 0, 0, 60_000);
        rig.key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT, 0, 0, 60_100);
        assertEquals(List.of(false), rig.loggedUps());
    }

    @Test public void anUnmarkedSideReleaseIsNotLogged() throws Exception {
        Rig rig = new Rig();
        rig.key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, 0);
        rig.key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT, 0);
        assertEquals(List.of(false), rig.loggedUps());
    }

    @Test public void leavingTheSelectedBarEndsTheGesture() throws Exception {
        Rig rig = new Rig();
        rig.barMarked(true);
        rig.key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, 0);
        rig.key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, 0);
        assertEquals(List.of("DOWN true 0 1000", "end"), rig.orders());
    }

    @Test public void coveringTheScreenEndsItsGesture() throws Exception {
        Rig rig = new Rig();
        rig.barMarked(true);
        rig.key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, 0);
        rig.pause();
        assertEquals(List.of("DOWN true 0 1000", "end"), rig.orders());
    }

    @Test public void skippingWhileThePanelReappearsAbandonsInsteadOfEndingTheGesture()
            throws Exception {
        for (int key : new int[] {KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS,
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_REWIND}) {
            Rig rig = new Rig();
            rig.barMarked(true);
            rig.key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, 0);
            rig.hidden(true);
            rig.key(KeyEvent.ACTION_DOWN, key, 0);
            assertEquals(List.of("DOWN true 0 1000", "abandon"), rig.orders());
            assertEquals(key, rig.lastKey());
        }
    }

    /** A side that only brings the hidden commands back moves nothing. */
    @Test public void aSideThatRecallsTheCommandsMovesNothing() throws Exception {
        Rig rig = new Rig();
        rig.barMarked(true);
        rig.hidden(true);
        assertTrue(rig.key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, 0));
        assertEquals(List.of("end"), rig.orders());
    }

    @Test public void mediaKeysRevealAndKeepTheirExistingActionWithoutEatingTheirRelease()
            throws Exception {
        for (int key : new int[] {KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY,
                KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_PREVIOUS,
                KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_REWIND,
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD}) {
            Rig rig = new Rig();
            rig.hidden(true);
            assertTrue(rig.key(KeyEvent.ACTION_DOWN, key, 0));
            assertTrue(rig.key(KeyEvent.ACTION_DOWN, key, 1));
            assertFalse(rig.key(KeyEvent.ACTION_UP, key, 0));
            assertEquals(List.of("0:" + key + ":0", "0:" + key + ":1", "1:" + key + ":0"),
                    rig.forwarded());
            assertEquals("a repeated media key does not toggle the sound twice", 1,
                    rig.actions());
            assertEquals(List.of(key, key), rig.wakes());
        }
    }

    @Test public void backAndVolumeStillReachAndroid() throws Exception {
        for (int key : new int[] {KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN,
                KeyEvent.KEYCODE_VOLUME_MUTE}) {
            Rig rig = new Rig();
            rig.hidden(true);
            assertFalse(rig.key(KeyEvent.ACTION_DOWN, key, 0));
            assertFalse(rig.key(KeyEvent.ACTION_UP, key, 0));
            assertEquals(List.of("0:" + key + ":0", "1:" + key + ":0"), rig.forwarded());
            assertEquals(key == KeyEvent.KEYCODE_BACK ? List.of() : List.of(key), rig.wakes());
            assertEquals(0, rig.actions());
        }
    }

    @Test public void visibleNavigationControlsTheMusicSender() throws Exception {
        Rig rig = new Rig();
        rig.hidden(false);
        assertTrue(rig.key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, 0));
        assertTrue(rig.key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0));
        assertFalse(rig.key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0));
        assertEquals(1, rig.actions());
        assertEquals(3, rig.forwarded().size());
    }

    @Test public void pausingStopsWakeAndDoesNotKeepAConsumedPressIntoTheNextResume()
            throws Exception {
        Rig rig = new Rig();
        rig.hidden(true);
        assertTrue(rig.key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP, 0));
        rig.pause();
        assertFalse(rig.key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_NEXT, 0));
        assertFalse(rig.key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_UP, 0));
        assertEquals("covered music must not wake from keys for another screen",
                List.of(KeyEvent.KEYCODE_DPAD_UP), rig.wakes());
        rig.resume();
        assertFalse(rig.key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP, 0));
        assertEquals("an old reveal-only press cannot swallow the next press", 0, rig.actions());
    }

    @Test public void onlyTheFallbackOfAGamepadOrEscapeGetsTheRemoteRule() throws Exception {
        for (int[] pair : new int[][] {
                {KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER},
                {KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_DPAD_CENTER},
                {KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_DPAD_CENTER},
                {KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK},
                {KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_BACK}}) {
            Rig rig = new Rig();
            rig.hidden(true);
            assertFalse(rig.key(KeyEvent.ACTION_DOWN, pair[0], 0));
            assertEquals("the original press neither acts nor recalls", List.of(), rig.wakes());
            boolean ok = pair[1] == KeyEvent.KEYCODE_DPAD_CENTER;
            assertEquals(ok, rig.key(KeyEvent.ACTION_DOWN, pair[1], 0,
                    KeyEvent.FLAG_FALLBACK));
            assertEquals(ok, rig.key(KeyEvent.ACTION_DOWN, pair[1], 1,
                    KeyEvent.FLAG_FALLBACK));
            assertEquals(ok ? 1 : 0, rig.actions());
            assertFalse(rig.key(KeyEvent.ACTION_UP, pair[0], 0));
            assertFalse(rig.key(KeyEvent.ACTION_UP, pair[1], 0,
                    KeyEvent.FLAG_FALLBACK));
            assertEquals(ok ? List.of(pair[1], pair[1]) : List.of(), rig.wakes());
            assertFalse(rig.key(KeyEvent.ACTION_DOWN, pair[0], 0));
            assertEquals(ok, rig.key(KeyEvent.ACTION_DOWN, pair[1], 0,
                    KeyEvent.FLAG_FALLBACK, 1_500));
            assertEquals("a distinct visible OK keeps its action", ok ? 2 : 0, rig.actions());
        }
    }

    @Test public void everyGamepadButtonWithoutAFallbackLeavesTheCommandsAlone() throws Exception {
        for (int key : new int[] {KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B,
                KeyEvent.KEYCODE_BUTTON_C, KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_Y,
                KeyEvent.KEYCODE_BUTTON_Z, KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1,
                KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2,
                KeyEvent.KEYCODE_BUTTON_THUMBL, KeyEvent.KEYCODE_BUTTON_THUMBR,
                KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_BUTTON_SELECT,
                KeyEvent.KEYCODE_BUTTON_MODE, KeyEvent.KEYCODE_BUTTON_1,
                KeyEvent.KEYCODE_BUTTON_16}) {
            Rig rig = new Rig();
            rig.hidden(true);
            assertFalse(rig.key(KeyEvent.ACTION_DOWN, key, 0));
            assertFalse(rig.key(KeyEvent.ACTION_UP, key, 0));
            assertEquals(List.of(), rig.wakes());
            assertEquals(0, rig.actions());
        }
    }

    @Test public void explicitMediaKeysKeepTheirIdentityAndRequireAResumedAttachedScreen()
            throws Exception {
        for (int key : new int[] {KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE,
                KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_NEXT,
                KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD}) {
            Rig rig = new Rig();
            assertTrue(rig.key(KeyEvent.ACTION_DOWN, key, 0));
            assertEquals(key, rig.lastKey());
            field(rig.activity, "resumed", false);
            assertFalse(rig.key(KeyEvent.ACTION_DOWN, key, 0));
            field(rig.activity, "resumed", true);
            field(rig.activity, "attached", false);
            assertFalse(rig.key(KeyEvent.ACTION_DOWN, key, 0));
            assertEquals(1, rig.actions());
        }
    }

    private static final class Rig {
        final AndroidBoundaries runtime = new AndroidBoundaries(name ->
                name.equals("tv.mooncast.receiver.MusicActivity")
                || name.equals("tv.mooncast.receiver.keys.OkPress")
                || name.startsWith("tv.mooncast.receiver.music.CardRemote"))
                .replace("tv.mooncast.receiver.PairingCodeBoard", RecordingBoard.class)
                .replace("tv.mooncast.receiver.ReceiverService", RecordingService.class)
                .replace("tv.mooncast.receiver.SessionExit", RecordingExit.class)
                .replace("tv.mooncast.receiver.PairingCodeBoard$Under", RecordingBoard.Under.class)
                .replace("android.app.Activity", RecordingActivity.class)
                .replace("android.view.KeyEvent", RecordingKey.class)
                .replace("android.os.SystemClock", MediaKeyReceptionTest.RecordingClock.class)
                .replace("tv.mooncast.receiver.LogcatLog", MediaKeyReceptionTest.RecordingLog.class)
                .replace("tv.mooncast.receiver.card.MusicScreenView", RecordingScreen.class)
                .replace("tv.mooncast.receiver.music.NowPlaying", RecordingMusic.class)
                .replace("tv.mooncast.receiver.music.BarAim", RecordingAim.class);
        final Class<?> type = runtime.loadClass("tv.mooncast.receiver.MusicActivity");
        final Class<?> keys = runtime.loadClass("android.view.KeyEvent");
        final Object activity = allocate(type);
        final Object screen = allocate(runtime.loadClass(
                "tv.mooncast.receiver.card.MusicScreenView"));
        final Object music = allocate(runtime.loadClass("tv.mooncast.receiver.music.NowPlaying"));

        void openCard() throws Exception {
            Class<?> type = runtime.loadClass("tv.mooncast.receiver.music.CardRemote");
            Class<?> marks = runtime.loadClass(type.getName() + "$Marks");
            Class<?> later = runtime.loadClass(type.getName() + "$Later");
            Class<?> jumps = runtime.loadClass(type.getName() + "$Jumps");
            Object card = type.getConstructor(marks, later, jumps, long.class).newInstance(
                    java.lang.reflect.Proxy.newProxyInstance(runtime, new Class<?>[] {marks},
                            (proxy, method, args) -> null),
                    java.lang.reflect.Proxy.newProxyInstance(runtime, new Class<?>[] {later},
                            (proxy, method, args) -> null),
                    java.lang.reflect.Proxy.newProxyInstance(runtime, new Class<?>[] {jumps},
                            (proxy, method, args) -> null), 400L);
            type.getMethod("take").invoke(card);
            type.getMethod("key", int.class, boolean.class, int.class, long.class, boolean.class)
                    .invoke(card, KeyEvent.KEYCODE_DPAD_CENTER, true, 0, 10_000L, false);
            type.getMethod("stop").invoke(card);
        }

        Rig() throws Exception {
            type.getField("forwarded").set(activity, new ArrayList<String>());
            screen.getClass().getField("wakes").set(screen, new ArrayList<Integer>());
            field(activity, "card", screen);
            field(activity, "music", music);
            field(activity, "service", runtime.loadClass("tv.mooncast.receiver.ReceiverService")
                    .getConstructor().newInstance());
            field(activity, "viewer", new ViewerElsewhere());
            field(activity, "resumed", true);
            field(activity, "attached", true);
            field(activity, "revealKey", -1);
            Object aim = runtime.loadClass("tv.mooncast.receiver.music.BarAim")
                    .getConstructor().newInstance();
            music.getClass().getField("aim").set(music, aim);
        }
        boolean key(int action, int key, int repeat) throws Exception {
            return key(action, key, repeat, 0);
        }
        boolean key(int action, int key, int repeat, int flags) throws Exception {
            return key(action, key, repeat, flags, 1000);
        }
        boolean key(int action, int key, int repeat, int flags, long at) throws Exception {
            Object event = keys.getConstructor(int.class, int.class, int.class, int.class, long.class)
                    .newInstance(action, key, repeat, flags, at);
            return (boolean) type.getMethod("dispatchKeyEvent", keys).invoke(activity, event);
        }
        void hidden(boolean value) throws Exception {
            screen.getClass().getField("hidden").setBoolean(screen, value);
        }
        void deliveredAt(long nowMs) throws Exception {
            runtime.loadClass("android.os.SystemClock").getField("now").setLong(null, nowMs);
        }
        @SuppressWarnings("unchecked") List<String> logs() throws Exception {
            return (List<String>) runtime.loadClass("tv.mooncast.receiver.LogcatLog")
                    .getField("lines").get(null);
        }
        int actions() throws Exception { return music.getClass().getField("actions").getInt(music); }
        void barMarked(boolean value) throws Exception {
            screen.getClass().getField("marked").setBoolean(screen, value);
        }
        @SuppressWarnings("unchecked") List<String> orders() throws Exception {
            Object aim = music.getClass().getField("aim").get(music);
            return (List<String>) aim.getClass().getField("events").get(aim);
        }
        @SuppressWarnings("unchecked") List<Boolean> loggedUps() throws Exception {
            Object aim = music.getClass().getField("aim").get(music);
            return (List<Boolean>) aim.getClass().getField("loggedUps").get(aim);
        }
        int lastKey() throws Exception { return music.getClass().getField("lastKey").getInt(music); }
        @SuppressWarnings("unchecked") List<String> forwarded() throws Exception {
            return (List<String>) type.getField("forwarded").get(activity);
        }
        @SuppressWarnings("unchecked") List<Integer> wakes() throws Exception {
            return (List<Integer>) screen.getClass().getField("wakes").get(screen);
        }
        void pause() throws Exception { lifecycle("onPause"); }
        void resume() throws Exception {
            field(activity, "attached", false);
            lifecycle("onResume");
            field(activity, "attached", true);
        }
        void lifecycle(String name) throws Exception {
            Method method = type.getDeclaredMethod(name);
            method.setAccessible(true);
            method.invoke(activity);
        }
    }

    public static class RecordingActivity extends ContextWrapper {
        public void setTurnScreenOn(boolean wake) { }
        public List<String> forwarded;
        public RecordingActivity() { super(null); }
        public boolean dispatchKeyEvent(RecordingKey event) {
            forwarded.add(event.action + ":" + event.key + ":" + event.repeat);
            return event.action == KeyEvent.ACTION_DOWN ? onKeyDown(event.key, event)
                    : onKeyUp(event.key, event);
        }
        public boolean onKeyDown(int key, RecordingKey event) { return false; }
        public boolean onKeyUp(int key, RecordingKey event) { return false; }
        protected void onUserLeaveHint() {}
        public void onBackPressed() {}
        protected void onPause() { }
        protected void onResume() { }
    }
    public static final class RecordingKey {
        public final int action, key, repeat, flags;
        private final long at;
        public RecordingKey(int action, int key, int repeat, int flags, long at) {
            this.action = action; this.key = key; this.repeat = repeat; this.flags = flags;
            this.at = at;
        }
        public static boolean isGamepadButton(int key) {
            return key >= KeyEvent.KEYCODE_BUTTON_A && key <= KeyEvent.KEYCODE_BUTTON_MODE
                    || key >= KeyEvent.KEYCODE_BUTTON_1 && key <= KeyEvent.KEYCODE_BUTTON_16;
        }
        public int getAction() { return action; }
        public int getKeyCode() { return key; }
        public int getRepeatCount() { return repeat; }
        public int getFlags() { return flags; }
        public long getEventTime() { return at; }
    }
    public static final class RecordingScreen extends View {
        public boolean hidden;
        public List<Integer> wakes;
        public RecordingScreen(Context context) { super(context); }
        public boolean marked;
        public boolean remoteKey(int key, int repeats) {
            wakes.add(key);
            boolean wasHidden = hidden;
            hidden = false;
            if (wasHidden) marked = false;
            else if (repeats == 0 && (key == KeyEvent.KEYCODE_DPAD_UP
                    || key == KeyEvent.KEYCODE_DPAD_DOWN)) marked = !marked;
            return wasHidden && (key == KeyEvent.KEYCODE_DPAD_UP
                    || key == KeyEvent.KEYCODE_DPAD_DOWN);
        }
        public boolean barMarked() { return marked; }
    }
    public static final class RecordingService {
        public void onMusicScreenLeaving(boolean leaving) {}
    }
    public static final class RecordingExit {
        public static void withBack(RecordingActivity screen, RecordingService service) {}
    }
    public static final class RecordingBoard {
        public interface Under { void onCodeCover(boolean opaque); }
    }
    public static final class RecordingMusic {
        public int actions;
        public int lastKey;
        public RecordingAim aim;
        public void onViewerKey(int keyCode) { actions++; lastKey = keyCode; }
        public RecordingAim barAim() { return aim; }
    }
    public static final class RecordingAim {
        public final List<String> events = new ArrayList<>();
        public final List<Boolean> loggedUps = new ArrayList<>();
        public int cancellations;
        public void cancelSilence(String reason) { cancellations++; }
        public void side(boolean forward, int repeats, long atMs) {
            events.add("DOWN " + forward + " " + repeats + " " + atMs);
        }
        public void up(boolean forward, int repeats, long atMs) {
            up(forward, repeats, atMs, true);
        }
        public void up(boolean forward, int repeats, long atMs, boolean logKey) {
            loggedUps.add(logKey);
            events.add("UP " + forward + " " + repeats + " " + atMs);
        }
        public void endGesture() { events.add("end"); }
        public void abandon() { events.add("abandon"); }
    }
}
