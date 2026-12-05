package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

/**
 * The expected shapes of the card pictograms are recorded here independently from their
 * Android vector drawables. Both forms are sampled at intervals no greater than a hundredth
 * of a unit on their 24-unit grid. Every point must lie within a fiftieth of a unit of the
 * other form, in both directions, with matching fill and stroke widths.
 */
public class CardGlyphsTest {
    /** A fiftieth of a unit: at 36.5 dp, the largest a pictogram is drawn, 0.03 dp. */
    private static final double NEAR = 0.02;
    private static final double STEP = 0.01;
    private static final double DEFAULT_STROKE = 1.5;
    private static final Pattern NUMBER =
            Pattern.compile("-?(?:[0-9]+\\.?[0-9]*|\\.[0-9]+)(?:e-?[0-9]+)?");
    private static final Pattern ELEMENT = Pattern.compile("<(path|circle|ellipse|rect)\\s([^>]*)/>");

    private static Map<String, String> expectedShapes() {
        Map<String, String> icons = new LinkedHashMap<>();
        icons.put("airplay", "<path d=\"M5 17H3a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1h18a1 1 0 0 1 1 1v11"
                + "a1 1 0 0 1-1 1h-2\"/><path d=\"m12 13 7 8H5Z\"/>");
        icons.put("music", "<path d=\"M9 18V5l12-2v13M9 8l12-2\"/><ellipse cx=\"6\" cy=\"18\""
                + " rx=\"3\" ry=\"2.5\"/><ellipse cx=\"18\" cy=\"16\" rx=\"3\" ry=\"2.5\"/>");
        icons.put("wifi", "<path d=\"M2 8a17 17 0 0 1 20 0M5.5 12a11 11 0 0 1 13 0M9 16a5 5 0 0"
                + " 1 6 0\"/><circle cx=\"12\" cy=\"20\" r=\".7\" fill=\"currentColor\""
                + " stroke=\"none\"/>");
        icons.put("play", "<path d=\"m9 5 11 7-11 7Z\" fill=\"currentColor\" stroke=\"none\"/>");
        icons.put("pause", "<path d=\"M8 5v14M16 5v14\" stroke-width=\"3.5\"/>");
        icons.put("volume", "<path d=\"m11 5-6 5H2v4h3l6 5ZM15 8a6 6 0 0 1 0 8M18 5a10 10 0 0 1"
                + " 0 14\"/>");
        icons.put("mute", "<path d=\"m11 5-6 5H2v4h3l6 5ZM16 9l6 6M22 9l-6 6\"/>");
        icons.put("warning", "<circle cx=\"12\" cy=\"12\" r=\"9\"/><path d=\"M12 7v6\"/><circle"
                + " cx=\"12\" cy=\"17\" r=\".65\" fill=\"currentColor\" stroke=\"none\"/>");
        icons.put("lock", "<rect x=\"5\" y=\"10\" width=\"14\" height=\"11\" rx=\"2\"/><path"
                + " d=\"M8 10V7a4 4 0 0 1 8 0v3M12 14v3\"/>");
        icons.put("clock", "<circle cx=\"12\" cy=\"12\" r=\"9\"/><path d=\"M12 7v5l3 2\"/>");
        icons.put("bell", "<path d=\"M18 8a6 6 0 0 0-12 0c0 7-3 7-3 9h18c0-2-3-2-3-9M9 21h6\"/>");
        return icons;
    }

    /** The points of the shapes drawn with one stroke, or filled (a stroke of 0). */
    private static final class Figure {
        final Map<Double, List<double[]>> byStroke = new LinkedHashMap<>();

        void add(double stroke, List<double[]> points) {
            byStroke.computeIfAbsent(stroke, s -> new ArrayList<>()).addAll(points);
        }
    }

    private static String attribute(String element, String name) {
        Matcher value = Pattern.compile("(?:^|\\s)" + name + "=\"([^\"]*)\"").matcher(element);
        return value.find() ? value.group(1) : null;
    }

    private static double number(String element, String name) {
        return Double.parseDouble(attribute(element, name));
    }

