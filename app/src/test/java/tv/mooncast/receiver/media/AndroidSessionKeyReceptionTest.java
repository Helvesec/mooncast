package tv.mooncast.receiver.media;

import static org.junit.Assert.*;

import android.os.Parcel;
import android.os.Parcelable;
import android.view.KeyEvent;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.AndroidBoundaries;
import tv.mooncast.receiver.airplay.ReceiverLog;

/** Real Android media-session callback, with only Android and presenter boundaries recorded. */
public final class AndroidSessionKeyReceptionTest {
    @Test public void hardwareDuplicateOkIsIgnoredAndHalfASecondRemainsTwoCommands()
            throws Exception {
        for (int key : new int[] {KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE}) {
            Rig rig = new Rig();
            assertTrue(rig.key(KeyEvent.ACTION_DOWN, key, 0, 1_000));
            assertTrue(rig.key(KeyEvent.ACTION_UP, key, 0, 1_040));
            assertTrue(rig.key(KeyEvent.ACTION_DOWN, key, 0, 1_121));
            assertEquals(List.of(ViewerCommand.PLAY_PAUSE), rig.orders());
            assertEquals(List.of("Key duplicate_ok interval_ms=121"), rig.logs());
            rig.key(KeyEvent.ACTION_DOWN, key, 0, 1_621);
            assertEquals(List.of(ViewerCommand.PLAY_PAUSE, ViewerCommand.PLAY_PAUSE), rig.orders());
        }
    }

