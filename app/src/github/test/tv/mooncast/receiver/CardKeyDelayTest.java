package tv.mooncast.receiver;

import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;
import static tv.mooncast.receiver.AndroidBoundaries.field;

import android.content.ContextWrapper;
import android.view.KeyEvent;
import java.lang.reflect.Method;
import java.util.List;
import org.junit.Test;

/** The accessibility service logs only elapsed delay and forwards the original event. */
public final class CardKeyDelayTest {
    @Test public void delayedBubbleKeysRevealNeitherTheirCodeNorDirection() throws Exception {
        Rig rig = new Rig();
        rig.key(KeyEvent.KEYCODE_DPAD_LEFT, 1_000, 2_400);
        rig.key(KeyEvent.KEYCODE_DPAD_RIGHT, 2_000, 3_900);
        assertEquals(List.of("Key late late_ms=1400", "Key late late_ms=1900"), rig.logs());
        assertEquals(2, rig.hearing.getClass().getField("count").getInt(rig.hearing));
        assertEquals(2_000, rig.hearing.getClass().getField("eventMs").getLong(rig.hearing));
    }

    @Test public void noBubbleLineAt150MillisecondsAndNoneWhenTheServiceIsInactive()
            throws Exception {
        Rig rig = new Rig();
        rig.key(KeyEvent.KEYCODE_DPAD_LEFT, 1_000, 1_150);
        assertTrue(rig.logs().isEmpty());
        rig.key(KeyEvent.KEYCODE_DPAD_LEFT, 2_000, 2_151);
        assertEquals(List.of("Key late late_ms=151"), rig.logs());
        field(rig.service, "hearing", null);
        rig.key(KeyEvent.KEYCODE_DPAD_RIGHT, 3_000, 4_900);
        assertEquals(List.of("Key late late_ms=151"), rig.logs());
    }

    private static final class Rig {
        final AndroidBoundaries runtime = new AndroidBoundaries(name ->
                name.equals("tv.mooncast.receiver.CardRemoteService")
                || name.equals("tv.mooncast.receiver.CardRemoteLink")
                || name.startsWith("tv.mooncast.receiver.CardRemoteLink$"))
                .replace("android.accessibilityservice.AccessibilityService", RecordingService.class)
                .replace("android.view.KeyEvent", RecordingKey.class)
                .replace("android.os.SystemClock", MediaKeyReceptionTest.RecordingClock.class)
                .replace("tv.mooncast.receiver.CardRemoteHearing", RecordingHearing.class)
                .replace("tv.mooncast.receiver.LogcatLog", MediaKeyReceptionTest.RecordingLog.class);
        final Class<?> type = runtime.loadClass("tv.mooncast.receiver.CardRemoteService");
        final Class<?> keys = runtime.loadClass("android.view.KeyEvent");
        final Object service = allocate(type);
        final Object hearing = runtime.loadClass("tv.mooncast.receiver.CardRemoteHearing")
                .getConstructor().newInstance();
        Rig() throws Exception { field(service, "hearing", hearing); }
        void key(int code, long eventMs, long nowMs) throws Exception {
            runtime.loadClass("android.os.SystemClock").getField("now").setLong(null, nowMs);
            Object key = keys.getConstructor(int.class, long.class).newInstance(code, eventMs);
            Method method = type.getDeclaredMethod("onKeyEvent", keys);
            method.setAccessible(true);
            method.invoke(service, key);
        }
        @SuppressWarnings("unchecked") List<String> logs() throws Exception {
            return (List<String>) runtime.loadClass("tv.mooncast.receiver.LogcatLog")
                    .getField("lines").get(null);
        }
    }
    public static class RecordingService extends ContextWrapper {
        public RecordingService() { super(null); }
    }
    public static final class RecordingKey {
        private final int code;
        private final long at;
        public RecordingKey(int code, long at) { this.code = code; this.at = at; }
        public int getKeyCode() { return code; }
        public int getAction() { return KeyEvent.ACTION_DOWN; }
        public int getRepeatCount() { return 0; }
        public long getEventTime() { return at; }
    }
    public static final class RecordingHearing {
        public int count;
        public long eventMs;
        public boolean key(int code, boolean down, int repeats, long atMs) {
            count++;
            eventMs = atMs;
            return true;
        }
    }
}
