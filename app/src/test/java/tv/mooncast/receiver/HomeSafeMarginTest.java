package tv.mooncast.receiver;

import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;
import static tv.mooncast.receiver.AndroidBoundaries.field;

import android.content.res.Resources;
import android.util.DisplayMetrics;
import java.lang.reflect.Method;
import org.junit.Test;
import tv.mooncast.receiver.card.CardFit;
import tv.mooncast.receiver.card.CardLayers;

/** Large text scrolls inside a card that keeps its safe lower edge. */
public final class HomeSafeMarginTest {
    @Test public void theActualHomeWindowReservesTheBottomEvenWithDoubleSizeText() throws Exception {
        AndroidBoundaries runtime = new AndroidBoundaries(
                name -> name.equals(HomeCardViews.class.getName()))
                .replace("tv.mooncast.receiver.card.CardWindow", Window.class);
        Class<?> type = runtime.loadClass(HomeCardViews.class.getName());
        Object views = allocate(type);
        Object window = allocate(runtime.loadClass("tv.mooncast.receiver.card.CardWindow"));
        Sizes sizes = allocate(Sizes.class);
        DisplayMetrics metrics = new DisplayMetrics();
        field(sizes, "metrics", metrics);
        field(views, "resources", sizes);
        field(views, "window", window);
        field(views, "box", 1_200);
        Method keepClear = type.getDeclaredMethod("keepClear", int.class);
        keepClear.setAccessible(true);
        for (int height : new int[] {720, 1_080, 2_160}) {
            metrics.heightPixels = height;
            metrics.density = height / 540f;
            metrics.scaledDensity = metrics.density * 2;
            for (int requested : new int[] {0, Math.round(height * .15f)}) {
                keepClear.invoke(views, requested);
                int above = window.getClass().getField("above").getInt(window);
                int below = window.getClass().getField("below").getInt(window);
                assertEquals(Math.round(height * .05f), below);
                for (int desired : new int[] {height / 3, height - 32, height * 2}) {
                    int measured = Math.min(desired, CardFit.tallest(height, above, below));
                    int top = (height - measured) / 2 + CardLayers.middleY(height, measured, above);
                    assertTrue("large content scrolls without crossing the safe edge",
                            height - top - measured >= below);
                }
                assertEquals("no text scaling is used to fit", metrics.density * 2,
                        metrics.scaledDensity, 0);
            }
        }
    }

    public static final class Window {
        public int above, below;
        public void placeInMiddle(int width, int above, int below) {
            this.above = above;
            this.below = below;
        }
    }
    public static final class Sizes extends Resources {
        public DisplayMetrics metrics;
        private Sizes() { super(null, null, null); }
        @Override public DisplayMetrics getDisplayMetrics() { return metrics; }
        @Override public int getDimensionPixelSize(int id) {
            if (id != R.dimen.home_gutter) throw new AssertionError(id);
            return Math.round(16 * metrics.density);
        }
    }
}
