package tv.mooncast.receiver;

import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;
import static tv.mooncast.receiver.AndroidBoundaries.field;

import android.content.ContextWrapper;
import android.view.KeyEvent;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.junit.Test;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.media.HudRemote;
import tv.mooncast.receiver.media.ViewerCommand;

/** The opening press survives the card leaving both its service and the receiving screen. */
public final class CardOpeningKeysTest {
    @Test public void aLiftedCardStillFiltersADuplicateDeliveredToTheService() throws Exception {
        Rig rig = new Rig();
        Object hearing = rig.hearing();
        rig.open();
        assertTrue(rig.hear(hearing, KeyEvent.KEYCODE_ENTER, true, 0, 10_121));
        assertFalse(rig.hear(hearing, KeyEvent.KEYCODE_ENTER, true, 0, 10_500));
        assertEquals(List.of("Key duplicate_ok interval_ms=121"), rig.logs());
    }

    @Test public void aNewHomeScreenKeepsTheOpeningDuplicateBeforeItsViews() throws Exception {
        Rig rig = new Rig();
        Object home = rig.home();
        rig.open();
        assertTrue(rig.dispatch(home, KeyEvent.KEYCODE_ENTER, 10_121));
        assertFalse(rig.dispatch(home, KeyEvent.KEYCODE_ENTER, 10_500));
        assertEquals(List.of("Key duplicate_ok interval_ms=121"), rig.logs());
    }

    @Test public void aClipOpeningLeavesAnExplicitPlayToTheReceivingScreen() throws Exception {
        Rig rig = new Rig();
        Object home = rig.home();
        rig.open(true);
        assertFalse(rig.dispatch(home, KeyEvent.KEYCODE_MEDIA_PLAY, 10_121));
        assertTrue(rig.logs().isEmpty());
    }

    @Test public void theServiceAndHomeShareTheRestOfAnOpeningDuplicate() throws Exception {
        Rig rig = new Rig();
        Object home = rig.home();
        Object hearing = rig.hearing();
        int enter = KeyEvent.KEYCODE_ENTER;
        rig.openLinkedCard(hearing);
        assertTrue(rig.hear(hearing, enter, true, 0, 10_121));
        rig.lift();
        assertTrue(rig.dispatch(home, enter, KeyEvent.ACTION_DOWN, 1, 10_421));
        assertTrue(rig.hear(hearing, enter, false, 0, 10_460));
        assertFalse(rig.dispatch(home, enter, KeyEvent.ACTION_DOWN, 0, 10_621));
        assertFalse(rig.dispatch(home, enter, KeyEvent.ACTION_UP, 0, 10_680));
    }

    @Test public void aLiftedCardKeepsTheDuplicateThroughReleaseAcrossFocus() throws Exception {
        Rig rig = new Rig();
        Object home = rig.home();
        Object hearing = rig.hearing();
        int enter = KeyEvent.KEYCODE_ENTER;
        rig.open();
        assertFalse(rig.hear(hearing, KeyEvent.KEYCODE_DPAD_CENTER, false, 0, 10_060));
        assertTrue(rig.dispatch(home, enter, KeyEvent.ACTION_DOWN, 0, 10_121));
        assertTrue(rig.hear(hearing, enter, true, 1, 10_421));
        assertTrue(rig.hear(hearing, enter, false, 0, 10_470));
        assertFalse(rig.hear(hearing, enter, false, 0, 10_480));
        assertEquals(List.of("Key duplicate_ok interval_ms=121"), rig.logs());
    }

    @Test public void theHomeDialogKeepsTheDuplicateBeforeItsFocusedView() throws Exception {
        Rig rig = new Rig();
        Object dialog = allocate(rig.runtime.loadClass("tv.mooncast.receiver.card.CardDialog"));
        field(dialog, "activity", rig.home());
        rig.open();
        int enter = KeyEvent.KEYCODE_ENTER;
        assertTrue(rig.dispatch(dialog, enter, KeyEvent.ACTION_DOWN, 0, 10_121));
        assertTrue(rig.dispatch(dialog, enter, KeyEvent.ACTION_UP, 0, 10_160));
        assertEquals(0, dialog.getClass().getField("received").getInt(dialog));
        assertTrue(rig.dispatch(dialog, enter, KeyEvent.ACTION_DOWN, 0, 10_271));
        assertTrue(rig.dispatch(dialog, enter, KeyEvent.ACTION_UP, 0, 10_330));
        assertEquals(2, dialog.getClass().getField("received").getInt(dialog));
    }

