package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** Geometry rendered from the packaged vector; native tint and scaling remain device checks. */
public final class QuestionDrawingTest {
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";
    private static final int SCALE = 8;

    @Test public void theUnknownCoverDrawsACurvedHookAboveASeparateCenteredDot() throws Exception {
        Raster image = drawQuestion();
        List<Bounds> parts = components(image);
        assertEquals("a question has a hook and a detached dot", 2, parts.size());
        parts.sort((left, right) -> Integer.compare(left.top, right.top));
        Bounds hook = parts.get(0);
        Bounds dot = parts.get(1);
        assertTrue("the top curls widely", hook.right - hook.left > 8 * SCALE);
        assertTrue("the hook is taller than it is wide", hook.bottom - hook.top
                > hook.right - hook.left);
        assertTrue("the dot is round", Math.abs((dot.right - dot.left)
                - (dot.bottom - dot.top)) <= 2);
        assertTrue("the dot is centered", Math.abs(dot.left + dot.right - 24 * SCALE) <= 2);
        assertTrue("the dot is below the hook with clear space", dot.top - hook.bottom
                > 2 * SCALE);
        assertTrue("left side of the curl", inkNear(image, 7.5, 7));
        assertTrue("top of the curl", inkNear(image, 12, 3));
        assertTrue("right side of the curl", inkNear(image, 16.5, 7));
        assertTrue("the hook returns to the center", inkNear(image, 12, 15));
        assertTrue("the dot sits under the hook", inkNear(image, 12, 20));
    }

    private static Raster drawQuestion() throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        Element vector = factory.newDocumentBuilder().parse(new File(
                "src/main/res/drawable/card_question.xml")).getDocumentElement();
        int width = Math.round(Float.parseFloat(attribute(vector, "viewportWidth")) * SCALE);
        int height = Math.round(Float.parseFloat(attribute(vector, "viewportHeight")) * SCALE);
        // Java2D is present on the test JVM, but deliberately absent from Android's API.
        Class<?> bitmap = Class.forName("java.awt.image.BufferedImage");
        Class<?> graphics = Class.forName("java.awt.Graphics2D");
        Class<?> color = Class.forName("java.awt.Color");
        Class<?> stroke = Class.forName("java.awt.Stroke");
        Class<?> basicStroke = Class.forName("java.awt.BasicStroke");
        Class<?> shape = Class.forName("java.awt.Shape");
        Object image = bitmap.getConstructor(int.class, int.class, int.class)
                .newInstance(width, height, 2); // TYPE_INT_ARGB
        Object canvas = bitmap.getMethod("createGraphics").invoke(image);
        try {
            graphics.getMethod("scale", double.class, double.class)
                    .invoke(canvas, (double) SCALE, (double) SCALE);
            graphics.getMethod("setColor", color).invoke(canvas, color.getField("WHITE").get(null));
            NodeList paths = vector.getElementsByTagName("path");
            for (int index = 0; index < paths.getLength(); index++) {
                Element path = (Element) paths.item(index);
                assertEquals("round", attribute(path, "strokeLineCap"));
                assertEquals("round", attribute(path, "strokeLineJoin"));
                Object brush = basicStroke.getConstructor(float.class, int.class, int.class)
                        .newInstance(Float.parseFloat(attribute(path, "strokeWidth")), 1, 1);
                graphics.getMethod("setStroke", stroke).invoke(canvas, brush);
                graphics.getMethod("draw", shape).invoke(canvas, path(attribute(path, "pathData")));
            }
        } finally {
            graphics.getMethod("dispose").invoke(canvas);
        }
        int[] pixels = (int[]) bitmap.getMethod("getRGB", int.class, int.class, int.class,
                int.class, int[].class, int.class, int.class)
                .invoke(image, 0, 0, width, height, null, 0, width);
        return new Raster(width, height, pixels);
    }

    /** The vector uses absolute moves, lines and cubic curves; reject unsupported grammar. */
    private static Object path(String data) throws Exception {
        Matcher tokens = Pattern.compile("[A-Za-z]|[-+]?(?:\\d*\\.)?\\d+(?:[eE][-+]?\\d+)?")
                .matcher(data);
        List<String> values = new ArrayList<>();
        while (tokens.find()) values.add(tokens.group());
        Class<?> type = Class.forName("java.awt.geom.Path2D$Double");
        Object drawn = type.getConstructor().newInstance();
        for (int index = 0; index < values.size();) {
            String command = values.get(index++);
            int count = command.equals("C") ? 6 : command.equals("M") || command.equals("L")
                    ? 2 : 0;
            assertTrue("unsupported vector command: " + command, count != 0);
            double[] coordinates = new double[count];
            for (int at = 0; at < count; at++) {
                coordinates[at] = Double.parseDouble(values.get(index++));
            }
            if (command.equals("M") || command.equals("L")) {
                type.getMethod(command.equals("M") ? "moveTo" : "lineTo",
                        double.class, double.class).invoke(drawn, coordinates[0], coordinates[1]);
            } else {
                type.getMethod("curveTo", double.class, double.class, double.class, double.class,
                        double.class, double.class).invoke(drawn, coordinates[0], coordinates[1],
                                coordinates[2], coordinates[3], coordinates[4], coordinates[5]);
            }
        }
        return drawn;
    }

    private static String attribute(Element element, String name) {
        return element.getAttributeNS(ANDROID, name);
    }

    private static boolean inkNear(Raster image, double x, double y) {
        int middleX = (int) Math.round(x * SCALE);
        int middleY = (int) Math.round(y * SCALE);
        for (int row = middleY - 2; row <= middleY + 2; row++) {
            for (int column = middleX - 2; column <= middleX + 2; column++) {
                if (image.ink(column, row)) return true;
            }
        }
        return false;
    }

    private static List<Bounds> components(Raster image) {
        int width = image.width;
        int height = image.height;
        boolean[] visited = new boolean[width * height];
        List<Bounds> parts = new ArrayList<>();
        for (int start = 0; start < visited.length; start++) {
            if (visited[start] || !image.ink(start % width, start / width)) continue;
            Bounds bounds = new Bounds(width, height);
            ArrayDeque<Integer> pending = new ArrayDeque<>();
            pending.add(start);
            visited[start] = true;
            while (!pending.isEmpty()) {
                int pixel = pending.remove();
                int x = pixel % width;
                int y = pixel / width;
                bounds.include(x, y);
                for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
                    int nextX = x + dx;
                    int nextY = y + dy;
                    if (nextX < 0 || nextX >= width || nextY < 0 || nextY >= height) continue;
                    int next = nextY * width + nextX;
                    if (visited[next] || !image.ink(nextX, nextY)) continue;
                    visited[next] = true;
                    pending.add(next);
                }
            }
            parts.add(bounds);
        }
        return parts;
    }

    private static final class Raster {
        final int width, height;
        final int[] pixels;
        Raster(int width, int height, int[] pixels) {
            this.width = width;
            this.height = height;
            this.pixels = pixels;
        }
        boolean ink(int x, int y) { return pixels[y * width + x] >>> 24 != 0; }
    }

    private static final class Bounds {
        int left, top, right, bottom;
        Bounds(int width, int height) { left = width; top = height; }
        void include(int x, int y) {
            left = Math.min(left, x);
            right = Math.max(right, x);
            top = Math.min(top, y);
            bottom = Math.max(bottom, y);
        }
    }
}
