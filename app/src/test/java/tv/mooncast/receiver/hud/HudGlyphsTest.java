package tv.mooncast.receiver.hud;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

/**
 * The pictograms of the HUD, read from their files in res/drawable as they are in the
 * sources: the test runs from the directory of the app module. The line pictograms are
 * those of the reference layout, on its grid of 24 with its stroke. The signs
 * of the play button are the size they were measured at on the reference layout running on a
 * television, 2 px a dp; a unit of their grid is a dp.
 */
public class HudGlyphsTest {
    private static final double NEAR = 0.01;
    private static final Pattern PATH = Pattern.compile("<path\\s([^>]*)/>");
    private static final Pattern STEP = Pattern.compile("([MLAZ])([^MLAZ]*)");

    private static String drawable(String name) throws Exception {
        return new String(Files.readAllBytes(new File("src/main/res/drawable/" + name + ".xml")
                .toPath()), StandardCharsets.UTF_8);
    }

    private static String attribute(String element, String name) {
        Matcher value = Pattern.compile("android:" + name + "=\"([^\"]*)\"").matcher(element);
        return value.find() ? value.group(1) : null;
    }

    private static List<String> paths(String drawable) {
        List<String> paths = new ArrayList<>();
        Matcher path = PATH.matcher(drawable);
        while (path.find()) paths.add(path.group(1));
        assertTrue("no path", !paths.isEmpty());
        return paths;
    }

    /** The shapes of a path, each the points its moves, lines and arcs end on. */
    private static List<List<double[]>> shapes(String path) {
        List<List<double[]>> shapes = new ArrayList<>();
        Matcher step = STEP.matcher(attribute(path, "pathData"));
        while (step.find()) {
            String[] numbers = step.group(2).trim().split("[ ,]+");
            switch (step.group(1)) {
                case "M":
                    shapes.add(new ArrayList<>());
                    shapes.get(shapes.size() - 1).add(point(numbers, 0));
                    break;
                case "L":
                    shapes.get(shapes.size() - 1).add(point(numbers, 0));
                    break;
                case "A":
                    assertEquals(7, numbers.length);
                    shapes.get(shapes.size() - 1).add(point(numbers, 5));
                    break;
                default:
                    break;
            }
        }
        return shapes;
    }

    /** The arcs of a path, each its radii, its rotation and its two flags. */
    private static List<String> arcs(String path) {
        List<String> arcs = new ArrayList<>();
        Matcher step = STEP.matcher(attribute(path, "pathData"));
        while (step.find()) {
            if (!step.group(1).equals("A")) continue;
            String[] numbers = step.group(2).trim().split("[ ,]+");
            arcs.add(String.join(" ", numbers[0], numbers[1], numbers[2], numbers[3],
                    numbers[4]));
        }
        return arcs;
    }

    /** A size of res/values/hud.xml. */
    private static String dimen(String name) throws Exception {
        String values = new String(Files.readAllBytes(new File("src/main/res/values/hud.xml")
                .toPath()), StandardCharsets.UTF_8);
        Matcher value = Pattern.compile("<dimen name=\"" + name + "\">([^<]+)</dimen>")
                .matcher(values);
        assertTrue(name, value.find());
        return value.group(1);
    }

    private static void drawnAt(String drawable, String size) {
        assertEquals(size, attribute(drawable, "width"));
        assertEquals(size, attribute(drawable, "height"));
    }

    private static double[] point(String[] numbers, int at) {
        return new double[] {Double.parseDouble(numbers[at]), Double.parseDouble(numbers[at + 1])};
    }

    /** Left, top, right and bottom of the points of a shape. */
    private static double[] bounds(List<double[]> shape) {
        double[] bounds = {Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE,
                -Double.MAX_VALUE};
        for (double[] point : shape) {
            bounds[0] = Math.min(bounds[0], point[0]);
            bounds[1] = Math.min(bounds[1], point[1]);
            bounds[2] = Math.max(bounds[2], point[0]);
            bounds[3] = Math.max(bounds[3], point[1]);
        }
        return bounds;
    }

    private static void onTheGridOf24(String drawable) {
        assertEquals("24", attribute(drawable, "viewportWidth"));
        assertEquals("24", attribute(drawable, "viewportHeight"));
    }

