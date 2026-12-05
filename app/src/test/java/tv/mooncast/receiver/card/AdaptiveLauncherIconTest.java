package tv.mooncast.receiver.card;

import static org.junit.Assert.*;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;

/** The launcher's mask clips the white layer, never the official initials. */
public final class AdaptiveLauncherIconTest {
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";
    private static final int RED = 0xfffa093e;

    @Test public void theManifestSelectsAdaptiveLayersWithinTheSupportedApiRange() throws Exception {
        Element icon = read("src/main/res/mipmap-anydpi-v26/app_icon.xml");
        assertEquals("adaptive-icon", icon.getTagName());
        assertEquals("@drawable/app_icon_background", attr((Element) icon
                .getElementsByTagName("background").item(0), "drawable"));
        assertEquals("@drawable/app_icon_foreground", attr((Element) icon
                .getElementsByTagName("foreground").item(0), "drawable"));
        Element app = (Element) read("src/main/AndroidManifest.xml")
                .getElementsByTagName("application").item(0);
        assertEquals("@mipmap/app_icon", attr(app, "icon"));
        assertEquals("@drawable/tv_banner", attr(app, "banner"));
        String gradle = new String(Files.readAllBytes(new File("build.gradle").toPath()),
                StandardCharsets.UTF_8);
        assertTrue("all supported systems resolve the v26 icon", gradle.contains("minSdk 30"));
        assertEquals("notification and action icons remain ordinary vectors", "vector",
                read("src/main/res/drawable/app_icon.xml").getTagName());
    }

    @Test public void theOfficialOutlineFitsInsideTheSixtySixUnitSafeCircle() throws Exception {
        Element front = read("src/main/res/drawable/app_icon_foreground.xml");
        assertEquals(108, number(front, "viewportWidth"), 0);
        assertEquals(108, number(front, "viewportHeight"), 0);
        assertEquals(2, front.getElementsByTagName("path").getLength());
        for (int i = 0; i < 2; i++) {
            Element path = (Element) front.getElementsByTagName("path").item(i);
            assertEquals("#FA093E", attr(path, "fillColor"));
            assertEquals("only the filled official outline", 3, path.getAttributes().getLength());
        }
        Element place = (Element) front.getElementsByTagName("group").item(0);
        double scale = number(place, "scaleX");
        assertEquals(scale, number(place, "scaleY"), 0);
        double width = 2051 * scale, height = 1005 * scale;
        assertEquals((108 - width) / 2, number(place, "translateX"), .000001);
        assertEquals((108 - height) / 2, number(place, "translateY"), .000001);
        assertEquals("empty corners of the outline permit eight percent more ink",
                32 * 1.08, Math.hypot(width / 2, height / 2), .000001);
        // The rectangle's corners are empty. Measure the painted outline, not that box,
        // against Android's guaranteed 66-unit safe circle.
        int side = 2160;
        AwtMusicPen.Picture rendered = LauncherLogoRenderingTest.render(front, side, side, RED);
        double farthest = 0;
        for (int y = 0; y < side; y++) for (int x = 0; x < side; x++) {
            int pixel = rendered.pixels()[y * side + x];
            if ((pixel >>> 8 & 255) > 128) continue;
            farthest = Math.max(farthest, Math.hypot(x + .5 - side / 2.0,
                    y + .5 - side / 2.0) * 108 / side);
        }
        assertTrue("the official outline nearly fills its safe circle", farthest > 32.8);
        assertTrue("every painted edge stays in the safe circle", farthest <= 33);
    }

    @Test public void roundAndSquareMasksKeepBothInitialsOnAWhiteBacking()
            throws Exception {
        Element combined = read("src/main/res/drawable/app_icon_background.xml");
        Element front = read("src/main/res/drawable/app_icon_foreground.xml");
        combined.appendChild(combined.getOwnerDocument().importNode(
                front.getElementsByTagName("group").item(0), true));
        for (int side : new int[] {130, 512}) {
            int layerSide = side * 3 / 2;
            AwtMusicPen.Picture layer = LauncherLogoRenderingTest.render(
                    combined, layerSide, layerSide, RED);
            int originalInk = redPixels(layer);
            for (boolean round : new boolean[] {false, true}) {
                int[] pixels = new int[side * side];
                int offset = (layerSide - side) / 2;
                for (int y = 0; y < side; y++) for (int x = 0; x < side; x++) {
                    if (round && Math.hypot(x + .5 - side / 2.0,
                            y + .5 - side / 2.0) >= side / 2.0) continue;
                    int pixel = layer.pixels()[(y + offset) * layerSide + x + offset];
                    assertEquals("the background fills the mask", 255, pixel >>> 24);
                    assertTrue("the only paints are red and white, including their mixed edges",
                            (pixel >>> 16 & 255) >= 249);
                    if (x == side / 2 && y == 1) assertEquals(0xffffffff, pixel);
                    pixels[y * side + x] = pixel;
                }
                AwtMusicPen.Picture clipped = new AwtMusicPen.Picture(side, side, pixels);
                assertEquals("no official ink clipped", originalInk, redPixels(clipped));
                assertTrue("letters remain legible", originalInk > side);
                String output = System.getenv("MOONCAST_LAUNCHER_OUTPUT");
                if (output != null) try (AwtMusicPen pen = new AwtMusicPen(side, side)) {
                    pen.image(clipped, new MusicScreenDrawing.Box(0, 0, side, side), 0, 1);
                    pen.write(new File(output, "adaptive-" + (round ? "round-" : "square-")
                            + side + ".png"));
                }
            }
        }
    }

    private static int redPixels(AwtMusicPen.Picture picture) {
        int count = 0;
        for (int pixel : picture.pixels()) if (pixel == RED) count++;
        return count;
    }

    private static Element read(String path) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        return factory.newDocumentBuilder().parse(new File(path)).getDocumentElement();
    }

    private static String attr(Element element, String name) {
        return element.getAttributeNS(ANDROID, name);
    }

    private static double number(Element element, String name) {
        return Double.parseDouble(attr(element, name));
    }
}
