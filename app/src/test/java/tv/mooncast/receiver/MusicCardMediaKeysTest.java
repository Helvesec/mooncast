package tv.mooncast.receiver;

import static android.media.session.PlaybackState.STATE_PAUSED;
import static android.media.session.PlaybackState.STATE_PLAYING;
import static org.junit.Assert.*;

import android.os.Parcel;
import android.os.Parcelable;
import android.view.KeyEvent;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.Consumer;
import tv.mooncast.receiver.airplay.MusicCommand;
import org.junit.Test;

/** The real card session adapter, with Android calls recorded at the platform boundary. */
public final class MusicCardMediaKeysTest {
    private static final int[] MEDIA = {KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_NEXT,
            KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD};

    @Test public void callbacksPreserveTheExplicitMediaOrder() throws Exception {
        Rig rig = new Rig();
        for (String method : new String[] {"onPlay", "onPause", "onSkipToPrevious",
                "onSkipToNext", "onRewind", "onFastForward"}) rig.callback(method);
        assertEquals(List.of(MusicCommand.PLAY, MusicCommand.PAUSE), rig.commands);
        assertEquals(List.of(KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_NEXT,
                KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD), rig.orders);
    }

    @Test public void aPlayCallbackDoesNotReuseThePhysicalPlayKeyRoute() throws Exception {
        Rig rig = new Rig();
        assertTrue(rig.button(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY, 0));
        rig.callback("onPlay");
        rig.callback("onSkipToNext");
        rig.callback("onPause");
        assertEquals(List.of(KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_NEXT),
                rig.orders);
        assertEquals(List.of(MusicCommand.PLAY, MusicCommand.PAUSE), rig.commands);
    }

    @Test public void everyMediaPressActsOnceDespiteHeldRepeatsAndRelease() throws Exception {
        for (int key : MEDIA) {
            Rig rig = new Rig();
            assertTrue(rig.button(KeyEvent.ACTION_DOWN, key, 0));
            for (int repeat = 1; repeat <= 5; repeat++) {
                assertTrue(rig.button(KeyEvent.ACTION_DOWN, key, repeat));
            }
            assertTrue(rig.button(KeyEvent.ACTION_UP, key, 0));
            assertEquals(List.of(key), rig.orders);
        }
    }

    @Test public void evenAnIgnoredMediaOkReleasesTheMusicSeekSilence() throws Exception {
        int[] cancelled = {0};
        Rig rig = new Rig(() -> cancelled[0]++);
        rig.button(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0, 1_000);
        rig.button(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0, 1_121);
        assertEquals(2, cancelled[0]);
        assertEquals(List.of(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE), rig.orders);
        rig.button(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0, 1_161);
        rig.button(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 1, 1_200);
        rig.button(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY, 0, 2_000);
        rig.button(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE, 0, 2_500);
        assertEquals(3, cancelled[0]);
    }

    @Test public void aPhysicalPlayDuplicateSharesTheCardSessionToggleWindow() throws Exception {
        for (int first : new int[] {KeyEvent.KEYCODE_MEDIA_PLAY,
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE}) {
            Rig rig = new Rig();
            rig.button(KeyEvent.ACTION_DOWN, first, 0, 1_000);
            rig.button(KeyEvent.ACTION_UP, first, 0, 1_060);
            rig.button(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY, 0, 1_121);
            assertEquals(List.of(first), rig.orders);
            rig.button(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY, 0, 1_500);
            assertEquals(List.of(first, KeyEvent.KEYCODE_MEDIA_PLAY), rig.orders);
            rig.callback("onPlay");
            rig.callback("onPlay");
            assertEquals(List.of(MusicCommand.PLAY, MusicCommand.PLAY), rig.commands);
        }
    }

    @Test public void aHardwarePlayPauseDuplicateUsesEventTimeDespiteLateDelivery()
            throws Exception {
        Rig rig = new Rig();
        rig.at(5_000);
        rig.button(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0, 1_000);
        rig.at(5_001);
        rig.button(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0, 1_121);
        assertEquals(List.of(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE), rig.orders);
        rig.button(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0, 1_621);
        assertEquals(List.of(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE), rig.orders);
    }