    @Test public void theVideoKeepsTheOpeningDuplicateAndLetsExplicitPlayThrough() throws Exception {
        Rig rig = new Rig();
        Object video = allocate(rig.runtime.loadClass("tv.mooncast.receiver.MediaActivity"));
        Object presenter = rig.runtime.loadClass("tv.mooncast.receiver.media.MediaPresenter")
                .getConstructor().newInstance();
        field(video, "attached", true);
        field(video, "showsVideo", true);
        field(video, "remote", new HudRemote());
        field(video, "presenter", presenter);
        field(video, "overlays", rig.runtime.loadClass("tv.mooncast.receiver.MediaOverlays")
                .getConstructor().newInstance());
        rig.open();
        int toggle = KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE;
        assertTrue(rig.dispatch(video, toggle, KeyEvent.ACTION_DOWN, 0, 10_121));
        assertEquals(List.of(), presenter.getClass().getField("orders").get(presenter));
        assertTrue(rig.dispatch(video, toggle, KeyEvent.ACTION_UP, 0, 10_140));
        assertTrue(rig.dispatch(video, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.ACTION_DOWN, 0, 10_171));
        assertTrue(rig.dispatch(video, toggle, KeyEvent.ACTION_DOWN, 0, 10_271));
        assertEquals(List.of(ViewerCommand.PLAY, ViewerCommand.PLAY_PAUSE),
                presenter.getClass().getField("orders").get(presenter));
        assertEquals(List.of("Key duplicate_ok interval_ms=121"), rig.logs());
    }

    static final class Rig {
        final AndroidBoundaries runtime = new AndroidBoundaries(name ->
                name.equals("tv.mooncast.receiver.MainActivity")
                || name.equals("tv.mooncast.receiver.MediaActivity")
                || name.equals("tv.mooncast.receiver.card.CardDialog")
                || name.startsWith("tv.mooncast.receiver.LaidCardRemote")
                || name.equals("tv.mooncast.receiver.ReceiverService$Observer")
                || name.startsWith("tv.mooncast.receiver.CardRemoteLink")
                || name.startsWith("tv.mooncast.receiver.CardRemoteHearing")
                || name.startsWith("tv.mooncast.receiver.music.CardReach")
                || name.startsWith("tv.mooncast.receiver.music.CardRemote")
                || name.equals("tv.mooncast.receiver.keys.OkPress"))
                .replace("android.app.Activity", RecordingActivity.class)
                .replace("android.app.Dialog", RecordingDialog.class)
                .replace("android.view.KeyEvent", RecordingKey.class)
                .replace("android.os.SystemClock", MediaKeyReceptionTest.RecordingClock.class)
                .replace("tv.mooncast.receiver.media.MediaPresenter",
                        MediaKeyReceptionTest.RecordingPresenter.class)
                .replace("tv.mooncast.receiver.MediaOverlays",
                        MediaKeyReceptionTest.RecordingOverlays.class)
                .replace("tv.mooncast.receiver.LogcatLog", MediaKeyReceptionTest.RecordingLog.class);
        Object link;
        Object card;

        Object noop(Class<?> face) {
            return Proxy.newProxyInstance(runtime, new Class<?>[] {face},
                    (proxy, method, args) -> null);
        }

        void open() throws Exception {
            open(false);
        }

        void open(boolean clip) throws Exception {
            Class<?> type = runtime.loadClass("tv.mooncast.receiver.music.CardRemote");
            Class<?> marks = runtime.loadClass(type.getName() + "$Marks");
            Class<?> later = runtime.loadClass(type.getName() + "$Later");
            Class<?> jumps = runtime.loadClass(type.getName() + "$Jumps");
            Object card = type.getConstructor(marks, later, jumps, long.class)
                    .newInstance(noop(marks), noop(later), noop(jumps), 400L);
            type.getMethod("take").invoke(card);
            type.getMethod("key", int.class, boolean.class, int.class, long.class, boolean.class)
                    .invoke(card, KeyEvent.KEYCODE_DPAD_CENTER, true, 0, 10_000L, clip);
            type.getMethod("stop").invoke(card);
        }

