package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.WindowManager;
import java.lang.reflect.Constructor;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.Test;
import tv.mooncast.receiver.AndroidBoundaries;

/** The real adapter runs with recording framework methods; this is not a compositor test. */
public final class MusicWindowBlurApi31Test {
    @Test public void everyDirectCallIsGuardedOnAndroid11EvenForALaterCallback() throws Exception {
        Rig rig = new Rig(30);
        assertFalse(rig.adapter.enabled());
        rig.adapter.radius(45);
        rig.adapter.follow(value -> { });
        rig.adapter.unfollow(value -> { });
        assertTrue(rig.calls.isEmpty());
        assertEquals(0, rig.window.getClass().getField("radiusCalls").getInt(rig.window));
    }

    @Test public void android12UsesTheWindowAndManagerApisWithTheSameListener() throws Exception {
        Rig rig = new Rig(31);
        assertTrue(rig.adapter.enabled());
        Consumer<Boolean> listener = value -> { };
        rig.adapter.radius(45);
        rig.adapter.follow(listener);
        rig.adapter.unfollow(listener);
        assertEquals(List.of("isCrossWindowBlurEnabled", "addCrossWindowBlurEnabledListener",
                "removeCrossWindowBlurEnabledListener"), rig.calls);
        assertEquals(List.of(listener, listener), rig.listeners);
        assertEquals(45, rig.window.getClass().getField("radius").getInt(rig.window));
        rig.adapter.radius(0);
        assertEquals(0, rig.window.getClass().getField("radius").getInt(rig.window));
    }

    private static final class Rig {
        final List<String> calls = new ArrayList<>();
        final List<Object> listeners = new ArrayList<>();
        final Object window;
        final MusicWindowBlur.Platform adapter;
        Rig(int sdk) throws Exception {
            AndroidBoundaries runtime = new AndroidBoundaries(name ->
                    name.equals("tv.mooncast.receiver.card.MusicWindowBlurApi31"))
                    .replace("android.os.Build$VERSION", Version.class)
                    .replace("android.view.Window", RecordingWindow.class);
            runtime.loadClass("android.os.Build$VERSION").getField("SDK_INT").setInt(null, sdk);
            Class<?> windowClass = runtime.loadClass("android.view.Window");
            window = windowClass.getConstructor().newInstance();
            WindowManager windows = (WindowManager) Proxy.newProxyInstance(
                    WindowManager.class.getClassLoader(), new Class<?>[] {WindowManager.class},
                    (proxy, method, arguments) -> {
                        calls.add(method.getName());
                        if (arguments != null) listeners.add(arguments[0]);
                        return method.getReturnType() == boolean.class ? true : null;
                    });
            Constructor<?> constructor = runtime.loadClass(
                    "tv.mooncast.receiver.card.MusicWindowBlurApi31").getDeclaredConstructor(
                            windowClass, WindowManager.class);
            constructor.setAccessible(true);
            adapter = (MusicWindowBlur.Platform) constructor.newInstance(window, windows);
        }
    }

    public static class Version { public static int SDK_INT; }
    public static class RecordingWindow {
        public int radius, radiusCalls;
        public void setBackgroundBlurRadius(int pixels) { radius = pixels; radiusCalls++; }
    }
}
