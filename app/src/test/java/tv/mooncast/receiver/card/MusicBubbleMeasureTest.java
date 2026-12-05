package tv.mooncast.receiver.card;

import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.field;

import java.lang.reflect.Method;
import org.junit.Test;
import tv.mooncast.receiver.AndroidBoundaries;

/** Exercises the real measurement passes when the times and reserved state change rows. */
public final class MusicBubbleMeasureTest {
    @Test public void oneMeasureSettlesThePaddingBeforeTheWindowChoosesItsHeight()
            throws Exception {
        AndroidBoundaries loader = new AndroidBoundaries(n -> n.equals(MusicCard.class.getName()))
                .replace("android.view.View", RecordedView.class)
                .replace("android.view.ViewGroup$LayoutParams", Params.class)
                .replace("android.view.ViewGroup$MarginLayoutParams", Margins.class)
                .replace("android.widget.ImageView", RecordedImage.class)
                .replace("tv.mooncast.receiver.card.CardProgress", RecordedProgress.class)
                .replace("android.widget.LinearLayout", RecordedLinear.class)
                .replace("android.widget.TextView", RecordedText.class);
        Class<?> type = loader.loadClass(MusicCard.class.getName());
        Object card = AndroidBoundaries.allocate(type);
        Class<?> view = loader.loadClass("android.view.View");
        Object state = loader.loadClass("android.widget.TextView").getConstructor().newInstance();
        Object progress = view.getConstructor().newInstance();
        Object button = view.getConstructor().newInstance();
        Object volume = view.getConstructor().newInstance();
        field(card, "bubbleLayout", MusicBubbleLayout.at(810));
        field(card, "stateView", state);
        field(card, "progressBlock", progress);
        field(card, "round", button);
        field(card, "volumeLine", volume);
        Class<?> linear = loader.loadClass("android.widget.LinearLayout");
        linear.getField("button").set(card, button);
        Method measure = type.getDeclaredMethod("onMeasure", int.class, int.class);
        measure.setAccessible(true);
        for (int visibility : new int[] {0, 8, 0, 8}) {
            view.getField("visibility").setInt(progress, visibility);
            measure.invoke(card, 810, 0);
            int first = view.getField("height").getInt(card);
            int padding = view.getField("top").getInt(card);
            measure.invoke(card, 810, 0);
            assertEquals("no second-frame padding correction", padding,
                    view.getField("top").getInt(card));
            assertEquals("the target window height is final on the first measure", first,
                    view.getField("height").getInt(card));
            assertEquals(visibility == 0 ? 232 : 235, first, 1);
        }
    }

    public static class Params {}
    public static class Margins extends Params { public int topMargin, bottomMargin; }
    public static class RecordedView {
        public int visibility, height = 22, top, bottom;
        public final Margins margins = new Margins();
        public Params getLayoutParams() { return margins; }
        public int getVisibility() { return visibility; }
        public int getMeasuredHeight() { return height; }
        public int getPaddingTop() { return top; }
        public int getPaddingBottom() { return bottom; }
        public int getPaddingLeft() { return 33; }
        public int getPaddingRight() { return 40; }
        public void setPadding(int left, int above, int right, int below) {
            top = above; bottom = below;
        }
    }
    public static class RecordedText extends RecordedView {}
    public static class RecordedImage extends RecordedView {}
    public static class RecordedProgress extends RecordedView {}
    public static class RecordedLinear extends RecordedView {
        public RecordedView button;
        protected void onMeasure(int width, int heightSpec) {
            // A horizontal row's negative top margin participates in its total height.
            height = 210 + button.margins.topMargin + top + bottom;
        }
    }
}
