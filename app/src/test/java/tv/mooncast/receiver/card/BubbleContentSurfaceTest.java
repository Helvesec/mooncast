package tv.mooncast.receiver.card;

import static org.junit.Assert.*;

import java.lang.reflect.Method;
import org.junit.Test;
import tv.mooncast.receiver.AndroidBoundaries;
import tv.mooncast.receiver.HomeContentSurfaceTest;

/** The bubble adapter waits for the submitted transparent image and the final size. */
public final class BubbleContentSurfaceTest {
    @Test public void androidNeverReceivesNewWordsInsideTheOldOpaqueGlass() throws Exception {
        AndroidBoundaries loader = new AndroidBoundaries(n ->
                n.startsWith(BubbleContentChange.class.getName()))
                .replace("android.view.View", HomeContentSurfaceTest.RecordedView.class)
                .replace(CardWindow.class.getName(), HomeContentSurfaceTest.Window.class)
                .replace("android.view.ViewTreeObserver", HomeContentSurfaceTest.Observer.class)
                .replace("android.animation.Animator", HomeContentSurfaceTest.Animation.class)
                .replace(CardMotion.class.getName(), HomeContentSurfaceTest.Motion.class);
        Class<?> viewType = loader.loadClass("android.view.View");
        Object view = viewType.getConstructor().newInstance();
        Class<?> window = loader.loadClass(CardWindow.class.getName());
        Class<?> type = loader.loadClass(BubbleContentChange.class.getName());
        Object change = type.getConstructor(viewType, window)
                .newInstance(view, window.getConstructor().newInstance());
        int[] paints = {0};
        type.getMethod("accept", Runnable.class).invoke(change, (Runnable) () -> paints[0]++);
        Class<?> motion = loader.loadClass(CardMotion.class.getName());
        ((Runnable) motion.getField("gone").get(null)).run();
        assertEquals(0f, viewType.getField("alpha").getFloat(view), 0);
        assertEquals(0, paints[0]);
        Object observer = viewType.getField("observer").get(view);
        Method submit = observer.getClass().getMethod("submit");
        submit.invoke(observer);
        viewType.getMethod("main").invoke(view);
        assertEquals(1, paints[0]);
        assertEquals(0, motion.getField("entries").getInt(null));
        window.getMethod("resized").invoke(null);
        assertEquals(0, motion.getField("entries").getInt(null));
        submit.invoke(observer);
        viewType.getMethod("main").invoke(view);
        assertEquals(1, motion.getField("entries").getInt(null));
        assertEquals("only the glass changes geometry", 0,
                viewType.getField("translations").getInt(view));
    }
}
