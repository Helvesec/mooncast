package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertArrayEquals;

import java.io.File;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;
import tv.mooncast.receiver.card.MusicScreenDrawing.Box;

/** Source alpha survives the tint in the same raster path used by packaged icons. */
public final class AwtMusicGlyphTest {
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";
    private static final Box BOX = new Box(0, 0, 240, 188.5f);

    @Test public void aTransparentFillLeavesTheTriangleEmptyAndTheFrameVisible() throws Exception {
        Element vector = airplay();
        attribute(path(vector, 1), "fillColor", "#00FFFFFF");
        try (AwtMusicPen pen = new AwtMusicPen(240, 190)) {
            pen.glyph(vector, BOX, 0xffffffff);
            assertEquals("transparent triangle", 0, pen.pixel(120, 160));
            assertEquals("independent opaque frame", 0xffffffff, pen.pixel(120, 7));
        }
    }

    @Test public void aTransparentStrokeLeavesTheFrameEmptyAndTheTriangleTinted() throws Exception {
        Element vector = airplay();
        attribute(path(vector, 0), "strokeColor", "#00FFFFFF");
        try (AwtMusicPen pen = new AwtMusicPen(240, 190)) {
            pen.glyph(vector, BOX, 0xff2468ac);
            assertEquals("transparent frame", 0, pen.pixel(120, 7));
            assertEquals("source RGB is replaced by the requested tint",
                    0xff2468ac, pen.pixel(120, 160));
        }
    }

    @Test public void colourPathTintAndDrawingAlphaAllMultiply() throws Exception {
        Element vector = airplay();
        attribute(path(vector, 0), "strokeColor", "#400000FF");
        attribute(path(vector, 0), "strokeAlpha", "0.5");
        attribute(path(vector, 1), "fillColor", "#800000FF");
        attribute(path(vector, 1), "fillAlpha", "0.5");
        try (AwtMusicPen pen = new AwtMusicPen(240, 190)) {
            pen.pushAlpha(.5f);
            pen.glyph(vector, BOX, 0x80ffffff);
            pen.popAlpha();
            assertEquals("64 × .5 × 128/255 × .5", 8, pen.pixel(120, 7) >>> 24);
            assertEquals("128 × .5 × 128/255 × .5", 16, pen.pixel(120, 160) >>> 24);
        }
    }

    @Test public void compactCurvesHaveTheSamePixelsAsTheirExplicitControlPoints()
            throws Exception {
        samePixels("M10 40c0-20 20-20 30 0s20 20 30 0 20-20 30 0z",
                "M10 40C10 20 30 20 40 40C50 60 60 60 70 40C80 20 90 20 100 40z");
        samePixels("M10 20l30 0L40 60s20 10 30 0l0 30s10 10 20 0zM120 20S150 0 170 20z",
                "M10 20L40 20L40 60C40 60 60 70 70 60L70 90"
                        + "C70 90 80 100 90 90zM120 20C120 20 150 0 170 20z");
    }

    private static void samePixels(String compact, String explicit) throws Exception {
        Element vector = airplay();
        while (vector.hasChildNodes()) vector.removeChild(vector.getFirstChild());
        Element path = vector.getOwnerDocument().createElement("path");
        attribute(path, "fillColor", "#FA093E");
        vector.appendChild(path);
        try (AwtMusicPen a = new AwtMusicPen(240, 190);
                AwtMusicPen b = new AwtMusicPen(240, 190)) {
            attribute(path, "pathData", compact);
            a.glyph(vector, BOX, 0xfffa093e);
            attribute(path, "pathData", explicit);
            b.glyph(vector, BOX, 0xfffa093e);
            assertArrayEquals(a.snapshot().pixels(), b.snapshot().pixels());
        }
    }

    private static Element airplay() throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        return factory.newDocumentBuilder().parse(new File(
                "src/main/res/drawable/music_airplay.xml")).getDocumentElement();
    }

    private static Element path(Element vector, int index) {
        return (Element) vector.getElementsByTagName("path").item(index);
    }

    private static void attribute(Element path, String name, String value) {
        path.setAttributeNS(ANDROID, "android:" + name, value);
    }
}