        void openLinkedCard(Object hearing) throws Exception {
            Class<?> type = runtime.loadClass("tv.mooncast.receiver.LaidCardRemote");
            Class<?> marks = runtime.loadClass("tv.mooncast.receiver.music.CardRemote$Marks");
            Class<?> later = runtime.loadClass("tv.mooncast.receiver.music.CardRemote$Later");
            Class<?> orders = runtime.loadClass(type.getName() + "$Orders");
            var constructor = type.getDeclaredConstructor(marks, later, BooleanSupplier.class,
                    orders, ReceiverLog.class, long.class);
            constructor.setAccessible(true);
            card = constructor.newInstance(noop(marks), noop(later), (BooleanSupplier) () -> false,
                    noop(orders), ReceiverLog.NONE, 400L);
            link("laid");
            var take = type.getMethod("take");
            take.setAccessible(true);
            take.invoke(card);
            assertTrue(hear(hearing, KeyEvent.KEYCODE_DPAD_CENTER, true, 0, 10_000));
        }

        void lift() throws Exception {
            link("lifted");
        }

        private void link(String method) throws Exception {
            Class<?> cardType = runtime.loadClass("tv.mooncast.receiver.CardRemoteLink$Card");
            var change = link.getClass().getDeclaredMethod(method, cardType);
            change.setAccessible(true);
            change.invoke(link, card);
        }

        Object hearing() throws Exception {
            Class<?> linkType = runtime.loadClass("tv.mooncast.receiver.CardRemoteLink");
            if (link == null) {
                var linkConstructor = linkType.getDeclaredConstructor();
                linkConstructor.setAccessible(true);
                link = linkConstructor.newInstance();
            }
            Class<?> type = runtime.loadClass("tv.mooncast.receiver.CardRemoteHearing");
            Class<?> later = runtime.loadClass("tv.mooncast.receiver.music.CardRemote$Later");
            var constructor = type.getDeclaredConstructor(String.class, later, linkType);
            constructor.setAccessible(true);
            return constructor.newInstance("tv.mooncast.receiver", noop(later), link);
        }

        boolean hear(Object hearing, int code, boolean down, int repeats, long at) throws Exception {
            var key = hearing.getClass().getDeclaredMethod("key", int.class, boolean.class,
                    int.class, long.class);
            key.setAccessible(true);
            return (boolean) key.invoke(hearing, code, down, repeats, at);
        }

        Object home() throws Exception {
            return allocate(runtime.loadClass("tv.mooncast.receiver.MainActivity"));
        }

        boolean dispatch(Object activity, int code, long at) throws Exception {
            return dispatch(activity, code, KeyEvent.ACTION_DOWN, 0, at);
        }

        boolean dispatch(Object window, int code, int action, int repeats, long at) throws Exception {
            Class<?> key = runtime.loadClass("android.view.KeyEvent");
            Object event = key.getConstructor(int.class, int.class, int.class, long.class)
                    .newInstance(code, action, repeats, at);
            var dispatch = window.getClass().getMethod("dispatchKeyEvent", key);
            dispatch.setAccessible(true);
            return (boolean) dispatch.invoke(window, event);
        }

        @SuppressWarnings("unchecked") List<String> logs() throws Exception {
            return (List<String>) runtime.loadClass("tv.mooncast.receiver.LogcatLog")
                    .getField("lines").get(null);
        }
    }

    public static class RecordingActivity extends ContextWrapper {
        public RecordingActivity() { super(null); }
        public boolean dispatchKeyEvent(RecordingKey event) {
            return event.getAction() == KeyEvent.ACTION_DOWN ? onKeyDown(event.getKeyCode(), event)
                    : onKeyUp(event.getKeyCode(), event);
        }
        public boolean onKeyDown(int code, RecordingKey event) { return false; }
        public boolean onKeyUp(int code, RecordingKey event) { return false; }
    }

    public static class RecordingDialog {
        public int received;
        public RecordingDialog(android.content.Context context, int theme) {}
        public boolean dispatchKeyEvent(RecordingKey event) { received++; return true; }
        public boolean onKeyDown(int code, RecordingKey event) { return false; }
        public boolean onKeyUp(int code, RecordingKey event) { return false; }
        public void onBackPressed() {}
    }

    public static final class RecordingKey {
        private final int code;
        private final int action;
        private final int repeats;
        private final long at;
        public RecordingKey(int code, int action, int repeats, long at) {
            this.code = code;
            this.action = action;
            this.repeats = repeats;
            this.at = at;
        }
        public int getKeyCode() { return code; }
        public int getAction() { return action; }
        public int getRepeatCount() { return repeats; }
        public long getEventTime() { return at; }
    }
}