    private static Figure designFigure(String svg) {
        Figure figure = new Figure();
        Matcher element = ELEMENT.matcher(svg);
        while (element.find()) {
            String kind = element.group(1);
            String said = element.group(2);
            boolean filled = "currentColor".equals(attribute(said, "fill"));
            String width = attribute(said, "stroke-width");
            double stroke = filled ? 0 : width == null ? DEFAULT_STROKE : Double.parseDouble(width);
            List<double[]> points = new ArrayList<>();
            switch (kind) {
                case "path":
                    trace(attribute(said, "d"), points);
                    break;
                case "circle":
                    oval(number(said, "cx"), number(said, "cy"), number(said, "r"),
                            number(said, "r"), points);
                    break;
                case "ellipse":
                    oval(number(said, "cx"), number(said, "cy"), number(said, "rx"),
                            number(said, "ry"), points);
                    break;
                default:
                    roundedBox(number(said, "x"), number(said, "y"), number(said, "width"),
                            number(said, "height"), number(said, "rx"), points);
                    break;
            }
            figure.add(stroke, points);
        }
        return figure;
    }

    private static String drawable(String name) throws Exception {
        return new String(Files.readAllBytes(new File("src/main/res/drawable/card_" + name
                + ".xml").toPath()), StandardCharsets.UTF_8);
    }

    private static String androidAttribute(String element, String name) {
        Matcher value = Pattern.compile("android:" + name + "=\"([^\"]*)\"").matcher(element);
        return value.find() ? value.group(1) : null;
    }

    private static Figure drawableFigure(String name) throws Exception {
        String drawable = drawable(name);
        assertEquals(name, "24", androidAttribute(drawable, "viewportWidth"));
        assertEquals(name, "24", androidAttribute(drawable, "viewportHeight"));
        Figure figure = new Figure();
        Matcher path = Pattern.compile("<path\\s([^>]*)/>").matcher(drawable);
        while (path.find()) {
            String said = path.group(1);
            String stroke = androidAttribute(said, "strokeColor");
            String fill = androidAttribute(said, "fillColor");
            if (fill != null) {
                assertNull(name + " is filled and stroked", stroke);
                assertEquals(name, "@color/card_icon", fill);
            } else {
                assertEquals(name, "@color/card_icon", stroke);
                assertEquals(name, "round", androidAttribute(said, "strokeLineCap"));
                assertEquals(name, "round", androidAttribute(said, "strokeLineJoin"));
            }
            List<double[]> points = new ArrayList<>();
            trace(androidAttribute(said, "pathData"), points);
            figure.add(fill != null ? 0 : Double.parseDouble(androidAttribute(said, "strokeWidth")),
                    points);
        }
        return figure;
    }

    /** The points of a path of SVG, which a vector drawable of Android also reads. */
    private static void trace(String data, List<double[]> points) {
        Matcher command = Pattern.compile("([MmLlHhVvAaCcZz])([^MmLlHhVvAaCcZz]*)").matcher(data);
        double x = 0;
        double y = 0;
        double startX = 0;
        double startY = 0;
        while (command.find()) {
            char letter = command.group(1).charAt(0);
            List<Double> n = new ArrayList<>();
            Matcher number = NUMBER.matcher(command.group(2));
            while (number.find()) n.add(Double.parseDouble(number.group()));
            boolean relative = Character.isLowerCase(letter);
            double ox = relative ? x : 0;
            double oy = relative ? y : 0;
            switch (Character.toUpperCase(letter)) {
                case 'M':
                    x = ox + n.get(0);
                    y = oy + n.get(1);
                    startX = x;
                    startY = y;
                    points.add(new double[] {x, y});
                    // Pairs after a move are lines.
                    for (int i = 2; i < n.size(); i += 2) {
                        double nx = (relative ? x : 0) + n.get(i);
                        double ny = (relative ? y : 0) + n.get(i + 1);
                        line(x, y, nx, ny, points);
                        x = nx;
                        y = ny;
                    }
                    break;
                case 'L':
                    for (int i = 0; i < n.size(); i += 2) {
                        double nx = (relative ? x : 0) + n.get(i);
                        double ny = (relative ? y : 0) + n.get(i + 1);
                        line(x, y, nx, ny, points);
                        x = nx;
                        y = ny;
                    }
                    break;
                case 'H':
                    line(x, y, ox + n.get(0), y, points);
                    x = ox + n.get(0);
                    break;
                case 'V':
                    line(x, y, x, oy + n.get(0), points);
                    y = oy + n.get(0);
                    break;
                case 'A':
                    for (int i = 0; i < n.size(); i += 7) {
                        double nx = (relative ? x : 0) + n.get(i + 5);
                        double ny = (relative ? y : 0) + n.get(i + 6);
                        arc(x, y, n.get(i), n.get(i + 1), n.get(i + 3) != 0, n.get(i + 4) != 0,
                                nx, ny, points);
                        x = nx;
                        y = ny;
                    }
                    break;
                case 'C':
                    for (int i = 0; i < n.size(); i += 6) {
                        double o2x = relative ? x : 0;
                        double o2y = relative ? y : 0;
                        double[] curve = {x, y, o2x + n.get(i), o2y + n.get(i + 1),
                                o2x + n.get(i + 2), o2y + n.get(i + 3), o2x + n.get(i + 4),
                                o2y + n.get(i + 5)};
                        cubic(curve, points);
                        x = curve[6];
                        y = curve[7];
                    }
                    break;
                default:
                    line(x, y, startX, startY, points);
                    x = startX;
                    y = startY;
                    break;
            }
        }
    }