    @Test public void lateVideoMediaKeysKeepTheirEventTimeAndReportTheirCode() throws Exception {
        Rig rig = new Rig();
        rig.deliveredAt(2_400);
        rig.key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0, 1_000);
        rig.deliveredAt(2_401);
        rig.key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0, 1_500);
        assertEquals(List.of(ViewerCommand.PLAY_PAUSE, ViewerCommand.PLAY_PAUSE), rig.orders());
        assertEquals(List.of("Key late late_ms=1400 code=85", "Key late late_ms=901 code=85"),
                rig.logs());
    }

    @Test public void mediaRepeatsExplicitOrdersAndUnkeyedCallbacksKeepTheirExistingMeaning()
            throws Exception {
        Rig rig = new Rig();
        rig.key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0, 1_000);
        rig.key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 1, 1_400);
        rig.key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY, 0, 1_450);
        rig.key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE, 0, 1_475);
        rig.key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0, 1_500);
        rig.callback("onPlay");
        rig.callback("onPause");
        assertEquals(List.of(ViewerCommand.PLAY_PAUSE, ViewerCommand.PLAY, ViewerCommand.PAUSE,
                ViewerCommand.PLAY_PAUSE, ViewerCommand.PLAY, ViewerCommand.PAUSE), rig.orders());
        assertTrue(rig.logs().isEmpty());
    }

    @Test public void unknownAndAbsentKeysAreNeitherLoggedNorTurnedIntoOrders() throws Exception {
        Rig rig = new Rig();
        rig.deliveredAt(2_400);
        assertFalse(rig.key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP, 0, 1_000));
        assertFalse(rig.button(null));
        assertTrue(rig.orders().isEmpty());
        assertTrue(rig.logs().isEmpty());
    }

    @Test public void explicitPlayNeitherUsesNorArmsTheVideoSessionToggleWindow() throws Exception {
        for (boolean playFirst : new boolean[] {true, false}) {
            Rig rig = new Rig();
            int first = playFirst ? KeyEvent.KEYCODE_MEDIA_PLAY : KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE;
            int second = playFirst ? KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE : KeyEvent.KEYCODE_MEDIA_PLAY;
            rig.key(KeyEvent.ACTION_DOWN, first, 0, 1_000);
            rig.key(KeyEvent.ACTION_UP, first, 0, 1_060);
            rig.key(KeyEvent.ACTION_DOWN, second, 0, 1_121);
            assertEquals(playFirst ? List.of(ViewerCommand.PLAY, ViewerCommand.PLAY_PAUSE)
                    : List.of(ViewerCommand.PLAY_PAUSE, ViewerCommand.PLAY), rig.orders());
            assertTrue(rig.logs().isEmpty());
        }
    }

    private static final class Rig {
        final AndroidBoundaries runtime = new AndroidBoundaries(name ->
                name.equals("tv.mooncast.receiver.media.AndroidSession")
                || name.startsWith("tv.mooncast.receiver.media.AndroidSession$")
                || name.equals("tv.mooncast.receiver.media.Presence$Session"))
                .replace("android.content.Context", RecordingContext.class)
                .replace("android.content.Intent", RecordingIntent.class)
                .replace("android.os.Handler", RecordingHandler.class)
                .replace("android.os.PowerManager", RecordingPower.class)
                .replace("android.os.SystemClock", RecordingClock.class)
                .replace("android.view.KeyEvent", RecordingKey.class)
                .replace("android.media.session.MediaSession", RecordingSession.class)
                .replace("android.media.session.MediaSession$Callback", RecordingCallback.class)
                .replace("tv.mooncast.receiver.media.MediaPresenter", RecordingPresenter.class)
                .replace("tv.mooncast.receiver.LogcatLog", RecordingLog.class);
        final Class<?> platformType = runtime.loadClass(
                "tv.mooncast.receiver.media.AndroidSession$AndroidPlatform");
        final Class<?> callbackType = runtime.loadClass("android.media.session.MediaSession$Callback");
        final Object presenter;
        final Object callback;
        Rig() throws Exception {
            Class<?> contextType = runtime.loadClass("android.content.Context");
            Class<?> handlerType = runtime.loadClass("android.os.Handler");
            Class<?> presenterType = runtime.loadClass("tv.mooncast.receiver.media.MediaPresenter");
            presenter = presenterType.getConstructor().newInstance();
            Constructor<?> constructor = platformType.getDeclaredConstructor(
                    contextType, handlerType, presenterType);
            constructor.setAccessible(true);
            Object platform = constructor.newInstance(contextType.getConstructor().newInstance(),
                    handlerType.getConstructor().newInstance(), presenter);
            Method open = platformType.getDeclaredMethod("open");
            open.setAccessible(true);
            open.invoke(platform);
            Class<?> sessionType = runtime.loadClass("android.media.session.MediaSession");
            Object session = sessionType.getField("latest").get(null);
            callback = sessionType.getField("callback").get(session);
        }
        boolean key(int action, int code, int repeats, long eventMs) throws Exception {
            Object key = runtime.loadClass("android.view.KeyEvent")
                    .getConstructor(int.class, int.class, int.class, long.class)
                    .newInstance(action, code, repeats, eventMs);
            return button(key);
        }
        boolean button(Object key) throws Exception {
            Class<?> intentType = runtime.loadClass("android.content.Intent");
            Object intent = intentType.getConstructor().newInstance();
            intentType.getField("key").set(intent, key);
            return (boolean) callbackType.getMethod("onMediaButtonEvent", intentType)
                    .invoke(callback, intent);
        }
        void callback(String method) throws Exception { callbackType.getMethod(method).invoke(callback); }
        void deliveredAt(long nowMs) throws Exception {
            runtime.loadClass("android.os.SystemClock").getField("now").setLong(null, nowMs);
        }
        @SuppressWarnings("unchecked") List<ViewerCommand> orders() throws Exception {
            return (List<ViewerCommand>) presenter.getClass().getField("orders").get(presenter);
        }
        @SuppressWarnings("unchecked") List<String> logs() throws Exception {
            return (List<String>) runtime.loadClass("tv.mooncast.receiver.LogcatLog")
                    .getField("lines").get(null);
        }
    }

    public static final class RecordingContext {
        public <T> T getSystemService(Class<T> type) { return type.cast(new RecordingPower()); }
    }
    public static final class RecordingHandler {}
    public static final class RecordingPower { public boolean isInteractive() { return true; } }
    public static final class RecordingClock {
        public static long now;
        public static long uptimeMillis() { return now; }
    }
    public static final class RecordingIntent {
        public Parcelable key;
        @SuppressWarnings("unchecked")
        public <T extends Parcelable> T getParcelableExtra(String name) { return (T) key; }
    }
    public static final class RecordingKey implements Parcelable {
        private final int action, code, repeats;
        private final long at;
        public RecordingKey(int action, int code, int repeats, long at) {
            this.action = action; this.code = code; this.repeats = repeats; this.at = at;
        }
        public int getAction() { return action; }
        public int getKeyCode() { return code; }
        public int getRepeatCount() { return repeats; }
        public long getEventTime() { return at; }
        public int describeContents() { return 0; }
        public void writeToParcel(Parcel output, int flags) {}
    }
    public static final class RecordingSession {
        public static RecordingSession latest;
        public RecordingCallback callback;
        public RecordingSession(RecordingContext context, String name) { latest = this; }
        public void setCallback(RecordingCallback value, RecordingHandler handler) { callback = value; }
    }
    public static class RecordingCallback {
        public boolean onMediaButtonEvent(RecordingIntent intent) { return false; }
        public void onPlay() {}
        public void onPause() {}
        public void onStop() {}
        public void onFastForward() {}
        public void onRewind() {}
        public void onSeekTo(long positionMs) {}
    }
    public static final class RecordingPresenter {
        public final List<ViewerCommand> orders = new ArrayList<>();
        public void onSessionOrder(ViewerCommand order, boolean awake) { orders.add(order); }
        public void onSessionOrder(ViewerCommand order, boolean awake, long heldMs) { orders.add(order); }
        public void onSeek(double seconds) {}
    }
    public static final class RecordingLog implements ReceiverLog {
        public static final List<String> lines = new ArrayList<>();
        public void info(String line) { lines.add(line); }
        public void warn(String line, Throwable cause) { lines.add(line); }
    }
}
