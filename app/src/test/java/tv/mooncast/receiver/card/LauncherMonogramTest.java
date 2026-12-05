package tv.mooncast.receiver.card;

import static org.junit.Assert.*;

import java.io.File;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;

/** The initials retain the official curves; only their joins to the other letters are closed. */
public final class LauncherMonogramTest {
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";
    private record Segment(int type, double[] coordinates) {}

    @Test public void everyLauncherUsesTheOfficialMAndCWithoutRedrawingTheirCurves()
            throws Exception {
        List<Segment> word = segments(path(read("mooncast_logo"), 0));
        List<Segment> m = new ArrayList<>(word.subList(0, 738));
        m.add(endpoint(1, word.get(2403)));
        m.addAll(word.subList(2404, 2768));
        List<Segment> c = new ArrayList<>();
        c.add(endpoint(0, word.get(1090)));
        c.addAll(word.subList(1091, 1151));
        c.add(endpoint(1, word.get(1802)));
        c.addAll(word.subList(1803, 2170));
        c.add(new Segment(4, new double[0]));
        for (String name : new String[] {"app_icon", "app_icon_foreground", "tv_banner"}) {
            Element icon = read(name);
            assertSegments(m, segments(named(icon, "official_m")));
            assertSegments(c, segments(named(icon, "official_c")));
            Element letter = (Element) named(icon, "official_c").getParentNode();
            assertEquals("same baseline, only horizontal spacing changes", "-949",
                    letter.getAttributeNS(ANDROID, "translateX"));
            assertEquals(1, letter.getAttributes().getLength());
            assertEquals("#FA093E", named(icon, "official_m")
                    .getAttributeNS(ANDROID, "fillColor"));
            assertEquals("#FA093E", named(icon, "official_c")
                    .getAttributeNS(ANDROID, "fillColor"));
            var all = icon.getElementsByTagName("*");
            for (int i = 0; i < all.getLength(); i++) {
                var attributes = all.item(i).getAttributes();
                for (int j = 0; j < attributes.getLength(); j++) {
                    assertTrue("comfortable margin below aapt2's string limit",
                            attributes.item(j).getNodeValue().length() < 30_000);
                }
            }
        }
    }

    @Test public void whiteGroundAndEmptyMarginsHaveNoShadowOrAdditionalPaint() throws Exception {
        for (String name : new String[] {"app_icon", "app_icon_background", "tv_banner"}) {
            Element vector = read(name);
            assertEquals("#FFFFFF", path(vector, 0).getAttributeNS(ANDROID, "fillColor"));
            assertEquals("no gradient or shadow", 0,
                    vector.getElementsByTagName("gradient").getLength());
        }
        assertEquals("only the two initials in the foreground", 2,
                read("app_icon_foreground").getElementsByTagName("path").getLength());
    }

    private static Segment endpoint(int type, Segment from) {
        double[] p = from.coordinates;
        return new Segment(type, Arrays.copyOfRange(p, p.length - 2, p.length));
    }

    private static void assertSegments(List<Segment> expected, List<Segment> actual) {
        assertEquals(expected.size(), actual.size());
        for (int i = 0; i < expected.size(); i++) {
            assertEquals("curve kind at " + i, expected.get(i).type, actual.get(i).type);
            assertArrayEquals("official curve at " + i, expected.get(i).coordinates,
                    actual.get(i).coordinates, 0);
        }
    }

    private static List<Segment> segments(Element path) throws Exception {
        Method parse = AwtMusicPen.class.getDeclaredMethod("vectorPath", String.class);
        parse.setAccessible(true);
        Object shape = parse.invoke(null, path.getAttributeNS(ANDROID, "pathData"));
        Class<?> shapeType = Class.forName("java.awt.Shape");
        Object iterator = shapeType.getMethod("getPathIterator",
                Class.forName("java.awt.geom.AffineTransform")).invoke(shape, new Object[] {null});
        Class<?> iteratorType = Class.forName("java.awt.geom.PathIterator");
        List<Segment> result = new ArrayList<>();
        while (!(boolean) iteratorType.getMethod("isDone").invoke(iterator)) {
            double[] values = new double[6];
            int type = (int) iteratorType.getMethod("currentSegment", double[].class)
                    .invoke(iterator, values);
            int count = switch (type) { case 0, 1 -> 2; case 2 -> 4; case 3 -> 6; default -> 0; };
            result.add(new Segment(type, Arrays.copyOf(values, count)));
            iteratorType.getMethod("next").invoke(iterator);
        }
        return result;
    }

    private static Element named(Element vector, String name) {
        var paths = vector.getElementsByTagName("path");
        for (int i = 0; i < paths.getLength(); i++) {
            Element path = (Element) paths.item(i);
            if (name.equals(path.getAttributeNS(ANDROID, "name"))) return path;
        }
        throw new AssertionError("Missing initial " + name);
    }

    private static Element path(Element vector, int at) {
        return (Element) vector.getElementsByTagName("path").item(at);
    }

    private static Element read(String name) throws Exception {
        var factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        return factory.newDocumentBuilder().parse(new File("src/main/res/drawable/" + name + ".xml"))
                .getDocumentElement();
    }
}
