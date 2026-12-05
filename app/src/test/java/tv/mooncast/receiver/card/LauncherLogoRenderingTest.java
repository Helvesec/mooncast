package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** Packaged vector outlines rendered at launcher sizes, without a device or a substitute font. */
public class LauncherLogoRenderingTest {
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";
    private static final int RED = 0xfffa093e;

    @Test public void theOfficialInitialsStayWholeAtSmallAndLargeLauncherSizes() throws Exception {
        for (int[] size : new int[][] {{130, 130}, {512, 512}, {320, 180}, {1280, 720}}) {
            String name = size[0] == size[1] ? "app_icon" : "tv_banner";
            Element vector = read(new File("src/main/res/drawable/" + name + ".xml"));
            AwtMusicPen.Picture picture = render(vector, size[0], size[1], RED);
            int[] bounds = redBounds(picture);
            double factor = size[0] / number(vector, "viewportWidth");
            double expectedWidth = (name.equals("app_icon") ? 99.36 : 280) * factor;
            double expectedHeight = expectedWidth / (2051.0 / 1005);
            assertEquals("left safe margin", (size[0] - expectedWidth) / 2, bounds[0], 2);
            assertEquals("top safe margin", (size[1] - expectedHeight) / 2, bounds[1], 2);
            assertEquals("right safe margin", (size[0] + expectedWidth) / 2, bounds[2] + 1, 2);
            assertEquals("bottom safe margin", (size[1] + expectedHeight) / 2, bounds[3] + 1, 2);
            assertTrue("the hand drawn letters remain visible", bounds[4] > size[0]);
            if (name.equals("app_icon")) {
                for (int y = 0; y < size[1]; y++) for (int x = 0; x < size[0]; x++) {
                    int pixel = picture.pixels()[y * size[0] + x];
                    if ((pixel >>> 8 & 255) > 128) continue;
                    assertTrue("the outline keeps a white rim even under a round crop",
                            Math.hypot(x + .5 - size[0] / 2.0,
                                    y + .5 - size[1] / 2.0) < size[0] / 2.0 - 1);
                }
            }
            capture(name, picture);
        }
    }

    static AwtMusicPen.Picture render(Element vector, int width, int height, int ink)
            throws Exception {
        NodeList gradients = vector.getElementsByTagName("gradient");
        Element diagonal = (Element) gradients.item(0), veil = (Element) gradients.item(1);
        int[] pixels = new int[width * height];
        for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) {
            if (diagonal == null) { pixels[y * width + x] = 0xffffffff; continue; }
            double nx = (x + .5) / width, ny = (y + .5) / height;
            int dark = sample(diagonal, (nx + ny) / 2);
            double distance = Math.hypot(nx - number(veil, "centerX"),
                    ny - number(veil, "centerY")) / number(veil, "gradientRadius");
            pixels[y * width + x] = over(sample(veil, distance), dark);
        }
        try (AwtMusicPen pen = new AwtMusicPen(width, height)) {
            MusicScreenDrawing.Box all = new MusicScreenDrawing.Box(0, 0, width, height);
            pen.image(new AwtMusicPen.Picture(width, height, pixels), all, 0, 1);
            Element outlines = (Element) vector.cloneNode(true);
            NodeList paths = outlines.getElementsByTagName("path");
            for (int i = paths.getLength() - 1; i >= 0; i--) {
                Element path = (Element) paths.item(i);
                if ("#FFFFFF".equals(path.getAttributeNS(ANDROID, "fillColor"))
                        || !path.hasAttributeNS(ANDROID, "fillColor")
                        && !path.hasAttributeNS(ANDROID, "strokeColor")) {
                    path.getParentNode().removeChild(path);
                }
            }
            pen.glyph(outlines, all, ink);
            return pen.snapshot();
        }
    }

    private static int sample(Element gradient, double at) {
        NodeList items = gradient.getElementsByTagName("item");
        Element first = (Element) items.item(0);
        for (int i = 1; i < items.getLength(); i++) {
            Element next = (Element) items.item(i);
            if (at <= number(next, "offset")) {
                double fraction = Math.max(0, (at - number(first, "offset"))
                        / (number(next, "offset") - number(first, "offset")));
                return blend(colour(first), colour(next), fraction);
            }
            first = next;
        }
        return colour(first);
    }

    private static int colour(Element item) {
        return (int) Long.parseLong(item.getAttributeNS(ANDROID, "color").substring(1), 16);
    }

    private static int blend(int first, int next, double fraction) {
        int value = 0;
        for (int shift : new int[] {0, 8, 16, 24}) {
            int a = first >>> shift & 255, b = next >>> shift & 255;
            value |= (int) Math.round(a + (b - a) * fraction) << shift;
        }
        return value;
    }

    private static int over(int front, int back) {
        return blend(back, front | 0xff000000, (front >>> 24) / 255.0);
    }

    private static int[] redBounds(AwtMusicPen.Picture image) {
        int[] bounds = {image.width(), image.height(), -1, -1, 0};
        for (int y = 0; y < image.height(); y++) for (int x = 0; x < image.width(); x++) {
            int pixel = image.pixels()[y * image.width() + x];
            int red = pixel >>> 16 & 255, green = pixel >>> 8 & 255;
            if (red < 180 || green > 25) continue;
            bounds[0] = Math.min(bounds[0], x); bounds[1] = Math.min(bounds[1], y);
            bounds[2] = Math.max(bounds[2], x); bounds[3] = Math.max(bounds[3], y);
            if (pixel == RED) bounds[4]++;
        }
        return bounds;
    }

    private static void capture(String name, AwtMusicPen.Picture picture) throws Exception {
        String output = System.getenv("MOONCAST_LAUNCHER_OUTPUT");
        if (output == null) return;
        String label = (name.equals("app_icon") ? "icon-" : "banner-")
                + picture.width() + "x" + picture.height();
        write(picture, new File(output, label + ".png"));
    }

    private static void write(AwtMusicPen.Picture picture, File output) {
        try (AwtMusicPen pen = new AwtMusicPen(picture.width(), picture.height())) {
            pen.image(picture, new MusicScreenDrawing.Box(0, 0, picture.width(), picture.height()),
                    0, 1);
            pen.write(output);
        }
    }

    private static Element read(File file) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        return factory.newDocumentBuilder().parse(file).getDocumentElement();
    }

    private static double number(Element element, String name) {
        return Double.parseDouble(element.getAttributeNS(ANDROID, name));
    }
}
