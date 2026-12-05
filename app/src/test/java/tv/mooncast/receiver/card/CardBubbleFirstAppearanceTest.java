package tv.mooncast.receiver.card;

import static org.junit.Assert.*;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.AndroidBoundaries;

/** The first overlay traversal uses its requested place before its ordinary entrance. */
public final class CardBubbleFirstAppearanceTest {
    static final int W = 1920, H = 1080, GLASS_W = 810, GLASS_H = 292;

    static final class Rig {
        final AndroidBoundaries loader = new AndroidBoundaries(name ->
                name.equals(CardWindow.class.getName()) || name.equals(CardHolder.class.getName())
                || name.startsWith(CardSizeChange.class.getName())
                || name.startsWith(BubblePlace.class.getName())
                || name.equals(BubbleRegion.class.getName())
                || name.startsWith(CardLife.class.getName()))
                .replace("android.view.View", CardBubblePlaceTest.RecordedView.class)
                .replace("android.widget.FrameLayout", CardBubblePlaceTest.RecordedFrame.class)
                .replace("android.view.Window", CardBubblePlaceTest.RecordedWindow.class)
                .replace("android.content.res.Resources",
                        CardBubblePlaceTest.RecordedResources.class)
                .replace("android.view.WindowManager$LayoutParams",
                        CardBubblePlaceTest.RecordedParams.class)
                .replace(CardShade.class.getName(), CardBubblePlaceTest.RecordedShade.class);
        final Class<?> type, view, paramsType, regionType, frameType;
        final Object card, holder, params, window;
        final List<Object[]> runs = new ArrayList<>();

        Rig() throws Exception {
            type = loader.loadClass(CardWindow.class.getName());
            card = AndroidBoundaries.allocate(type);
            holder = AndroidBoundaries.allocate(loader.loadClass(CardHolder.class.getName()));
            view = loader.loadClass("android.view.View");
            view.getField("width").setInt(holder, GLASS_W);
            view.getField("height").setInt(holder, 0); // not laid out yet
            AndroidBoundaries.field(holder, "pinned", -1);
            AndroidBoundaries.field(holder, "pinnedWidth", -1);
            AndroidBoundaries.field(holder, "scale", 1f);
            paramsType = loader.loadClass("android.view.WindowManager$LayoutParams");
            params = AndroidBoundaries.allocate(paramsType);
            paramsType.getField("width").setInt(params, GLASS_W);
            window = loader.loadClass("android.view.Window").getConstructor().newInstance();
            window.getClass().getField("params").set(window, params);
            Object shade = loader.loadClass(CardShade.class.getName())
                    .getConstructor().newInstance();
            AndroidBoundaries.field(card, "host", CardLayers.Host.OVER_APPS);
            AndroidBoundaries.field(card, "window", window);
            AndroidBoundaries.field(card, "holder", holder);
            AndroidBoundaries.field(card, "shade", shade);
            var life = loader.loadClass(CardLife.class.getName()).getDeclaredConstructor();
            life.setAccessible(true);
            AndroidBoundaries.field(card, "life", life.newInstance());
            Class<?> resources = loader.loadClass("android.content.res.Resources");
            android.util.DisplayMetrics metrics =
                    AndroidBoundaries.allocate(android.util.DisplayMetrics.class);
            metrics.widthPixels = W;
            metrics.heightPixels = H;
            resources.getField("metrics").set(null, metrics);
            AndroidBoundaries.field(card, "resources", resources.getConstructor().newInstance());
            frameType = loader.loadClass(BubblePlace.Frame.class.getName());
            Class<?> motionType = loader.loadClass(BubblePlace.Motion.class.getName());
            Method frame = type.getDeclaredMethod("bubbleFrame", int.class, int.class);
            frame.setAccessible(true);
            Object output = Proxy.newProxyInstance(loader, new Class<?>[] {frameType},
                    (proxy, method, arguments) -> { frame.invoke(card, arguments); return null; });
            Object motion = Proxy.newProxyInstance(loader, new Class<?>[] {motionType},
                    (proxy, method, arguments) -> {
                        if (method.getName().equals("run")) runs.add(arguments);
                        return null;
                    });
            var constructor = loader.loadClass(BubblePlace.class.getName())
                    .getDeclaredConstructor(motionType, frameType);
            constructor.setAccessible(true);
            AndroidBoundaries.field(card, "bubblePlace", constructor.newInstance(motion, output));
            regionType = loader.loadClass(BubbleRegion.class.getName());
        }

