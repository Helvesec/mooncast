package tv.mooncast.receiver.card;

import static org.junit.Assert.*;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import org.junit.Test;
import tv.mooncast.receiver.AndroidBoundaries;

/** Runs the actual window frame boundary: the same blurred glass and its shadow move together. */
public final class CardBubblePlaceTest {
    @Test public void thePublicPreferenceUsesTheActualMeasuredHeightAndFallsBackWhenItGrows()
            throws Exception {
        AndroidBoundaries loader = new AndroidBoundaries(name ->
                name.equals(CardWindow.class.getName()) || name.equals(CardHolder.class.getName())
                || name.startsWith(CardSizeChange.class.getName())
                || name.startsWith(BubblePlace.class.getName())
                || name.equals(BubbleRegion.class.getName())
                || name.startsWith(CardLife.class.getName()))
                .replace("android.view.View", RecordedView.class)
                .replace("android.widget.FrameLayout", RecordedFrame.class)
                .replace("android.view.Window", RecordedWindow.class)
                .replace("android.content.res.Resources", RecordedResources.class)
                .replace("android.view.WindowManager$LayoutParams", RecordedParams.class)
                .replace(CardShade.class.getName(), RecordedShade.class);
        Class<?> type = loader.loadClass(CardWindow.class.getName());
        Object card = AndroidBoundaries.allocate(type);
        Object holder = AndroidBoundaries.allocate(loader.loadClass(CardHolder.class.getName()));
        Class<?> view = loader.loadClass("android.view.View");
        view.getField("width").setInt(holder, 810);
        view.getField("height").setInt(holder, 292);
        AndroidBoundaries.field(holder, "pinned", -1);
        Class<?> paramsType = loader.loadClass("android.view.WindowManager$LayoutParams");
        Object params = AndroidBoundaries.allocate(paramsType);
        paramsType.getField("width").setInt(params, 810);
        Object window = loader.loadClass("android.view.Window").getConstructor().newInstance();
        window.getClass().getField("params").set(window, params);
        Object shade = loader.loadClass(CardShade.class.getName()).getConstructor().newInstance();
        AndroidBoundaries.field(card, "host", CardLayers.Host.OVER_APPS);
        AndroidBoundaries.field(card, "window", window);
        AndroidBoundaries.field(card, "holder", holder);
        AndroidBoundaries.field(card, "shade", shade);
        AndroidBoundaries.field(card, "cornerLeft", .05f);
        AndroidBoundaries.field(card, "cornerBottom", .12f);
        var life = loader.loadClass(CardLife.class.getName()).getDeclaredConstructor();
        life.setAccessible(true);
        AndroidBoundaries.field(card, "life", life.newInstance());
        Class<?> resources = loader.loadClass("android.content.res.Resources");
        android.util.DisplayMetrics metrics = AndroidBoundaries.allocate(android.util.DisplayMetrics.class);
        metrics.widthPixels = 1920;
        metrics.heightPixels = 1080;
        resources.getField("metrics").set(null, metrics);
        AndroidBoundaries.field(card, "resources", resources.getConstructor().newInstance());
        Class<?> frameType = loader.loadClass(BubblePlace.Frame.class.getName());
        Class<?> motionType = loader.loadClass(BubblePlace.Motion.class.getName());
        Method frame = type.getDeclaredMethod("bubbleFrame", int.class, int.class);
        frame.setAccessible(true);
        Object output = Proxy.newProxyInstance(loader, new Class<?>[] {frameType},
                (proxy, method, arguments) -> { frame.invoke(card, arguments); return null; });
        Object motion = Proxy.newProxyInstance(loader, new Class<?>[] {motionType},
                (proxy, method, arguments) -> {
                    assertNotEquals("a stable top must not start another move", "run", method.getName());
                    return null;
                });
        var constructor = loader.loadClass(BubblePlace.class.getName())
                .getDeclaredConstructor(motionType, frameType);
        constructor.setAccessible(true);
        AndroidBoundaries.field(card, "bubblePlace", constructor.newInstance(motion, output));
        Class<?> regionType = loader.loadClass(BubbleRegion.class.getName());
        var region = regionType.getConstructor(float.class, float.class, float.class, float.class);
        Method prefer = type.getMethod("preferRegion", regionType);
        prefer.invoke(card, region.newInstance(.1f, .1f, .7f, .7f));
        assertEquals(192, paramsType.getField("x").getInt(params));
        assertEquals(680, paramsType.getField("y").getInt(params));
        view.getField("height").setInt(holder, 700);
        Method placed = type.getDeclaredMethod("placed");
        placed.setAccessible(true);
        placed.invoke(card);
        assertEquals(96, paramsType.getField("x").getInt(params));
        assertEquals(130, paramsType.getField("y").getInt(params));
        view.getField("height").setInt(holder, 292);
        placed.invoke(card);
        assertEquals(680, paramsType.getField("y").getInt(params));
        prefer.invoke(card, new Object[] {null});
        assertEquals(130, paramsType.getField("y").getInt(params));
        prefer.invoke(card, region.newInstance(.1f, 0, .7f, .8f));
        Object lifetime = field(card, "life");
        Method laid = lifetime.getClass().getDeclaredMethod("laid");
        laid.setAccessible(true);
        laid.invoke(lifetime);
        Method resize = type.getDeclaredMethod("resizeWindow", int.class, int.class);
        resize.setAccessible(true);
        @SuppressWarnings("unchecked")
        var submissions = (java.util.List<int[]>) window.getClass().getField("submissions").get(window);
        submissions.clear();
        for (int height = 292; height <= 350; height++) resize.invoke(card, 810, height);
        assertFalse(submissions.isEmpty());
        for (int[] position : submissions) {
            assertEquals("size and top are one submission", 0, 1080 - position[3] - position[1]);
        }
    }