    private static void line(double x0, double y0, double x1, double y1, List<double[]> points) {
        int steps = Math.max(1, (int) Math.ceil(Math.hypot(x1 - x0, y1 - y0) / STEP));
        for (int i = 1; i <= steps; i++) {
            double t = (double) i / steps;
            points.add(new double[] {x0 + (x1 - x0) * t, y0 + (y1 - y0) * t});
        }
    }

    private static void cubic(double[] c, List<double[]> points) {
        double reach = 0;
        for (int i = 0; i < 6; i += 2) reach += Math.hypot(c[i + 2] - c[i], c[i + 3] - c[i + 1]);
        int steps = Math.max(8, (int) Math.ceil(reach / STEP));
        for (int i = 1; i <= steps; i++) {
            double t = (double) i / steps;
            double r = 1 - t;
            double a = r * r * r;
            double b = 3 * r * r * t;
            double d = 3 * r * t * t;
            double e = t * t * t;
            points.add(new double[] {a * c[0] + b * c[2] + d * c[4] + e * c[6],
                    a * c[1] + b * c[3] + d * c[5] + e * c[7]});
        }
    }

    /** An arc of SVG with no rotation, from its ends to its centre (SVG 1.1, F.6.5). */
    private static void arc(double x1, double y1, double rx, double ry, boolean large,
            boolean sweep, double x2, double y2, List<double[]> points) {
        double hx = (x1 - x2) / 2;
        double hy = (y1 - y2) / 2;
        double scale = hx * hx / (rx * rx) + hy * hy / (ry * ry);
        if (scale > 1) {
            rx *= Math.sqrt(scale);
            ry *= Math.sqrt(scale);
        }
        double num = rx * rx * ry * ry - rx * rx * hy * hy - ry * ry * hx * hx;
        double den = rx * rx * hy * hy + ry * ry * hx * hx;
        double coef = (large != sweep ? 1 : -1) * Math.sqrt(Math.max(0, num / den));
        double ccx = coef * rx * hy / ry;
        double ccy = -coef * ry * hx / rx;
        double cx = ccx + (x1 + x2) / 2;
        double cy = ccy + (y1 + y2) / 2;
        double start = Math.atan2((hy - ccy) / ry, (hx - ccx) / rx);
        double end = Math.atan2((-hy - ccy) / ry, (-hx - ccx) / rx);
        double turn = end - start;
        if (sweep && turn < 0) turn += 2 * Math.PI;
        if (!sweep && turn > 0) turn -= 2 * Math.PI;
        int steps = Math.max(8, (int) Math.ceil(Math.abs(turn) * Math.max(rx, ry) / STEP));
        for (int i = 1; i <= steps; i++) {
            double angle = start + turn * i / steps;
            points.add(new double[] {cx + rx * Math.cos(angle), cy + ry * Math.sin(angle)});
        }
    }

    private static void oval(double cx, double cy, double rx, double ry, List<double[]> points) {
        int steps = Math.max(16, (int) Math.ceil(2 * Math.PI * Math.max(rx, ry) / STEP));
        for (int i = 0; i <= steps; i++) {
            double angle = 2 * Math.PI * i / steps;
            points.add(new double[] {cx + rx * Math.cos(angle), cy + ry * Math.sin(angle)});
        }
    }

