package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.view.KeyEvent;
import java.lang.reflect.Field;
import org.junit.Test;

/** Calls the Android adapter's real key overrides without constructing an Android window. */
public class CardDialogTest {
    @Test public void backReachesOnlyTheCardAndNeverTheActivity() throws Exception {
        Rig rig = new Rig();
        delegated("onKeyDown", () -> rig.dialog.onKeyDown(KeyEvent.KEYCODE_BACK, null));
        delegated("onKeyUp", () -> rig.dialog.onKeyUp(KeyEvent.KEYCODE_BACK, null));
        assertEquals(0, rig.activity.down);
        assertEquals(0, rig.activity.up);
        rig.dialog.onBackPressed();
        assertEquals(1, rig.backs);
    }

    @Test public void otherKeysReachTheActivityAndKeepItsConsumedAnswer() throws Exception {
        Rig rig = new Rig();
        rig.activity.consumes = true;
        assertTrue(rig.dialog.onKeyDown(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, null));
        assertTrue(rig.dialog.onKeyUp(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, null));
        assertEquals(1, rig.activity.down);
        assertEquals(1, rig.activity.up);
        assertEquals(0, rig.backs);
        rig.activity.consumes = false;
        delegated("onKeyDown", () -> rig.dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_LEFT, null));
        delegated("onKeyUp", () -> rig.dialog.onKeyUp(KeyEvent.KEYCODE_DPAD_LEFT, null));
        assertEquals(2, rig.activity.down);
        assertEquals(2, rig.activity.up);
    }

    @Test public void anOverlayWithNoActivityLeavesOtherKeysToTheDialog() throws Exception {
        CardDialog dialog = allocate(CardDialog.class);
        delegated("onKeyDown", () -> dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_LEFT, null));
        delegated("onKeyUp", () -> dialog.onKeyUp(KeyEvent.KEYCODE_DPAD_LEFT, null));
    }

    public static class Screen extends Activity {
        int down;
        int up;
        boolean consumes;
        @Override public boolean onKeyDown(int key, KeyEvent event) { down++; return consumes; }
        @Override public boolean onKeyUp(int key, KeyEvent event) { up++; return consumes; }
    }

    private static final class Rig {
        final CardDialog dialog = allocate(CardDialog.class);
        final Screen activity = allocate(Screen.class);
        int backs;

        Rig() throws Exception {
            set(dialog, "activity", activity);
            set(dialog, "back", (Runnable) () -> backs++);
        }
    }

    /** The SDK stub proves the adapter delegated without a real Android event dispatcher. */
    private static void delegated(String method, Runnable call) {
        RuntimeException stub = assertThrows(RuntimeException.class, call::run);
        assertTrue(stub.getMessage(), stub.getMessage().contains(method));
        assertTrue(stub.getMessage(), stub.getMessage().contains("not mocked"));
    }

    private static void set(Object target, String name, Object value) throws Exception {
        Field field = CardDialog.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static <T> T allocate(Class<T> type) {
        try {
            Class<?> unsafe = Class.forName("sun.misc.Unsafe");
            Field field = unsafe.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            return type.cast(unsafe.getMethod("allocateInstance", Class.class)
                    .invoke(field.get(null), type));
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }
}
