package tv.mooncast.receiver;

import static org.junit.Assert.*;

import android.content.res.Resources;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.Queue;
import org.junit.Test;
import tv.mooncast.receiver.card.CardMotion;

/** Production adapter must wait for a submitted frame, not merely another UI callback. */
public final class HomeContentSurfaceTest {
    @Test public void theAndroidAdapterCommitsBothFramesAndOnlyThenRevealsTheNewContent()
            throws Exception {
        AndroidBoundaries loader = new AndroidBoundaries(name ->
                name.startsWith(HomeContentChange.class.getName()))
                .replace("android.view.View", RecordedView.class)
                .replace("tv.mooncast.receiver.card.CardWindow", Window.class)
                .replace("android.view.ViewTreeObserver", Observer.class)
                .replace("android.animation.Animator", Animation.class)
                .replace("tv.mooncast.receiver.card.CardMotion", Motion.class);
        Class<?> viewType = loader.loadClass("android.view.View");
        Object view = viewType.getConstructor().newInstance();
        Class<?> type = loader.loadClass(HomeContentChange.class.getName());
        Constructor<?> constructor = type.getDeclaredConstructor(viewType,
                loader.loadClass("tv.mooncast.receiver.card.CardWindow"));
        constructor.setAccessible(true);
        Object change = constructor.newInstance(view, loader.loadClass(
                "tv.mooncast.receiver.card.CardWindow").getConstructor().newInstance());
        Method replace = type.getDeclaredMethod("replace", Runnable.class, boolean.class);
        replace.setAccessible(true);
        int[] mutations = {0};
        replace.invoke(change, (Runnable) () -> mutations[0]++, true);
        assertEquals(0, mutations[0]);
        Class<?> motion = loader.loadClass("tv.mooncast.receiver.card.CardMotion");
        Runnable gone = (Runnable) motion.getField("gone").get(null);
        gone.run();
        assertEquals(0f, viewType.getField("alpha").getFloat(view), 0);
        assertEquals(0, mutations[0]);
        Object observer = viewType.getField("observer").get(view);
        observer.getClass().getMethod("submit").invoke(observer);
        assertEquals("commit callback posts to the main thread", 0, mutations[0]);
        viewType.getMethod("main").invoke(view);
        assertEquals(1, mutations[0]);
        assertEquals(0, motion.getField("entries").getInt(null));
        Class<?> window = loader.loadClass("tv.mooncast.receiver.card.CardWindow");
        assertEquals("the glass changes height before its words arrive", 0,
                ((Queue<?>) observer.getClass().getField("callbacks").get(observer)).size());
        window.getMethod("resized").invoke(null);
        observer.getClass().getMethod("submit").invoke(observer);
        viewType.getMethod("main").invoke(view);
        assertEquals(1, motion.getField("entries").getInt(null));
        assertEquals(2, viewType.getField("invalidations").getInt(view));
        assertEquals("content never moves while changing", 0,
                viewType.getField("translations").getInt(view));
    }

    public static final class Window {
        public static Runnable ready;
        public void resizeContent(Runnable change, Runnable done) { change.run(); ready = done; }
        public static void resized() { ready.run(); }
        public void stopResizing() {}
    }
    public static final class RecordedView {
        public final Observer observer = new Observer();
        public final Queue<Runnable> tasks = new ArrayDeque<>();
        public float alpha = 1;
        public int invalidations, translations;
        public Resources getResources() { return null; }
        public boolean isShown() { return true; }
        public float getAlpha() { return alpha; }
        public void setAlpha(float value) { alpha = value; }
        public void setTranslationY(float ignored) { translations++; }
        public Observer getViewTreeObserver() { return observer; }
        public void invalidate() { invalidations++; }
        public boolean post(Runnable task) { tasks.add(task); return true; }
        public void main() { tasks.remove().run(); }
    }
    public static final class Observer {
        public final Queue<Runnable> callbacks = new ArrayDeque<>();
        public void registerFrameCommitCallback(Runnable task) { callbacks.add(task); }
        public void submit() { callbacks.remove().run(); }
    }
    public static class Animation { public void cancel() {} }
    public static final class Motion {
        public static Runnable gone;
        public static int entries;
        public Motion(Resources ignored) {}
        public Animation leave(CardMotion.Moved moved, float from, Runnable done) {
            moved.frame(from, 4);
            gone = () -> { moved.frame(0, 4); done.run(); };
            return new Animation();
        }
        public Animation enter(CardMotion.Moved moved, float from) {
            entries++;
            moved.frame(from, 4);
            return new Animation();
        }
    }
}
