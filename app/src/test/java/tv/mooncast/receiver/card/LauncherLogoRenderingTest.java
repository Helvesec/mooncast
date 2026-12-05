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
        Element vector = drawable("app_icon");
        for (int side : new int[] {130, 512}) {
            AwtMusicPen.Picture picture = render(vector, side, side, RED);
            double expectedWidth = 99.36 * side / number(vector, "viewportWidth");
            assertCentredOutline(picture, expectedWidth, expectedWidth * 1005 / 2051);
            for (int y = 0; y < side; y++) for (int x = 0; x < side; x++) {
                int pixel = picture.pixels()[y * side + x];
                if ((pixel >>> 8 & 255) > 128) continue;
                assertTrue("the outline keeps a white rim even under a round crop",
                        Math.hypot(x + .5 - side / 2.0,
                                y + .5 - side / 2.0) < side / 2.0 - 1);
            }
            capture("app_icon", picture);
        }
    }

    @Test public void theFullWordmarkStaysWholeAtSmallAndLargeBannerSizes() throws Exception {
        Element banner = drawable("tv_banner");
        assertEquals("banner must include the complete MoonCast logo", "layer-list", banner.getTagName());
        Element ground = (Element) banner.getElementsByTagName("solid").item(0);
        Element inset = (Element) banner.getElementsByTagName("inset").item(0);
        assertEquals("@drawable/mooncast_logo", inset.getAttributeNS(ANDROID, "drawable"));
        Element wordmark = drawable("mooncast_logo");
        double wordmarkRatio = number(wordmark, "viewportWidth") / number(wordmark, "viewportHeight");
        for (int[] size : new int[][] {{320, 180}, {1280, 720}}) {
            int width = size[0], height = size[1];
            MusicScreenDrawing.Box logoBox = new MusicScreenDrawing.Box(
                    insetPixels(inset, "insetLeft", width), insetPixels(inset, "insetTop", height),
                    width - insetPixels(inset, "insetRight", width),
                    height - insetPixels(inset, "insetBottom", height));
            AwtMusicPen.Picture picture;
            try (AwtMusicPen pen = new AwtMusicPen(width, height)) {
                pen.fill(new MusicScreenDrawing.Box(0, 0, width, height),
                        colour(ground) | 0xff000000, 0);
                pen.glyph(wordmark, logoBox, RED);
                picture = pen.snapshot();
            }
            double expectedWidth = 280.0 * width / 320;
            assertCentredOutline(picture, expectedWidth, expectedWidth / wordmarkRatio);
            assertEquals("white margin above the wordmark", 0xffffffff, picture.pixels()[width / 2]);
            assertEquals("white margin below the wordmark", 0xffffffff,
                    picture.pixels()[(height - 1) * width + width / 2]);
            capture("tv_banner", picture);
        }
    }

    private static void assertCentredOutline(AwtMusicPen.Picture picture,
            double expectedWidth, double expectedHeight) {
        int[] bounds = redBounds(picture);
        assertEquals("left safe margin", (picture.width() - expectedWidth) / 2, bounds[0], 2);
        assertEquals("top safe margin", (picture.height() - expectedHeight) / 2, bounds[1], 2);
        assertEquals("right safe margin", (picture.width() + expectedWidth) / 2, bounds[2] + 1, 2);
        assertEquals("bottom safe margin", (picture.height() + expectedHeight) / 2, bounds[3] + 1, 2);
        assertTrue("the hand drawn letters remain visible", bounds[4] > picture.width());
    }

    private static int insetPixels(Element inset, String edge, int fullSize) {
        String percent = inset.getAttributeNS(ANDROID, edge);
        assertTrue("the wordmark margins scale with the banner", percent.endsWith("%"));
        return (int) (fullSize * Double.parseDouble(percent.substring(0, percent.length() - 1)) / 100);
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

    private static Element drawable(String name) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        return factory.newDocumentBuilder().parse(new File("src/main/res/drawable/" + name + ".xml"))
                .getDocumentElement();
    }

    private static double number(Element element, String name) {
        return Double.parseDouble(element.getAttributeNS(ANDROID, name));
    }
}
