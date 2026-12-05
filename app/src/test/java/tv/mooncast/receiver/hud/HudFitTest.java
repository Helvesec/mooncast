package tv.mooncast.receiver.hud;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

/**
 * The sizes of the HUD of a video that differ on a narrow screen, a telephone held upright
 * (res/values/hud_fit.xml), from those a screen 600 dp wide or more takes
 * (res/values-w600dp/hud_fit.xml): a television keeps the HUD of the reference layout value for value,
 * and the HUD of a telephone 360 dp wide holds in it. The files are read as they are in the
 * sources: the test runs from the directory of the app module.
 */
public class HudFitTest {
    private static final Pattern VALUE = Pattern.compile(
            "<(dimen|integer)\\s+name=\"([a-z_0-9]+)\">([^<]+)</");
    /** The width of the narrowest telephone the HUD holds in, upright. */
    private static final double NARROW = 360;

    private static Map<String, String> values(String file) throws Exception {
        String text = new String(Files.readAllBytes(new File("src/main/res/" + file).toPath()),
                StandardCharsets.UTF_8);
        Map<String, String> values = new LinkedHashMap<>();
        Matcher found = VALUE.matcher(text);
        while (found.find()) values.put(found.group(2), found.group(3).trim());
        return values;
    }

    private static Map<String, String> narrow() throws Exception {
        return values("values/hud_fit.xml");
    }

    private static Map<String, String> wide() throws Exception {
        return values("values-w600dp/hud_fit.xml");
    }

    private static Map<String, String> referenceLayout() throws Exception {
        return values("values/hud.xml");
    }

    private static double dp(String size) {
        assertTrue(size, size.endsWith("dp") || size.endsWith("sp"));
        return Double.parseDouble(size.substring(0, size.length() - 2));
    }

    @Test public void bothScreensHaveTheSameValues() throws Exception {
        assertEquals(narrow().keySet(), wide().keySet());
    }

    /** On a television, each value is the value of the reference layout it stands for. */
    @Test public void aWideScreenHasTheValuesOfReferenceLayout() throws Exception {
        Map<String, String> wide = wide();
        Map<String, String> stands = new LinkedHashMap<>();
        stands.put("hud_fit_band_padding_horizontal", "hud_band_padding_horizontal");
        stands.put("hud_fit_minimal_padding_horizontal", "hud_minimal_padding_horizontal");
        stands.put("hud_fit_top_padding_horizontal", "hud_top_padding_horizontal");
        stands.put("hud_fit_title_start", "hud_title_start");
        stands.put("hud_fit_quick_row_height", "hud_quick_height");
        stands.put("hud_fit_title_bottom", "hud_title_bottom");
        stands.put("hud_fit_captions_bottom", "hud_captions_bottom");
        for (Map.Entry<String, String> each : stands.entrySet()) {
            assertEquals(each.getKey(), "@dimen/" + each.getValue(), wide.get(each.getKey()));
        }
        assertEquals("side by side", "0", wide.get("hud_fit_quick_orientation"));
        // Not a value of the reference layout: the button of the minimal HUD where the full HUD has its
        // own, 30 + 29 + 11 dp above the bottom (the design rule of 20 November 2026).
        assertEquals("70dp", wide.get("hud_fit_minimal_padding_bottom"));
        assertEquals(stands.size() + 3, wide.size());
    }

    /**
     * Upright, the three choices stand one above the other: their row is three times the height
     * of one and two gaps, and the title and the captions over the full HUD stand as much
     * higher as the band is.
     */
    @Test public void onANarrowScreenTheIndicationsStandOneAboveTheOther() throws Exception {
        Map<String, String> narrow = narrow();
        Map<String, String> referenceLayout = referenceLayout();
        assertEquals("one above the other", "1", narrow.get("hud_fit_quick_orientation"));
        double one = dp(referenceLayout.get("hud_quick_height"));
        double row = dp(narrow.get("hud_fit_quick_row_height"));
        assertEquals(3 * one + 2 * dp(narrow.get("hud_fit_quick_gap_height")), row, 0);
        double higher = row - one;
        assertEquals(dp(referenceLayout.get("hud_title_bottom")) + higher,
                dp(narrow.get("hud_fit_title_bottom")), 0);
        assertEquals(dp(referenceLayout.get("hud_captions_bottom")) + higher,
                dp(narrow.get("hud_fit_captions_bottom")), 0);
    }

    /**
     * Upright, 360 dp wide: the row of the button holds two times of an hour or more,
     * "1:02:06", and leaves the bar at least what a finger needs; the arrow and the title
     * stand against the bands as on a television.
     */
    @Test public void theHudHoldsInANarrowTelephone() throws Exception {
        Map<String, String> narrow = narrow();
        Map<String, String> referenceLayout = referenceLayout();
        double side = dp(narrow.get("hud_fit_band_padding_horizontal"));
        assertEquals(side, dp(narrow.get("hud_fit_minimal_padding_horizontal")), 0);
        // Seven signs of 15 sp: at most 0.6 of the size each, and 0.5 sp between them.
        double time = 7 * (0.6 * dp(referenceLayout.get("hud_time_size")) + 0.5);
        double bar = NARROW - 2 * side - dp(referenceLayout.get("hud_play_size"))
                - 3 * dp(referenceLayout.get("hud_band_row_spacing")) - 2 * time;
        double finger = dp(values("values/hud_touch.xml").get("hud_touch_least"));
        assertTrue("the bar is " + bar + " dp", bar >= finger);
        assertEquals(dp(referenceLayout.get("hud_top_padding_horizontal"))
                        - dp(referenceLayout.get("hud_band_padding_horizontal")),
                dp(narrow.get("hud_fit_top_padding_horizontal")) - side, 0);
        assertEquals(dp(referenceLayout.get("hud_title_start"))
                        - dp(referenceLayout.get("hud_band_padding_horizontal")),
                dp(narrow.get("hud_fit_title_start")) - side, 0);
    }
}