        void call(String name, Class<?>[] types, Object... args) throws Exception {
            Method m = type.getDeclaredMethod(name, types);
            m.setAccessible(true);
            m.invoke(card, args);
        }
        void placeFromCorner() throws Exception {
            call("placeFromCorner", new Class<?>[] {int.class, float.class, float.class},
                    GLASS_W, .05f, .12f);
        }
        void placeBubble(int width, int height) throws Exception {
            call("placeBubble", new Class<?>[] {int.class, int.class}, width, height);
        }
        void laid() throws Exception {
            Object lifetime = field("life");
            Method laid = lifetime.getClass().getDeclaredMethod("laid");
            laid.setAccessible(true);
            laid.invoke(lifetime);
        }
        Object region(float l, float t, float r, float b) throws Exception {
            return regionType.getConstructor(float.class, float.class, float.class, float.class)
                    .newInstance(l, t, r, b);
        }
        void prefer(Object region) throws Exception {
            type.getMethod("preferRegion", regionType).invoke(card, region);
        }
        void layout(int height) throws Exception {
            view.getField("height").setInt(holder, height);
            call("placed", new Class<?>[] {});
        }
        int y() throws Exception { return paramsType.getField("y").getInt(params); }
        int x() throws Exception { return paramsType.getField("x").getInt(params); }
        Object field(String name) throws Exception {
            var f = type.getDeclaredField(name);
            f.setAccessible(true);
            return f.get(card);
        }
        /** Plays the last recorded run as AndroidMotion would, returning {x, bottom} per frame. */
        List<int[]> play(int frames) throws Exception {
            Object[] run = runs.get(runs.size() - 1);
            int fromX = (Integer) run[0], fromY = (Integer) run[1];
            int toX = (Integer) run[2], toY = (Integer) run[3];
            Object out = run[4];
            Method at = frameType.getMethod("at", int.class, int.class);
            at.setAccessible(true);
            List<int[]> seen = new ArrayList<>();
            for (int i = 0; i <= frames; i++) {
                float fraction = i / (float) frames;
                at.invoke(out, BubblePlace.at(fromX, toX, fraction),
                        BubblePlace.at(fromY, toY, fraction));
                seen.add(new int[] {x(), y()});
            }
            return seen;
        }
    }

    /** The hosts attach before show(): layShade measures while the window is still NEW. */
    @Test public void anExistingAreaIsUsedBeforeTheFirstEntryAndLayout() throws Exception {
        for (int height : new int[] {GLASS_H, GLASS_H * 2}) {
            Rig r = new Rig();
            r.placeFromCorner();
            r.prefer(r.region(.05f, .15f, .60f, .85f));
            r.placeBubble(GLASS_W, height); // show -> layShade: measured but not laid out
            assertEquals(96, r.x());
            assertEquals(162, H - r.y() - height);
            r.laid();
            r.layout(height);              // first traversal after the window was shown
            assertTrue("only the normal card entrance may run", r.runs.isEmpty());
            assertEquals(162, H - r.y() - height);
            assertTrue("the entire glass fits", r.y() >= 0);
        }
    }

    @Test public void bothOverlayHostsAttachBeforeShowAndDetachIfShowingFails() throws Exception {
        for (String name : new String[] {"MusicCardWindow", "SoundCardWindow"}) {
            String source = new String(java.nio.file.Files.readAllBytes(new java.io.File(
                    "src/main/java/tv/mooncast/receiver/" + name + ".java").toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
            int placed = source.indexOf("corner.place();");
            int attached = source.indexOf("corner.follow(context);");
            int shown = source.indexOf("if (!window.show()) {");
            int failed = source.indexOf("return null;", shown);
            assertTrue(name, placed >= 0 && attached > placed && shown > attached);
            assertTrue(name, source.substring(shown, failed).contains("corner.stop();"));
        }
    }

    /** A later preference moves from the already visible corner, with both windows together. */
    @Test public void aLaterAreaStillMovesFromTheVisibleCornerAndIsNotRestarted() throws Exception {
        Rig r = new Rig();
        r.placeFromCorner();
        r.placeBubble(GLASS_W, GLASS_H);
        r.laid();
        r.layout(GLASS_H);
        assertEquals(130, r.y());
        r.prefer(r.region(.05f, .15f, .60f, .85f));
        List<int[]> frames = r.play(15);
        assertEquals(130, frames.get(0)[1]);
        assertEquals(626, frames.get(15)[1]);
        for (int[] frame : frames) {
            assertTrue("the glass stays inside the screen", frame[1] >= 0);
            assertTrue("its top stays inside the screen", H - frame[1] - GLASS_H >= 0);
        }
        int runsBefore = r.runs.size();
        r.prefer(r.region(.05f, .15f, .60f, .85f));
        assertEquals(runsBefore, r.runs.size());
        assertEquals(626, r.y());
    }
}
