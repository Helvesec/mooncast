package tv.mooncast.receiver.card;

import static org.junit.Assert.*;

import java.lang.reflect.Method;
import org.junit.Test;
import tv.mooncast.receiver.AndroidBoundaries;

/** Android may expose a hidden dialog's retained surface before its owner resumes. */
public final class CardHiddenWindowTest {
    @Test public void aHiddenDialogRetainsZeroWindowOpacityBeforeAndroidCanRestoreIt()
            throws Exception {
        AndroidBoundaries runtime = new AndroidBoundaries(n -> n.startsWith(CardWindow.class.getName())
                || n.startsWith(CardLife.class.getName()))
                .replace("android.view.Window", RecordedWindow.class)
                .replace("android.view.WindowManager$LayoutParams", Params.class)
                .replace("tv.mooncast.receiver.card.CardDialog", Dialog.class)
                .replace("tv.mooncast.receiver.card.CardShade", Shade.class)
                .replace("tv.mooncast.receiver.card.CardSizeChange", Resize.class);
        Class<?> type = runtime.loadClass(CardWindow.class.getName());
        Object card = AndroidBoundaries.allocate(type);
        Object window = AndroidBoundaries.allocate(runtime.loadClass("android.view.Window"));
        Object params = AndroidBoundaries.allocate(
                runtime.loadClass("android.view.WindowManager$LayoutParams"));
        params.getClass().getField("alpha").setFloat(params, 1);
        window.getClass().getField("params").set(window, params);
        Object dialog = runtime.loadClass(CardDialog.class.getName()).getConstructor().newInstance();
        Object shade = AndroidBoundaries.allocate(runtime.loadClass(CardShade.class.getName()));
        Object resize = runtime.loadClass(CardSizeChange.class.getName()).getConstructor().newInstance();
        dialog.getClass().getField("window").set(dialog, window);
        AndroidBoundaries.field(card, "window", window);
        AndroidBoundaries.field(card, "dialog", dialog);
        AndroidBoundaries.field(card, "shade", shade);
        AndroidBoundaries.field(card, "sizeChange", resize);
        AndroidBoundaries.field(card, "host", CardLayers.Host.ACTIVITY);
        AndroidBoundaries.field(card, "alpha", 1f);
        Class<?> step = runtime.loadClass(CardLife.Step.class.getName());
        Method take = type.getDeclaredMethod("take", step);
        take.setAccessible(true);
        Object hide = java.util.Arrays.stream(step.getEnumConstants())
                .filter(value -> value.toString().equals("HIDE")).findFirst().orElseThrow();
        take.invoke(card, hide);
        assertEquals(0f, window.getClass().getField("alphaAtHide").getFloat(window), 0);
        assertEquals(1, dialog.getClass().getField("hides").getInt(dialog));
        assertEquals(0f, shade.getClass().getField("alpha").getFloat(shade), 0);
    }

    public static class Params extends android.view.ViewGroup.LayoutParams {
        public float alpha; public int y;
        public Params() { super(0, 0); }
    }
    public static class RecordedWindow {
        public Params params;
        public float alphaAtHide = -1;
        public Params getAttributes() { return params; }
        public void setAttributes(Params value) { assertSame(params, value); }
    }
    public static class Dialog {
        public RecordedWindow window;
        public int hides;
        public void hide() { hides++; window.alphaAtHide = window.params.alpha; }
    }
    public static class Shade extends android.view.View {
        public Shade() { super(null); }
        public float alpha;
        public void setMove(float alpha, float below) { this.alpha = alpha; }
    }
    public static class Resize { public void cancel(boolean release) {} }
}
