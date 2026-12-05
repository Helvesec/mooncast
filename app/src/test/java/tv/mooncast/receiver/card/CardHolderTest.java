package tv.mooncast.receiver.card;

import static org.junit.Assert.*;

import android.content.Context;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import org.junit.Test;
import tv.mooncast.receiver.AndroidBoundaries;

/** Executes the production Android measurement boundary, including WRAP_CONTENT's old bound. */
public final class CardHolderTest {
    @Test public void newContentIsMeasuredIndependentlyWhileTheWindowKeepsItsPinnedHeight()
            throws Exception {
        AndroidBoundaries loader = new AndroidBoundaries(name -> name.equals(CardHolder.class.getName())
                || name.startsWith(CardSizeChange.class.getName()))
                .replace("android.view.View", RecordedView.class)
                .replace("android.view.View$MeasureSpec", Specs.class)
                .replace("android.widget.FrameLayout", RecordedFrame.class);
        Class<?> type = loader.loadClass(CardHolder.class.getName());
        Constructor<?> constructor = type.getDeclaredConstructor(Context.class, float.class);
        constructor.setAccessible(true);
        Object holder = constructor.newInstance(null, 1.5f);
        Class<?> frame = loader.loadClass("android.widget.FrameLayout");
        Object child = frame.getField("child").get(holder);
        Class<?> view = loader.loadClass("android.view.View");
        Method measure = view.getMethod("measure", int.class, int.class);
        Method measured = view.getMethod("getMeasuredHeight");
        view.getField("wanted").setInt(child, 240);
        measure.invoke(holder, Specs.makeMeasureSpec(600, Specs.EXACTLY),
                Specs.makeMeasureSpec(1080, Specs.AT_MOST));
        assertEquals(360, measured.invoke(holder));
        call(type, holder, "pin", new Class<?>[] {int.class, int.class}, 600, 360);
        view.getField("wanted").setInt(child, 400);
        AndroidBoundaries.field(holder, "wantedWidth", 540);
        assertEquals(600, call(type, holder, "desiredHeight", new Class<?>[0]));
        assertEquals(360, view.getMethod("getMeasuredWidth").invoke(child));
        assertEquals("measuring new words cannot resize the glass", 360, measured.invoke(holder));
        // Android's old available height must not trim the new child while we animate.
        measure.invoke(holder, Specs.makeMeasureSpec(600, Specs.EXACTLY),
                Specs.makeMeasureSpec(360, Specs.AT_MOST));
        assertEquals(400, measured.invoke(child));
        call(type, holder, "pin", new Class<?>[] {int.class, int.class}, 570, 480);
        measure.invoke(holder, Specs.makeMeasureSpec(600, Specs.EXACTLY),
                Specs.makeMeasureSpec(360, Specs.AT_MOST));
        assertEquals(480, measured.invoke(holder));
        AndroidBoundaries.field(holder, "tallest", 540);
        assertEquals("the television's safe area still limits the new content", 540,
                call(type, holder, "desiredHeight", new Class<?>[0]));
        assertEquals(360, measured.invoke(child));
        call(type, holder, "release", new Class<?>[0]);
        measure.invoke(holder, Specs.makeMeasureSpec(600, Specs.EXACTLY),
                Specs.makeMeasureSpec(1080, Specs.AT_MOST));
        assertEquals(540, measured.invoke(holder));
    }

    private static Object call(Class<?> type, Object target, String name, Class<?>[] args,
            Object... values) throws Exception {
        Method method = type.getDeclaredMethod(name, args);
        method.setAccessible(true);
        return method.invoke(target, values);
    }

    public static final class Specs {
        public static final int UNSPECIFIED = 0, EXACTLY = 0x40000000, AT_MOST = 0x80000000;
        public static int getSize(int value) { return value & 0x3fffffff; }
        public static int getMode(int value) { return value & 0xc0000000; }
        public static int makeMeasureSpec(int value, int mode) { return value | mode; }
    }
    public static class RecordedView {
        public int wanted = 240, width = 600, height;
        public final void measure(int w, int h) { onMeasure(w, h); }
        protected void onMeasure(int w, int h) {
            int limit = Specs.getMode(h) == Specs.UNSPECIFIED ? wanted : Specs.getSize(h);
            setMeasuredDimension(Specs.getSize(w), Math.min(wanted, limit));
        }
        public final int getMeasuredHeight() { return height; }
        public final int getMeasuredWidth() { return width; }
        public final int getHeight() { return height; }
        public final int getWidth() { return width; }
        protected final void setMeasuredDimension(int w, int h) { width = w; height = h; }
        public void requestLayout() {}
    }
    public static class RecordedFrame extends RecordedView {
        public final RecordedView child = new RecordedView();
        public RecordedFrame(Context ignored) {}
        public void setClipChildren(boolean ignored) {}
        public RecordedView getChildAt(int ignored) { return child; }
    }
}