    private static void roundedBox(double x, double y, double width, double height,
            double r, List<double[]> points) {
        double right = x + width;
        double bottom = y + height;
        points.add(new double[] {x + r, y});
        line(x + r, y, right - r, y, points);
        quarter(right - r, y + r, r, -90, points);
        line(right, y + r, right, bottom - r, points);
        quarter(right - r, bottom - r, r, 0, points);
        line(right - r, bottom, x + r, bottom, points);
        quarter(x + r, bottom - r, r, 90, points);
        line(x, bottom - r, x, y + r, points);
        quarter(x + r, y + r, r, 180, points);
    }

    private static void quarter(double cx, double cy, double r, double from,
            List<double[]> points) {
        int steps = Math.max(8, (int) Math.ceil(Math.PI / 2 * r / STEP));
        for (int i = 0; i <= steps; i++) {
            double angle = Math.toRadians(from + 90.0 * i / steps);
            points.add(new double[] {cx + r * Math.cos(angle), cy + r * Math.sin(angle)});
        }
    }

    /**
     * How far the point of {@code from} furthest from every point of {@code to} is, up to
     * a little more than a cell: further than that is reported as a cell and a half. The
     * points of {@code to} are sorted into cells of a tenth of a unit, and a point of
     * {@code from} is held against those of its cell and the eight around it.
     */
    private static double furthest(List<double[]> from, List<double[]> to) {
        double cell = 0.1;
        Map<Long, List<double[]>> cells = new java.util.HashMap<>();
        for (double[] q : to) {
            cells.computeIfAbsent(key((long) Math.floor(q[0] / cell),
                    (long) Math.floor(q[1] / cell)), k -> new ArrayList<>()).add(q);
        }
        double furthest = 0;
        for (double[] p : from) {
            long cx = (long) Math.floor(p[0] / cell);
            long cy = (long) Math.floor(p[1] / cell);
            double nearest = 1.5 * cell;
            for (long dx = -1; dx <= 1; dx++) {
                for (long dy = -1; dy <= 1; dy++) {
                    for (double[] q : cells.getOrDefault(key(cx + dx, cy + dy), List.of())) {
                        nearest = Math.min(nearest, Math.hypot(p[0] - q[0], p[1] - q[1]));
                    }
                }
            }
            furthest = Math.max(furthest, nearest);
        }
        return furthest;
    }

    private static long key(long x, long y) {
        return (x + 10_000) * 100_000 + (y + 10_000);
    }

    @Test public void eachPictogramTracesTheExpectedShapes() throws Exception {
        for (Map.Entry<String, String> icon : expectedShapes().entrySet()) {
            Figure expected = designFigure(icon.getValue());
            Figure drawn = drawableFigure(icon.getKey());
            assertEquals(icon.getKey() + ": the strokes", expected.byStroke.keySet(),
                    drawn.byStroke.keySet());
            for (Map.Entry<Double, List<double[]>> shapes : expected.byStroke.entrySet()) {
                List<double[]> mine = drawn.byStroke.get(shapes.getKey());
                double out = furthest(mine, shapes.getValue());
                double missed = furthest(shapes.getValue(), mine);
                assertTrue(icon.getKey() + " strays " + out, out <= NEAR);
                assertTrue(icon.getKey() + " misses " + missed, missed <= NEAR);
            }
        }
    }

    @Test public void thereAreElevenPictogramsAndTheRetiredMoonIsAbsent() {
        List<String> drawn = new ArrayList<>();
        for (String file : new File("src/main/res/drawable").list()) {
            if (!file.startsWith("card_")) continue;
            String name = file.substring(5, file.length() - 4);
            if (expectedShapes().containsKey(name)) drawn.add(name);
        }
        assertEquals(11, expectedShapes().size());
        assertEquals(11, drawn.size());
        assertTrue("the wordmark replaces the old crescent",
                !new File("src/main/res/drawable/card_moon.xml").exists());
    }

    /** The test sees a difference of a tenth of a unit: it is no looser than it says. */
    @Test public void aShapeMovedByATenthIsSeen() {
        List<double[]> circle = new ArrayList<>();
        List<double[]> moved = new ArrayList<>();
        oval(12, 12, 9, 9, circle);
        oval(12.1, 12, 9, 9, moved);
        assertTrue(furthest(moved, circle) > NEAR);
        List<double[]> arcs = new ArrayList<>();
        trace("M3,12 A9,9 0 1,0 21,12 A9,9 0 1,0 3,12 Z", arcs);
        assertTrue(furthest(arcs, circle) <= NEAR);
        assertTrue(furthest(circle, arcs) <= NEAR);
    }
}