    @Test public void eachPositionFrameMovesTheGlassItsBlurAndItsShadowTogether() throws Exception {
        AndroidBoundaries loader = new AndroidBoundaries(name ->
                name.equals(CardWindow.class.getName()) || name.equals(CardHolder.class.getName())
                || name.startsWith(CardSizeChange.class.getName()))
                .replace("android.view.View", RecordedView.class)
                .replace("android.widget.FrameLayout", RecordedFrame.class)
                .replace("android.view.Window", RecordedWindow.class)
                .replace("android.content.res.Resources", RecordedResources.class)
                .replace("android.view.WindowManager$LayoutParams", RecordedParams.class)
                .replace(CardShade.class.getName(), RecordedShade.class);
        Class<?> type = loader.loadClass(CardWindow.class.getName());
        Object card = AndroidBoundaries.allocate(type);
        Object holder = AndroidBoundaries.allocate(loader.loadClass(CardHolder.class.getName()));
        Class<?> view = loader.loadClass("android.view.View");
        view.getField("width").setInt(holder, 810);
        view.getField("height").setInt(holder, 292);
        Class<?> paramsType = loader.loadClass("android.view.WindowManager$LayoutParams");
        Object params = AndroidBoundaries.allocate(paramsType);
        paramsType.getField("width").setInt(params, 810);
        Object shadowParams = AndroidBoundaries.allocate(paramsType);
        Object window = loader.loadClass("android.view.Window").getConstructor().newInstance();
        window.getClass().getField("params").set(window, params);
        Object shade = loader.loadClass(CardShade.class.getName()).getConstructor().newInstance();
        AndroidBoundaries.field(card, "host", CardLayers.Host.OVER_APPS);
        AndroidBoundaries.field(card, "window", window);
        AndroidBoundaries.field(card, "holder", holder);
        AndroidBoundaries.field(card, "shade", shade);
        AndroidBoundaries.field(card, "shadePlace", shadowParams);
        AndroidBoundaries.field(card, "alpha", .75f);
        AndroidBoundaries.field(card, "down", 4);
        AndroidBoundaries.field(card, "bubbleHeight", 292);
        Class<?> resources = loader.loadClass("android.content.res.Resources");
        android.util.DisplayMetrics metrics = AndroidBoundaries.allocate(android.util.DisplayMetrics.class);
        metrics.widthPixels = 1920;
        metrics.heightPixels = 1080;
        resources.getField("metrics").set(null, metrics);
        AndroidBoundaries.field(card, "resources", resources.getConstructor().newInstance());
        Method frame = type.getDeclaredMethod("bubbleFrame", int.class, int.class);
        frame.setAccessible(true);
        for (int[] position : new int[][] {{96, 130}, {200, 400}, {384, 626}}) {
            frame.invoke(card, position[0], position[1]);
            assertSame(window, field(card, "window"));
            assertEquals(position[0], paramsType.getField("x").getInt(params));
            assertEquals(1080 - position[1] - 292 - 4, paramsType.getField("y").getInt(params));
            assertEquals(.75f, paramsType.getField("alpha").getFloat(params), 0);
            assertEquals(position[0] - 20, paramsType.getField("x").getInt(shadowParams));
            assertEquals(1080 - position[1] - 292 - 30,
                    paramsType.getField("y").getInt(shadowParams));
            assertEquals(850, paramsType.getField("width").getInt(shadowParams));
            assertEquals(342, paramsType.getField("height").getInt(shadowParams));
            assertEquals(4, shade.getClass().getField("below").getFloat(shade), 0);
        }
    }

