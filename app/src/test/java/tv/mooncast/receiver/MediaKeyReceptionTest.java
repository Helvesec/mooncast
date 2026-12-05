package tv.mooncast.receiver;

import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;
import static tv.mooncast.receiver.AndroidBoundaries.field;

import android.content.ContextWrapper;
import android.view.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.media.HudFocus;
import tv.mooncast.receiver.media.HudRemote;
import tv.mooncast.receiver.media.ViewerCommand;

/** The actual video activity receives Android's two fresh presses on their event clock. */
public final class MediaKeyReceptionTest {
    @Test public void lateVideoKeysAreMeasuredWithoutChangingTheirCommands() throws Exception {
        Rig rig = new Rig();
        rig.deliveredAt(2_400);
        rig.key(KeyEvent.KEYCODE_DPAD_CENTER, 0, 1_000);
        rig.deliveredAt(3_000);
        rig.key(KeyEvent.KEYCODE_DPAD_CENTER, 0, 1_500);
        assertEquals(List.of(ViewerCommand.PLAY_PAUSE, ViewerCommand.PLAY_PAUSE), rig.orders());
        assertEquals(List.of("Key late late_ms=1400 code=23", "Key late late_ms=1500 code=23"),
                rig.logs());
    }

    @Test public void latenessStartsStrictlyAfter150Milliseconds() throws Exception {
        Rig rig = new Rig();
        rig.deliveredAt(1_150);
        rig.key(KeyEvent.KEYCODE_MEDIA_PLAY, 0, 1_000);
        assertTrue(rig.logs().isEmpty());
        rig.deliveredAt(2_151);
        rig.key(KeyEvent.KEYCODE_MEDIA_PAUSE, 0, 2_000);
        assertEquals(List.of("Key late late_ms=151 code=127"), rig.logs());
    }

    @Test public void theVideoIgnoresTheHardwareOkDuplicateButKeepsADeliberateDouble()
            throws Exception {
        for (int key : new int[] {KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE}) {
            Rig rig = new Rig();
            rig.key(key, 0, 1_000);
            rig.key(key, 0, 1_121);
            assertEquals(List.of(ViewerCommand.PLAY_PAUSE), rig.orders());
            assertEquals(List.of("Key duplicate_ok interval_ms=121"), rig.logs());
            rig.key(key, 0, 1_621);
            assertEquals(List.of(ViewerCommand.PLAY_PAUSE, ViewerCommand.PLAY_PAUSE), rig.orders());
        }
    }

    @Test public void theWindowIsStrictAndSharedAcrossAllOkCodes() throws Exception {
        Rig rig = new Rig();
        rig.key(KeyEvent.KEYCODE_DPAD_CENTER, 0, 1_000);
        rig.key(KeyEvent.KEYCODE_ENTER, 0, 1_149);
        rig.key(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0, 1_299);
        assertEquals(List.of(ViewerCommand.PLAY_PAUSE, ViewerCommand.PLAY_PAUSE), rig.orders());
        assertEquals(List.of("Key duplicate_ok interval_ms=149"), rig.logs());
    }

    @Test public void anInitialZeroTimestampIsNotADuplicateAndBackwardTimeStartsAfresh()
            throws Exception {
        Rig rig = new Rig();
        rig.key(KeyEvent.KEYCODE_DPAD_CENTER, 0, 0);
        rig.key(KeyEvent.KEYCODE_ENTER, 0, 500);
        rig.key(KeyEvent.KEYCODE_DPAD_CENTER, 0, 450);
        assertEquals(List.of(ViewerCommand.PLAY_PAUSE, ViewerCommand.PLAY_PAUSE,
                ViewerCommand.PLAY_PAUSE), rig.orders());
        assertTrue(rig.logs().isEmpty());
    }

    @Test public void everyFreshDuplicateExtendsTheSuppressionWindow() throws Exception {
        Rig rig = new Rig();
        for (long at : new long[] {1_000, 1_121, 1_242})
            rig.key(KeyEvent.KEYCODE_DPAD_CENTER, 0, at);
        assertEquals(List.of(ViewerCommand.PLAY_PAUSE), rig.orders());
        assertEquals(List.of("Key duplicate_ok interval_ms=121",
                "Key duplicate_ok interval_ms=121"), rig.logs());
    }

