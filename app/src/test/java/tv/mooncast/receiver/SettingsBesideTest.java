package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;

/**
 * Where the home card waits while the settings "Ouvrir les réglages" opened lie over the home
 * screen: on the emulator of the bench the panel of the settings of Android TV covered 720 of
 * 1920 pixels at the right of the screen, and the end of the title and of every step of the
 * card, centred from 510 to 1410 pixels, lay under it.
 */
public class SettingsBesideTest {
    /** The wide card of the remote, 451.2 dp, and the gutter of the home card, 16 dp. */
    private static int card(float density) {
        return Math.round(451.2f * density);
    }

    private static int panel(float density) {
        return Math.round(SettingsBeside.PANEL_DP * density);
    }

    /** Left and right of a card {@code card} wide {@code offset} right of the middle. */
    private static float[] edges(int screen, int card, int offset) {
        float left = (screen - card) / 2f + offset;
        return new float[] {left, left + card};
    }

    /** The bench, 1920 pixels at 2 a dp: the card whole left of the panel of 720 pixels. */
    @Test public void onTheBenchTheCardStandsWholeLeftOfThePanel() {
        int offset = SettingsBeside.offset(1920, card(2), 32, panel(2));
        assertEquals(-400, offset);
        float[] edges = edges(1920, card(2), offset);
        assertTrue(edges[0] >= 32);
        assertTrue(edges[1] + 32 <= 1920 - 720);
    }

    /**
     * The panel of the settings of Android TV is 360 dp wide, whatever the pixels: a
     * television of 1280 by 720 pixels at 1.33 a dp and one of 3840 by 2160 at 4 a dp keep the
     * card whole beside it too.
     */
    @Test public void onEveryTelevisionTheCardStandsWholeLeftOfAPanelOf360Dp() {
        for (float[] each : new float[][] {{1280, 4 / 3f}, {1920, 2}, {3840, 4}, {1920, 1.5f}}) {
            int screen = (int) each[0];
            float density = each[1];
            int gutter = Math.round(16 * density);
            int offset = SettingsBeside.offset(screen, card(density), gutter, panel(density));
            assertTrue(screen + " at " + density, offset < 0);
            float[] edges = edges(screen, card(density), offset);
            assertTrue(screen + " at " + density, edges[0] >= gutter);
            assertTrue(screen + " at " + density,
                    edges[1] + gutter <= screen - 360 * density);
        }
        assertTrue(SettingsBeside.PANEL_DP > 360);
    }

    /** A telephone, upright or on its side, has no room beside a panel: the card stays. */
    @Test public void whereTheCardWouldNotStandWholeBesideThePanelItStaysInTheMiddle() {
        // 1080 by 2400 pixels at 2.75 a dp, upright then on its side.
        assertEquals(0, SettingsBeside.offset(1080, 1080 - 88, 44, panel(2.75f)));
        assertEquals(0, SettingsBeside.offset(2400, card(2.75f), 44, panel(2.75f)));
        // Just whole, and a pixel short of it.
        assertEquals(-200, SettingsBeside.offset(1000, 550, 25, 400));
        assertEquals(0, SettingsBeside.offset(1000, 551, 25, 400));
        assertEquals(0, SettingsBeside.offset(1000, 0, 25, 400));
    }

    /**
     * The card stands beside the panel exactly while the settings the card opened lie over
     * the home screen, which they pause, and in the middle again the moment it is back, before
     * it is drawn: not as "Ouvrir les réglages" is pressed, the screen still in front.
     */
    @Test public void theCardStandsBesideThePanelOnlyWhileTheSettingsLieOverTheScreen()
            throws Exception {
        String main = source("MainActivity.java");
        String size = body(main, "private void size(");
        assertTrue(size, size.replaceAll("\\s+", " ").contains(
                ".widthPixels, remote.away() && !resumed);"));
        String resume = body(main, "protected void onResume(");
        assertTrue(resume, resume.indexOf("resumed = true;") < resume.indexOf("size();"));
        String pause = body(main, "protected void onPause(");
        assertTrue(pause, pause.indexOf("resumed = false;") < pause.indexOf("size();"));
        String remembered = body(source("HomeCardViews.java"), "void size(");
        assertTrue(remembered.contains("this.available = available;"));
        assertTrue(remembered.contains("this.besideSettings = besideSettings;"));
        assertTrue(remembered.contains("sizePainted();"));
        String views = body(source("HomeCardViews.java"), "void sizePainted(");
        assertTrue(views, views.replaceAll("\\s+", " ").contains("window.moveAcross("
                + "besideSettings ? SettingsBeside.offset(available, box, gutter, panel) : 0);"));
        assertTrue(body(source("RemoteSetting.java"), "boolean away(")
                .contains("return !trip.mayLeave();"));
    }

    private static String source(String name) throws Exception {
        return new String(Files.readAllBytes(new File("src/main/java/tv/mooncast/receiver/"
                + name).toPath()), StandardCharsets.UTF_8);
    }

    private static String body(String source, String declared) {
        int start = source.indexOf(declared);
        assertTrue("no method " + declared, start >= 0);
        return source.substring(start, source.indexOf("\n    }\n", start));
    }
}