    @Test public void navigationAndOkRemainWithTheApplicationUnderTheCard() throws Exception {
        Rig rig = new Rig();
        for (int key : new int[] {KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_BACK,
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_VOLUME_UP}) {
            assertFalse(rig.button(KeyEvent.ACTION_DOWN, key, 0));
            assertFalse(rig.button(KeyEvent.ACTION_UP, key, 0));
        }
        assertEquals(List.of(), rig.orders);
        assertEquals(List.of(), rig.commands);
    }

    @Test public void anIntentWithoutAKeyHasNoOrder() throws Exception {
        Rig rig = new Rig();
        assertFalse(rig.button(null));
        assertEquals(List.of(), rig.orders);
        assertEquals(List.of(), rig.commands);
    }

    @Test public void asleepCallbacksAndKeysNeverCommandTheSender() throws Exception {
        Rig rig = new Rig();
        rig.awake(false);
        for (String method : new String[] {"onPlay", "onPause", "onSkipToPrevious",
                "onSkipToNext", "onRewind", "onFastForward"}) rig.callback(method);
        for (int key : MEDIA) assertTrue(rig.button(KeyEvent.ACTION_DOWN, key, 0));
        assertEquals(List.of(), rig.orders);
        assertEquals(List.of(), rig.commands);
    }

    @Test public void unkeyedAssistantBurstRemainsIgnoredFor1500Milliseconds() throws Exception {
        for (String method : new String[] {"onPlay", "onPause", "onSkipToPrevious",
                "onSkipToNext", "onRewind", "onFastForward"}) {
            Rig rig = new Rig();
            rig.at(100);
            rig.awake(false);
            rig.callback(method);
            rig.awake(true);
            for (long time : new long[] {100, 110, 1600}) {
                rig.at(time);
                rig.callback(method);
            }
            assertEquals(List.of(), rig.orders);
            assertEquals(List.of(), rig.commands);
            rig.at(1601);
            rig.callback(method);
            assertEquals(1, rig.orders.size() + rig.commands.size());
        }
    }

    @Test public void anAwakePhysicalKeyWorksDuringTheAssistantSuppressionWindow()
            throws Exception {
        for (int key : MEDIA) {
            Rig rig = new Rig();
            rig.awake(false);
            rig.at(100);
            rig.callback("onPause");
            rig.awake(true);
            rig.at(110);
            assertTrue(rig.button(KeyEvent.ACTION_DOWN, key, 0));
            assertEquals(List.of(key), rig.orders);
        }
    }

    @Test public void openingSaysThePlaybackStateBeforeActivatingAndCloseIsIdempotent()
            throws Exception {
        Rig rig = new Rig();
        assertEquals(List.of("construct", "callback", "state", "active:true"), rig.events());
        rig.invoke("open");
        assertEquals(4, rig.events().size());
        long actions = rig.stateActions();
        long expected = android.media.session.PlaybackState.ACTION_PLAY
                | android.media.session.PlaybackState.ACTION_PAUSE
                | android.media.session.PlaybackState.ACTION_PLAY_PAUSE
                | android.media.session.PlaybackState.ACTION_SKIP_TO_NEXT
                | android.media.session.PlaybackState.ACTION_SKIP_TO_PREVIOUS
                | android.media.session.PlaybackState.ACTION_FAST_FORWARD
                | android.media.session.PlaybackState.ACTION_REWIND;
        assertEquals(expected, actions);
        rig.invoke("close");
        rig.invoke("close");
        assertEquals(List.of("construct", "callback", "state", "active:true",
                "active:false", "release"), rig.events());
    }

    @Test public void openingOnPausedMusicKeepsTheSessionActiveAndReportsPause() throws Exception {
        Rig rig = new Rig(() -> {}, false);
        assertEquals(STATE_PAUSED, rig.stateCode());
        assertEquals(0f, rig.stateSpeed(), 0f);
        assertEquals(List.of("construct", "callback", "state", "active:true"), rig.events());
        rig.callback("onPlay");
        assertEquals(List.of(MusicCommand.PLAY), rig.commands);
        assertEquals(STATE_PAUSED, rig.stateCode());
    }