    /**
     * the reference layout draws a pictogram of the top at 23 dp, the reference layout those
     * of the buttons under the bar at 17 dp.
     */
    @Test public void eachLinePictogramIsDrawnAsLargeAsReferenceLayoutDrawsIt() throws Exception {
        assertEquals("17dp", dimen("hud_quick_glyph"));
        drawnAt(drawable("hud_back"), "23dp");
        drawnAt(drawable("hud_audio"), dimen("hud_quick_glyph"));
        drawnAt(drawable("hud_subtitles"), dimen("hud_quick_glyph"));
    }

    @Test public void theLinePictogramsAreDrawnWithTheStrokeOfReferenceLayout() throws Exception {
        for (String name : new String[] {"hud_back", "hud_audio", "hud_subtitles"}) {
            String drawable = drawable(name);
            onTheGridOf24(drawable);
            for (String path : paths(drawable)) {
                assertEquals(name, "1.6", attribute(path, "strokeWidth"));
                assertEquals(name, "round", attribute(path, "strokeLineCap"));
                assertEquals(name, "round", attribute(path, "strokeLineJoin"));
                assertEquals(name, "@color/hud_icon", attribute(path, "strokeColor"));
                assertEquals(name + " is filled", null, attribute(path, "fillColor"));
            }
        }
    }

    /** the reference layout: a head from 10,5 to 10,19 by 3,12, and a line to 22,12. */
    @Test public void theArrowThatHidesTheHudPointsLeftAcrossTheGrid() throws Exception {
        List<List<double[]>> shapes = shapes(paths(drawable("hud_back")).get(0));
        assertEquals(2, shapes.size());
        assertEquals(3, shapes.get(0).size());
        assertEquals(3, shapes.get(0).get(1)[0], NEAR);
        assertEquals(12, shapes.get(0).get(1)[1], NEAR);
        double[] head = bounds(shapes.get(0));
        assertEquals(5, head[1], NEAR);
        assertEquals(19, head[3], NEAR);
        assertEquals(10, head[2], NEAR);
        double[] line = bounds(shapes.get(1));
        assertEquals(3, line[0], NEAR);
        assertEquals(22, line[2], NEAR);
        assertEquals(line[1], line[3], NEAR);
    }

    /** the reference layout: the arc is of the oval 12,4 10 by 16, from -50 to 50 degrees. */
    @Test public void theArcOfTheSoundEndsOnItsOvalAtFiftyDegrees() throws Exception {
        List<String> paths = paths(drawable("hud_audio"));
        assertEquals(2, paths.size());
        List<double[]> arc = shapes(paths.get(1)).get(0);
        double angle = Math.toRadians(50);
        assertEquals(17 + 5 * Math.cos(angle), arc.get(0)[0], 1e-3);
        assertEquals(12 - 8 * Math.sin(angle), arc.get(0)[1], 1e-3);
        assertEquals(17 + 5 * Math.cos(angle), arc.get(1)[0], 1e-3);
        assertEquals(12 + 8 * Math.sin(angle), arc.get(1)[1], 1e-3);
        // Half the oval across and high, the short way round and bulging right: an arc of
        // 100 degrees drawn the way the angles of Compose turn.
        assertEquals(List.of("5 8 0 0 1"), arcs(paths.get(1)));
        // The loudspeaker: from 3 to 13 across, 4 to 20 high.
        double[] speaker = bounds(shapes(paths.get(0)).get(0));
        assertEquals(3, speaker[0], NEAR);
        assertEquals(4, speaker[1], NEAR);
        assertEquals(13, speaker[2], NEAR);
        assertEquals(20, speaker[3], NEAR);
    }

    /** the reference layout: a box 20 by 15 at 2,4 and three lines of words. */
    @Test public void theCaptionsAreABoxWithThreeLinesOfWords() throws Exception {
        List<List<double[]>> shapes = shapes(paths(drawable("hud_subtitles")).get(0));
        assertEquals(4, shapes.size());
        double[] box = bounds(shapes.get(0));
        assertEquals(2, box[0], NEAR);
        assertEquals(4, box[1], NEAR);
        assertEquals(22, box[2], NEAR);
        assertEquals(19, box[3], NEAR);
        // the reference layout: the corners of a box are rounded on 2, each turned outwards.
        assertEquals(List.of("2 2 0 0 1", "2 2 0 0 1", "2 2 0 0 1", "2 2 0 0 1"),
                arcs(paths(drawable("hud_subtitles")).get(0)));
        for (int line = 1; line < 4; line++) {
            double[] words = bounds(shapes.get(line));
            assertEquals(words[1], words[3], NEAR);
            assertTrue(words[0] >= 6 && words[2] <= 18);
        }
    }

