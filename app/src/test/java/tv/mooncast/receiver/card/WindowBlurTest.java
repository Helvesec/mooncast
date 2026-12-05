package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.WindowManager;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.Test;

/**
 * Whether Android blurs behind windows is asked by its names (see {@link WindowBlur}): a name
 * that is wrong would blur nothing, without a word. They are looked up in the Android the app
 * is built against, and asked nowhere else.
 */
public class WindowBlurTest {
    @Test public void theNamesAreThoseOfAndroid() throws Exception {
        Method enabled = WindowManager.class.getMethod("isCrossWindowBlurEnabled");
        assertEquals(boolean.class, enabled.getReturnType());
        for (String listener : new String[] {"addCrossWindowBlurEnabledListener",
                "removeCrossWindowBlurEnabledListener"}) {
            assertEquals(void.class,
                    WindowManager.class.getMethod(listener, Consumer.class).getReturnType());
        }
    }

    /** WindowBlur asks for them by those very names. */
    @Test public void theNamesAskedAreThoseLookedUp() throws Exception {
        String asks = new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/card/WindowBlur.java").toPath()),
                StandardCharsets.UTF_8);
        for (String name : new String[] {"isCrossWindowBlurEnabled",
                "addCrossWindowBlurEnabledListener", "removeCrossWindowBlurEnabledListener"}) {
            assertTrue(name, asks.contains("\"" + name + "\""));
        }
    }

    /**
     * Below Android 12 nothing is asked: the unit tests run as an Android of no version, and
     * a window manager that would answer anything is never asked.
     */
    @Test public void belowAndroid12NothingBlurs() {
        List<String> asked = new ArrayList<>();
        WindowManager windows = (WindowManager) Proxy.newProxyInstance(
                WindowManager.class.getClassLoader(), new Class<?>[] {WindowManager.class},
                (proxy, method, arguments) -> {
                    asked.add(method.getName());
                    return method.getReturnType() == boolean.class ? Boolean.TRUE : null;
                });
        assertFalse(WindowBlur.enabled(windows));
        assertFalse(WindowBlur.follow(windows, enabled -> { }));
        WindowBlur.unfollow(windows, enabled -> { });
        assertTrue(asked.toString(), asked.isEmpty());
    }

    /**
     * Older cards retain their existing named boundary. Music's direct calls are confined
     * to its locally guarded API 31 adapter, tested by MusicWindowBlurApi31Test.
     */
    @Test public void noOtherClassAsksAndroidForItsBlurByName() throws IOException {
        List<String> askers = new ArrayList<>();
        try (Stream<Path> files = Files.walk(new File("src/main/java").toPath())) {
            files.filter(file -> file.toString().endsWith(".java")).forEach(file -> {
                if (file.getFileName().toString().contains("OpenPhairPlay")) return;
                if (file.getFileName().toString().equals("WindowBlur.java")) return;
                if (file.getFileName().toString().equals("MusicWindowBlurApi31.java")) return;
                // What the comments say of Android is no call.
                String source = read(file).replaceAll("(?s)/\\*.*?\\*/", "")
                        .replaceAll("//[^\\n]*", "");
                if (source.contains("CrossWindowBlur") || source.contains("setBackgroundBlurRadius")
                        || source.contains("setBlurBehindRadius")) {
                    askers.add(file.getFileName().toString());
                }
            });
        }
        assertTrue(askers.toString(), askers.isEmpty());
    }

    private static String read(Path file) {
        try {
            return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        } catch (IOException unread) {
            throw new IllegalStateException(unread);
        }
    }
}