    @Test public void pauseAndResumeUpdateTheSameSessionOnlyWhenPlaybackChanges() throws Exception {
        Rig rig = new Rig();
        assertEquals(STATE_PLAYING, rig.stateCode());
        assertEquals(1f, rig.stateSpeed(), 0f);
        rig.refreshPlayback(false);
        assertEquals(STATE_PAUSED, rig.stateCode());
        assertEquals(0f, rig.stateSpeed(), 0f);
        rig.refreshPlayback(false);
        rig.refreshPlayback(true);
        assertEquals(STATE_PLAYING, rig.stateCode());
        assertEquals(1f, rig.stateSpeed(), 0f);
        assertEquals(List.of("construct", "callback", "state", "active:true", "state", "state"),
                rig.events());
        rig.invoke("close");
        rig.refreshPlayback(false);
        assertEquals(STATE_PLAYING, rig.stateCode());
        rig.invoke("open");
        assertEquals(STATE_PAUSED, rig.stateCode());
    }

    private static final class Rig {
        final List<Integer> orders = new ArrayList<>();
        final List<MusicCommand> commands = new ArrayList<>();
        final AndroidBoundaries runtime = new AndroidBoundaries(name ->
                name.startsWith("tv.mooncast.receiver.MusicCardKeys")
                || name.equals("tv.mooncast.receiver.music.CardOrders")
                || name.equals("tv.mooncast.receiver.music.SilenceKeys"))
                .replace("android.content.Context", RecordingContext.class)
                .replace("android.content.Intent", RecordingIntent.class)
                .replace("android.os.Handler", RecordingHandler.class)
                .replace("android.os.PowerManager", RecordingPower.class)
                .replace("android.os.SystemClock", RecordingClock.class)
                .replace("android.view.KeyEvent", RecordingKey.class)
                .replace("tv.mooncast.receiver.LogcatLog", MediaKeyReceptionTest.RecordingLog.class)
                .replace("android.media.session.MediaSession", RecordingSession.class)
                .replace("android.media.session.MediaSession$Callback", RecordingCallback.class)
                .replace("android.media.session.PlaybackState", RecordingState.class)
                .replace("android.media.session.PlaybackState$Builder", RecordingBuilder.class);
        final Class<?> type = runtime.loadClass("tv.mooncast.receiver.MusicCardKeys");
        final Class<?> sessionType = runtime.loadClass("android.media.session.MediaSession");
        final Object value;
        final Object callback;
        final Object power;
        boolean playing;

        Rig() throws Exception { this(() -> {}); }
        Rig(Runnable viewerOk) throws Exception { this(viewerOk, true); }