    /** Measured: two bars 3.5 dp wide and 18 dp high, 3.5 dp apart, in the middle. */
    @Test public void thePauseSignIsTwoBarsAsMeasuredOnReferenceLayout() throws Exception {
        String drawable = drawable("hud_pause");
        onTheGridOf24(drawable);
        drawnAt(drawable, dimen("hud_play_sign_size"));
        String path = paths(drawable).get(0);
        assertEquals("@color/hud_play_sign", attribute(path, "fillColor"));
        List<List<double[]>> shapes = shapes(path);
        assertEquals(2, shapes.size());
        double[] left = bounds(shapes.get(0));
        double[] right = bounds(shapes.get(1));
        for (double[] bar : new double[][] {left, right}) {
            assertEquals(3.5, bar[2] - bar[0], NEAR);
            assertEquals(18, bar[3] - bar[1], NEAR);
        }
        assertEquals(3.5, right[0] - left[2], NEAR);
        assertEquals(12, (left[0] + right[2]) / 2, NEAR);
        // Measured a quarter of a dp above the middle of the button.
        assertEquals(12, (left[1] + left[3]) / 2, 0.5);
    }

    /**
     * Measured on the plate (captures 03 to 05, 119..144 by 873..904 px in a button whose
     * middle is at 129, 889): the arrow of Material, 13 dp wide and 16 dp high with its
     * rounded corners, its middle 1.5 dp right of the middle of the button, where it looks
     * in the middle, and at its height. The round join that rounds a corner goes half the
     * stroke beyond it.
     */
    @Test public void thePlaySignPointsRightAsLargeAsMeasuredOnReferenceLayout() throws Exception {
        String drawable = drawable("hud_play");
        onTheGridOf24(drawable);
        drawnAt(drawable, dimen("hud_play_sign_size"));
        String path = paths(drawable).get(0);
        assertEquals("@color/hud_play_sign", attribute(path, "fillColor"));
        assertEquals("@color/hud_play_sign", attribute(path, "strokeColor"));
        assertEquals("round", attribute(path, "strokeLineJoin"));
        double stroke = Double.parseDouble(attribute(path, "strokeWidth"));
        // Its box counts the stroke all round: the triangle is closed, its third side drawn
        // and its last corner joined round like the others.
        assertTrue("the triangle is not closed", attribute(path, "pathData").trim()
                .matches("[^Zz]*[Zz]"));
        List<double[]> triangle = shapes(path).get(0);
        assertEquals(3, triangle.size());
        double[] bounds = bounds(triangle);
        assertEquals(triangle.get(0)[0], triangle.get(2)[0], NEAR);
        assertEquals(bounds[2], triangle.get(1)[0], NEAR);
        assertEquals((bounds[1] + bounds[3]) / 2, triangle.get(1)[1], NEAR);
        assertEquals(13, bounds[2] - bounds[0] + stroke, NEAR);
        assertEquals(16, bounds[3] - bounds[1] + stroke, NEAR);
        assertEquals(12 + 1.5, (bounds[0] + bounds[2]) / 2, NEAR);
        assertEquals(12, (bounds[1] + bounds[3]) / 2, NEAR);
    }

    /** the reference layout: each band fades from the screen's edge. */
    @Test public void theBandsDarkenTowardsTheEdgeTheyStandOn() throws Exception {
        String top = drawable("hud_top_band");
        assertEquals("270", attribute(top, "angle"));
        assertEquals("@color/hud_top_band", attribute(top, "startColor"));
        assertEquals("#00000000", attribute(top, "endColor"));
        String bottom = drawable("hud_bottom_band");
        assertEquals("270", attribute(bottom, "angle"));
        assertEquals("#00000000", attribute(bottom, "startColor"));
        assertEquals("@color/hud_bottom_band", attribute(bottom, "endColor"));
    }
}
