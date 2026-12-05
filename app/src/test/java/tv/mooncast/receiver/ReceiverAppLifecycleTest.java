package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import androidx.media3.common.util.Log;
import java.lang.reflect.Method;
import java.net.ConnectException;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

/** Startup must register the very observer whose focus the service later follows. */
public final class ReceiverAppLifecycleTest {
    @Test public void applicationStartupRegistersItsPlaybackWindowObserver() throws Exception {
        Object app = receiverApp();
        Class<?> type = app.getClass();
        Thread.UncaughtExceptionHandler before = Thread.getDefaultUncaughtExceptionHandler();
        int level = Log.getLogLevel();
        try {
            type.getMethod("onCreate").invoke(app);
            List<?> registered = (List<?>) type.getField("registered").get(app);
            assertEquals("the playback observer is registered once", 1,
                    registered.stream().filter(item -> item.getClass().getSimpleName()
                            .equals("PlaybackWindows")).count());
            Object observer = registered.stream()
                    .filter(item -> item.getClass().getSimpleName().equals("PlaybackWindows"))
                    .findFirst().orElseThrow();
            Method serviceFront = type.getDeclaredMethod("playbackWindows");
            Method observedFront = observer.getClass().getDeclaredMethod("front");
            serviceFront.setAccessible(true);
            observedFront.setAccessible(true);
            assertSame("the service reads the registered observer", serviceFront.invoke(app),
                    observedFront.invoke(observer));
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(before);
            Log.setLogLevel(level);
        }
    }

    @Test public void startupKeepsMedia3ConnectionErrorsOutOfTheJournal() throws Exception {
        Object app = receiverApp();
        Thread.UncaughtExceptionHandler before = Thread.getDefaultUncaughtExceptionHandler();
        int level = Log.getLogLevel();
        List<String> entries = new ArrayList<>();
        Log.setLogger(new Log.Logger() {
            @Override public void d(String tag, String message, Throwable error) {
                entries.add(message);
            }
            @Override public void i(String tag, String message, Throwable error) {
                entries.add(message);
            }
            @Override public void w(String tag, String message, Throwable error) {
                entries.add(message);
            }
            @Override public void e(String tag, String message, Throwable error) {
                entries.add(error == null ? message : message + " " + error.getMessage());
            }
        });
        Log.setLogLevel(Log.LOG_LEVEL_ALL);
        try {
            app.getClass().getMethod("onCreate").invoke(app);
            Log.e("ExoPlayerImplInternal", "Playback error", new ConnectException(
                    "Failed to connect to media.example/192.0.2.11"));
            Log.w("LoadTask", "Could not load a playlist from media.example");
            assertEquals("Media3's unfiltered output bypasses the receiver journal",
                    0, entries.size());
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(before);
            Log.setLogLevel(level);
            Log.setLogger(Log.Logger.DEFAULT);
        }
    }

    private static Object receiverApp() throws Exception {
        String root = "tv.mooncast.receiver.";
        AndroidBoundaries runtime = new AndroidBoundaries(name -> name.startsWith(root)
                && name.indexOf('.', root.length()) < 0)
                .replace("android.app.Application", AndroidBoundaries.Application.class)
                .replace("android.os.Handler", AndroidBoundaries.Handler.class)
                .replace("android.os.Looper", AndroidBoundaries.Looper.class);
        Class<?> type = runtime.loadClass(root + "ReceiverApp");
        // Keep Android's Context inheritance for bytecode verification, bypassing only
        // the framework constructor that cannot execute on this JVM.
        Object app = AndroidBoundaries.allocate(type);
        var callbacks = type.getField("registered");
        callbacks.setAccessible(true);
        callbacks.set(app, new ArrayList<>());
        for (String[] entry : new String[][] {
                {"front", "AppFront"}, {"playbackWindows", "PlaybackWindows"},
                {"sessionScreens", "SessionFront"}, {"remoteReturn", "RemoteReturn"}}) {
            var constructor = runtime.loadClass(root + entry[1]).getDeclaredConstructor();
            constructor.setAccessible(true);
            AndroidBoundaries.field(app, entry[0], constructor.newInstance());
        }
        return app;
    }
}