    @Test public void actualMeasuredBoundsAreRecheckedBeforeShowingAndAfterResizing()
            throws Exception {
        String show = CardSource.body("CardWindow", "private void layShade(");
        assertTrue(show.indexOf("placeBubble(width, holder.getMeasuredHeight());")
                > show.indexOf("holder.measure("));
        assertTrue(show.indexOf("placeBubble(width, holder.getMeasuredHeight());")
                < show.indexOf("windows.addView("));
        assertTrue(CardSource.body("CardWindow", "private void placed(").contains(
                "placeBubble(holder.getWidth(), holder.getHeight())"));
        assertTrue(CardSource.body("CardWindow", "private void resizeWindow(").contains(
                "placeBubble(width, height >= 0 ? height : holder.height())"));
        assertTrue(CardSource.body("CardWindow", "public void close(").contains(
                "if (bubblePlace != null) bubblePlace.close();"));
        assertTrue(CardSource.body("CardWindow", "private CardWindow(").contains(
                "bubblePlace = host == CardLayers.Host.OVER_APPS"));
        String frame = CardSource.body("CardWindow", "private void bubbleFrame(");
        assertFalse(frame.contains("surface."));
        assertFalse(frame.contains("dialog."));
    }

    private static Object field(Object target, String name) throws Exception {
        var field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }
    public static class RecordedView {
        public int width, height;
        public final int getWidth() { return width; }
        public final int getHeight() { return height; }
    }
    public static class RecordedFrame extends RecordedView { }
    public static class RecordedParams extends android.view.ViewGroup.LayoutParams {
        public int x, y;
        public float alpha;
        public RecordedParams() { super(0, 0); }
    }
    public static class RecordedWindow {
        public RecordedParams params;
        public java.util.List<int[]> submissions = new java.util.ArrayList<>();
        public RecordedParams getAttributes() { return params; }
        public void setAttributes(RecordedParams value) {
            assertSame(params, value);
            submissions.add(new int[] {value.x, value.y, value.width, value.height});
        }
    }
    public static class RecordedResources {
        public static android.util.DisplayMetrics metrics;
        public android.util.DisplayMetrics getDisplayMetrics() { return metrics; }
    }
    public static class RecordedShade extends RecordedView {
        public float below;
        public int[] room() { return new int[] {20, 20, 20, 30}; }
        public void setMove(float alpha, float below) { this.below = below; }
        public void setBox(int left, int top, int right, int bottom) { }
    }
}