        Rig(Runnable viewerOk, boolean playing) throws Exception {
            this.playing = playing;
            Class<?> contextType = runtime.loadClass("android.content.Context");
            Class<?> handlerType = runtime.loadClass("android.os.Handler");
            Object context = contextType.getConstructor().newInstance();
            power = contextType.getField("power").get(context);
            Constructor<?> constructor = type.getDeclaredConstructor(contextType, handlerType,
                    IntConsumer.class, Consumer.class, Runnable.class, BooleanSupplier.class);
            constructor.setAccessible(true);
            Object handler = handlerType.getConstructor().newInstance();
            value = constructor.newInstance(context, handler, (IntConsumer) orders::add,
                    (Consumer<MusicCommand>) commands::add, viewerOk,
                    (BooleanSupplier) () -> this.playing);
            invoke("open");
            callback = sessionType.getField("callback").get(session());
        }
        void invoke(String name) throws Exception {
            Method method = type.getDeclaredMethod(name);
            method.setAccessible(true);
            method.invoke(value);
        }
        void refreshPlayback(boolean playing) throws Exception {
            this.playing = playing;
            invoke("refreshPlayback");
        }
        void callback(String name) throws Exception {
            runtime.loadClass("android.media.session.MediaSession$Callback")
                    .getMethod(name).invoke(callback);
        }
        void awake(boolean awake) throws Exception {
            power.getClass().getField("awake").setBoolean(power, awake);
        }
        void at(long now) throws Exception {
            runtime.loadClass("android.os.SystemClock").getField("now").setLong(null, now);
        }
        boolean button(int action, int code, int repeat) throws Exception {
            return button(action, code, repeat, 1_000);
        }
        boolean button(int action, int code, int repeat, long at) throws Exception {
            Object key = runtime.loadClass("android.view.KeyEvent")
                    .getConstructor(int.class, int.class, int.class, long.class)
                    .newInstance(action, code, repeat, at);
            return button(key);
        }
        boolean button(Object key) throws Exception {
            Class<?> intentType = runtime.loadClass("android.content.Intent");
            Object intent = intentType.getConstructor().newInstance();
            intentType.getField("key").set(intent, key);
            return (boolean) runtime.loadClass("android.media.session.MediaSession$Callback")
                    .getMethod("onMediaButtonEvent", intentType).invoke(callback, intent);
        }
        @SuppressWarnings("unchecked") List<String> events() throws Exception {
            return (List<String>) sessionType.getField("events").get(session());
        }
        long stateActions() throws Exception {
            Object state = state();
            return state.getClass().getField("actions").getLong(state);
        }
        int stateCode() throws Exception {
            Object state = state();
            return state.getClass().getField("code").getInt(state);
        }
        float stateSpeed() throws Exception {
            Object state = state();
            return state.getClass().getField("speed").getFloat(state);
        }
        private Object state() throws Exception {
            return sessionType.getField("state").get(session());
        }
        private Object session() throws Exception {
            return sessionType.getField("latest").get(null);
        }
    }

    public static class RecordingContext {
        public final RecordingPower power = new RecordingPower();
        public RecordingContext getApplicationContext() { return this; }
        public <T> T getSystemService(Class<T> type) { return type.cast(power); }
    }
    public static class RecordingHandler {}
    public static class RecordingPower {
        public boolean awake = true;
        public boolean isInteractive() { return awake; }
    }
    public static class RecordingClock {
        public static long now;
        public static long uptimeMillis() { return now; }
    }
    public static class RecordingIntent {
        public Parcelable key;
        @SuppressWarnings("unchecked")
        public <T extends Parcelable> T getParcelableExtra(String name) { return (T) key; }
    }
    public static class RecordingKey implements Parcelable {
        private final int action;
        private final int code;
        private final int repeat;
        private final long at;
        public RecordingKey(int action, int code, int repeat, long at) {
            this.action = action; this.code = code; this.repeat = repeat; this.at = at;
        }
        public long getEventTime() { return at; }
        public int getAction() { return action; }
        public int getKeyCode() { return code; }
        public int getRepeatCount() { return repeat; }
        public int describeContents() { return 0; }
        public void writeToParcel(Parcel destination, int flags) {}
    }
    public static class RecordingSession {
        public static RecordingSession latest;
        public final List<String> events = new ArrayList<>();
        public RecordingCallback callback;
        public RecordingState state;
        public RecordingSession(RecordingContext context, String name) {
            latest = this;
            events.add("construct");
        }
        public void setCallback(RecordingCallback value, RecordingHandler handler) {
            callback = value;
            events.add("callback");
        }
        public void setPlaybackState(RecordingState value) {
            state = value;
            events.add("state");
        }
        public void setActive(boolean active) { events.add("active:" + active); }
        public void release() { events.add("release"); }
    }
    public static class RecordingCallback {
        public boolean onMediaButtonEvent(RecordingIntent intent) { return false; }
        public void onPlay() {}
        public void onPause() {}
        public void onSkipToNext() {}
        public void onSkipToPrevious() {}
        public void onFastForward() {}
        public void onRewind() {}
    }
    public static class RecordingState {
        public long actions;
        public int code;
        public float speed;
    }
    public static class RecordingBuilder {
        private final RecordingState state = new RecordingState();
        public RecordingBuilder setActions(long value) { state.actions = value; return this; }
        public RecordingBuilder setState(int code, long position, float speed) {
            state.code = code;
            state.speed = speed;
            return this;
        }
        public RecordingState build() { return state; }
    }
}
