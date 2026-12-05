package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** A layout wider than a short line keeps Android's right clip away from its last glyph. */
public final class HomeSentenceViewTest {
    @Test public void theAdvanceBoxGetsRoomWithoutExceedingTheColumnOrTheParent() {
        assertEquals(342, HomeSentenceView.widthWithInkRoom(334, 26.4f, 653, 700));
        assertEquals(653, HomeSentenceView.widthWithInkRoom(650, 26.4f, 653, 700));
        assertEquals(337, HomeSentenceView.widthWithInkRoom(334, 26.4f, 653, 337));
        assertEquals(334, HomeSentenceView.widthWithInkRoom(334, 26.4f, 334, 334));
        assertEquals(1_364, HomeSentenceView.widthWithInkRoom(1_336, 105.6f, 2_612, 2_800));
    }

    @Test public void theAndroidViewRemeasuresTheLayoutWithoutGrowingOnLaterPasses()
            throws Exception {
        AndroidBoundaries runtime = new AndroidBoundaries(
                name -> name.equals(HomeSentenceView.class.getName()))
                .replace("android.widget.TextView", Text.class)
                .replace("android.view.View$MeasureSpec", Specs.class);
        Class<?> type = runtime.loadClass(HomeSentenceView.class.getName());
        Object view = type.getConstructor(android.content.Context.class,
                android.util.AttributeSet.class).newInstance(null, null);
        Class<?> boundary = runtime.loadClass("android.widget.TextView");
        Method measure = type.getDeclaredMethod("onMeasure", int.class, int.class);
        measure.setAccessible(true);
        for (int pass = 0; pass < 4; pass++) {
            boundary.getField("calls").setInt(view, 0);
            measure.invoke(view, Specs.makeMeasureSpec(700, Specs.AT_MOST), 123);
            assertEquals(342, boundary.getField("measured").getInt(view));
            assertEquals("the second measure rebuilds TextView's wider text layout",
                    2, boundary.getField("calls").getInt(view));
            assertEquals(123, boundary.getField("heightSpec").getInt(view));
        }
        measure.invoke(view, Specs.makeMeasureSpec(350, Specs.EXACTLY), 123);
        assertEquals(350, boundary.getField("measured").getInt(view));
        measure.invoke(view, Specs.makeMeasureSpec(337, Specs.AT_MOST), 123);
        assertEquals(337, boundary.getField("measured").getInt(view));
    }

    @Test public void onlyTheHomeSentenceUsesTheInkRoomAndKeepsItsTextAndLineSizes()
            throws Exception {
        NodeList all = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(
                Path.of("src/main/res/layout/home_card.xml").toFile()).getElementsByTagName("*");
        int used = 0;
        for (int i = 0; i < all.getLength(); i++) {
            Element view = (Element) all.item(i);
            if (!view.getAttribute("android:id").equals("@+id/home_sentence")) continue;
            used++;
            assertEquals(HomeSentenceView.class.getName(), view.getTagName());
            assertEquals("wrap_content", view.getAttribute("android:layout_width"));
            assertEquals("@dimen/card_sentence_size", view.getAttribute("android:textSize"));
            assertEquals("@dimen/card_sentence_width", view.getAttribute("android:maxWidth"));
            assertEquals("center", view.getAttribute("android:gravity"));
        }
        assertEquals(1, used);
        String source = new String(Files.readAllBytes(Path.of(
                "src/main/java/tv/mooncast/receiver/HomeCardViews.java")), StandardCharsets.UTF_8);
        assertTrue(source.contains("CardLine.set(sentenceView, resources.getFloat("
                + "R.dimen.card_sentence_line));"));
    }

    public static class Text {
        public int measured, calls, heightSpec;
        public Text(android.content.Context context, android.util.AttributeSet attributes) { }
        protected void onMeasure(int width, int height) {
            calls++;
            heightSpec = height;
            measured = Specs.getMode(width) == Specs.EXACTLY
                    ? Specs.getSize(width) : Math.min(334, Specs.getSize(width));
        }
        public int getMeasuredWidth() { return measured; }
        public float getTextSize() { return 26.4f; }
        public int getMaxWidth() { return 653; }
    }

    public static class Specs {
        public static final int EXACTLY = 0x40000000, AT_MOST = 0x80000000;
        public static int getMode(int spec) { return spec & 0xC0000000; }
        public static int getSize(int spec) { return spec & 0x3FFFFFFF; }
        public static int makeMeasureSpec(int size, int mode) { return size | mode; }
    }
}