    @Test public void aHeldRepeatDoesNotExtendTheFreshOkWindow() throws Exception {
        Rig rig = new Rig();
        rig.key(KeyEvent.KEYCODE_DPAD_CENTER, 0, 1_000);
        rig.key(KeyEvent.KEYCODE_DPAD_CENTER, 1, 1_400);
        rig.key(KeyEvent.KEYCODE_DPAD_CENTER, 0, 1_500);
        assertEquals(List.of(ViewerCommand.PLAY_PAUSE, ViewerCommand.PLAY_PAUSE), rig.orders());
        assertTrue(rig.logs().isEmpty());
    }

    @Test public void theDuplicateCannotActOnAnOpenChoicePanel() throws Exception {
        Rig rig = new Rig();
        field(rig.overlays, "choice", true);
        rig.key(KeyEvent.KEYCODE_DPAD_CENTER, 0, 1_000);
        rig.key(KeyEvent.KEYCODE_DPAD_CENTER, 0, 1_121);
        assertEquals(1, rig.overlays.getClass().getField("chosen").getInt(rig.overlays));
    }

    static final class Rig {
        final AndroidBoundaries runtime = new AndroidBoundaries(name ->
                name.equals("tv.mooncast.receiver.MediaActivity"))
                .replace("android.app.Activity", RecordingActivity.class)
                .replace("android.view.KeyEvent", RecordingKey.class)
                .replace("android.os.SystemClock", MediaKeyReceptionTest.RecordingClock.class)
                .replace("tv.mooncast.receiver.media.MediaPresenter", RecordingPresenter.class)
                .replace("tv.mooncast.receiver.MediaOverlays", RecordingOverlays.class)
                .replace("tv.mooncast.receiver.LogcatLog", RecordingLog.class);
        final Class<?> type = runtime.loadClass("tv.mooncast.receiver.MediaActivity");
        final Class<?> keys = runtime.loadClass("android.view.KeyEvent");
        final Object activity = allocate(type);
        final Object presenter = runtime.loadClass("tv.mooncast.receiver.media.MediaPresenter")
                .getConstructor().newInstance();
        final Object overlays = runtime.loadClass("tv.mooncast.receiver.MediaOverlays")
                .getConstructor().newInstance();

        Rig() throws Exception {
            field(activity, "attached", true);
            field(activity, "showsVideo", true);
            field(activity, "remote", new HudRemote());
            field(activity, "presenter", presenter);
            field(activity, "overlays", overlays);
        }
        boolean key(int code, int repeats, long eventMs) throws Exception {
            Object event = keys.getConstructor(int.class, long.class).newInstance(repeats, eventMs);
            return (boolean) type.getMethod("onKeyDown", int.class, keys)
                    .invoke(activity, code, event);
        }
        @SuppressWarnings("unchecked") List<ViewerCommand> orders() throws Exception {
            return (List<ViewerCommand>) presenter.getClass().getField("orders").get(presenter);
        }
        void deliveredAt(long nowMs) throws Exception {
            runtime.loadClass("android.os.SystemClock").getField("now").setLong(null, nowMs);
        }
        @SuppressWarnings("unchecked") List<String> logs() throws Exception {
            return (List<String>) runtime.loadClass("tv.mooncast.receiver.LogcatLog")
                    .getField("lines").get(null);
        }
    }

    public static class RecordingActivity extends ContextWrapper {
        public RecordingActivity() { super(null); }
        public boolean onKeyDown(int key, RecordingKey event) { return false; }
    }
    public static final class RecordingKey {
        private final int repeats;
        private final long at;
        public RecordingKey(int repeats, long at) { this.repeats = repeats; this.at = at; }
        public int getRepeatCount() { return repeats; }
        public long getEventTime() { return at; }
    }
    public static final class RecordingPresenter {
        public final List<ViewerCommand> orders = new ArrayList<>();
        public void onViewer(ViewerCommand order) { orders.add(order); }
        public void onViewer(ViewerCommand order, long heldMs) { orders.add(order); }
    }
    public static final class RecordingOverlays {
        public boolean choice;
        public int chosen;
        public boolean choiceKey(HudFocus.Control focus, int code, int repeats) {
            if (choice && repeats == 0) chosen++;
            return choice;
        }
        public boolean choicesOnRow() { return false; }
        public void focus(HudFocus.Control focus) {}
    }
    public static final class RecordingClock {
        public static long now;
        public static long uptimeMillis() { return now; }
    }
    public static final class RecordingLog implements ReceiverLog {
        public static final List<String> lines = new ArrayList<>();
        public void info(String line) { lines.add(line); }
        public void warn(String line, Throwable cause) { lines.add(line); }
    }
}
