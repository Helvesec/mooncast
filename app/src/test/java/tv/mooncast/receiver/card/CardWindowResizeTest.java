package tv.mooncast.receiver.card;

import static org.junit.Assert.*;

import java.lang.reflect.Method;
import org.junit.Test;
import tv.mooncast.receiver.AndroidBoundaries;

/** Executes the window adapter: Android receives size and placement in the same transaction. */
public final class CardWindowResizeTest {
    @Test public void tallCardsKeepTheirSafeTopOnEveryResizeFrame() throws Exception {
        Rig rig = new Rig();
        for (float font : new float[] {1, 1.75f, 2}) {
            int from = Math.round(320 * font), to = Math.round(480 * font);
            for (double cadence : new double[] {16, 1000.0 / 60, 20}) {
                for (double ms = 0; ms <= 250; ms += cadence) {
                    int width = CardSizeChange.sizeAt(768, 902, (float) ms / 250);
                    int height = CardSizeChange.sizeAt(from, to, (float) ms / 250);
                    rig.resize(width, height);
                    assertEquals(width, rig.value("width"));
                    assertEquals(height, rig.value("height"));
                    int top = (1080 - height) / 2 + rig.value("y");
                    assertEquals(Math.max(200, (1080 - height) / 2), top);
                }
            }
        }
    }

    @Test public void aNewDesiredWidthDoesNotJumpAheadOfThePinnedWindow() throws Exception {
        Rig rig = new Rig();
        AndroidBoundaries.field(rig.holder, "pinned", 640);
        AndroidBoundaries.field(rig.holder, "pinnedWidth", 768);
        rig.resize(768, 640);
        rig.call("setWidth", new Class<?>[] {int.class}, 902);
        assertEquals(768, rig.value("width"));
        assertEquals(902, field(rig.holder, "wantedWidth"));
        rig.resize(810, 700);
        assertEquals(810, rig.value("width"));
        assertEquals(700, rig.value("height"));
        assertEquals(200, (1080 - 700) / 2 + rig.value("y"));
    }

    private static int field(Object target, String name) throws Exception {
        var field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.getInt(target);
    }

    private static final class Rig {
        final AndroidBoundaries loader = new AndroidBoundaries(name ->
                name.equals(CardWindow.class.getName()) || name.equals(CardHolder.class.getName())
                || name.equals(CardShade.class.getName())
                || name.startsWith(CardSizeChange.class.getName()))
                .replace("android.view.View", RecordedView.class)
                .replace("android.widget.FrameLayout", RecordedFrame.class)
                .replace("android.view.Window", RecordedWindow.class)
                .replace("android.view.WindowManager$LayoutParams", RecordedParams.class);
        final Class<?> type = loader.loadClass(CardWindow.class.getName());
        final Object card = AndroidBoundaries.allocate(type);
        final Object holder = AndroidBoundaries.allocate(loader.loadClass(CardHolder.class.getName()));
        final Object window = loader.loadClass("android.view.Window").getConstructor().newInstance();
        final Object params = AndroidBoundaries.allocate(
                loader.loadClass("android.view.WindowManager$LayoutParams"));
        Rig() throws Exception {
            window.getClass().getField("params").set(window, params);
            Object shade = AndroidBoundaries.allocate(loader.loadClass(CardShade.class.getName()));
            loader.loadClass("android.view.View").getField("height").setInt(shade, 1080);
            AndroidBoundaries.field(card, "host", CardLayers.Host.ACTIVITY);
            AndroidBoundaries.field(card, "window", window);
            AndroidBoundaries.field(card, "holder", holder);
            AndroidBoundaries.field(card, "shade", shade);
            AndroidBoundaries.field(card, "roomAbove", 200);
            AndroidBoundaries.field(holder, "scale", 1f);
        }
        void resize(int width, int height) throws Exception {
            call("resizeWindow", new Class<?>[] {int.class, int.class}, width, height);
        }
        void call(String name, Class<?>[] args, Object... values) throws Exception {
            Method method = type.getDeclaredMethod(name, args);
            method.setAccessible(true);
            method.invoke(card, values);
        }
        int value(String name) throws Exception { return params.getClass().getField(name).getInt(params); }
    }

    public static class RecordedView { public int height; public final int getHeight() { return height; } }
    public static class RecordedFrame extends RecordedView {}
    public static class RecordedParams extends android.view.ViewGroup.LayoutParams {
        public int x, y;
        public RecordedParams() { super(0, 0); }
    }
    public static class RecordedWindow {
        public RecordedParams params;
        public RecordedParams getAttributes() { return params; }
        public void setAttributes(RecordedParams value) { assertSame(params, value); }
    }
}
