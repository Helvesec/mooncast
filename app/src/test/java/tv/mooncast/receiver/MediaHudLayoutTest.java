package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

/**
 * What the layout of the HUD of a video owes to that of the reference layout and no test of the rules
 * can hold: that each of its views takes its size and its colour from res/values/hud.xml,
 * and that the sums put the button, the line and the title where the reference layout shows
 * them on a television. A size that
 * differs on a narrow screen is a hud_fit value, read as a television has it, from
 * res/values-w600dp/hud_fit.xml ({@code HudFitTest}). The files
 * are read as they are in the sources: the test runs from the directory of the app module.
 * What the screen then looks like is the proof of a trial on the bench.
 */
public class MediaHudLayoutTest {
    private static final Pattern VALUE = Pattern.compile(
            "<(?:dimen|integer|color)\\s+name=\"([a-z_0-9]+)\">([^<]+)</");

    private static String source(String file) throws Exception {
        return new String(Files.readAllBytes(new File("src/main/" + file).toPath()),
                StandardCharsets.UTF_8);
    }

    /** The values of hud.xml, by name, as written. */
    private static Map<String, String> hud() throws Exception {
        Map<String, String> values = new HashMap<>();
        Matcher found = VALUE.matcher(source("res/values/hud.xml"));
        while (found.find()) values.put(found.group(1), found.group(2).trim());
        return values;
    }

    /**
     * A hud_fit value as a television has it, which is a value of hud.xml; any other as it
     * is.
     */
    private static String television(String given) throws Exception {
        if (!given.startsWith("@dimen/hud_fit_")) return given;
        Matcher wide = Pattern.compile("name=\"" + given.substring("@dimen/".length())
                + "\">([^<]+)</").matcher(source("res/values-w600dp/hud_fit.xml"));
        assertTrue(given + " is not given to a television", wide.find());
        return wide.group(1).trim();
    }

    /** What the view with {@code id} is given for {@code name} in a layout. */
    private static String given(String layout, String id, String name) throws Exception {
        Matcher view = Pattern.compile("<[A-Za-z.]+\\s[^<>]*android:id=\"@\\+id/" + id
                + "\"[^<>]*>").matcher(source("res/layout/" + layout));
        assertTrue("no view " + id + " in " + layout, view.find());
        Matcher value = Pattern.compile("android:" + name + "=\"([^\"]+)\"")
                .matcher(view.group());
        assertTrue(id + " has no " + name, value.find());
        return value.group(1);
    }

    /**
     * The size a view of the HUD is given, which must be a value of hud.xml, in dp; for a
     * hud_fit value, the value of hud.xml a television takes.
     */
    private static double dp(String id, String name) throws Exception {
        String fit = given("media_hud.xml", id, name);
        String given = television(fit);
        // The one size of the HUD that is no value of the reference layout: the button of the minimal
        // HUD where that of the full HUD stands (theMinimalButtonIsTheBoxOfTheFullButton).
        if (fit.equals("@dimen/hud_fit_minimal_padding_bottom")) {
            return Double.parseDouble(given.replace("dp", ""));
        }
        assertTrue(id + " takes its " + name + " from no value of hud.xml: " + given,
                given.startsWith("@dimen/hud_"));
        String value = hud().get(given.substring("@dimen/".length()));
        assertTrue(given + " is in no hud.xml", value != null);
        return Double.parseDouble(value.replaceAll("(dp|sp)$", ""));
    }

    /**
     * the reference layout: the band is 30 dp of padding, the row of the
     * button 51 dp, 11 dp, the row of the two buttons of the sound and the captions 29 dp,
     * and 30 dp. Its button is 51 dp across, 39 dp from the left and 70 dp above the bottom:
     * 78..179 by 838..939 px on the plate, where 1 dp is 2 px.
     */
    @Test public void theButtonStandsWhereReferenceLayoutHasIt() throws Exception {
        double play = dp("media_hud_play", "layout_width");
        assertEquals(play, dp("media_hud_play", "layout_height"), 0);
        assertEquals(51, play, 0);
        assertEquals("wrap_content", given("media_hud.xml", "media_hud_quick", "layout_height"));
        String layout = source("java/tv/mooncast/receiver/MediaHud.java");
        assertTrue(layout.contains("band.getPaddingBottom() + quick.getHeight()"));
        assertTrue(layout.contains("minimal.getPaddingEnd(), bottom)"));
        assertEquals(39, dp("media_hud_band", "paddingStart"), 0);
        assertEquals(dp("media_hud_band", "paddingStart"), dp("media_hud_band", "paddingEnd"),
                0);
        assertEquals(30, dp("media_hud_band", "paddingTop"), 0);
        assertEquals("bottom", given("media_hud.xml", "media_hud_band", "layout_gravity"));
    }

    /**
     * The line is 3 dp high in the middle of a bar 27 dp high, 3 dp in from its ends, and
     * 18 dp from the button's time and from the length: 338..1719 by 886..891 px on the
     * plate. White at 30 % under the red of what is played.
     */
    @Test public void theLineIsThatOfReferenceLayout() throws Exception {
        assertEquals(27, dp("media_hud_bar", "layout_height"), 0);
        assertEquals(18, dp("media_hud_bar", "layout_marginStart"), 0);
        assertEquals(18, dp("media_hud_bar", "layout_marginEnd"), 0);
        assertEquals(18, dp("media_times_played", "layout_marginStart"), 0);
        assertEquals(3, dp("media_times_progress", "layout_height"), 0);
        assertEquals(3, dp("media_times_progress", "minHeight"), 0);
        assertEquals(3, dp("media_times_progress", "maxHeight"), 0);
        assertEquals(3, dp("media_times_progress", "layout_marginStart"), 0);
        assertEquals(3, dp("media_times_progress", "layout_marginEnd"), 0);
        assertEquals("center_vertical",
                given("media_hud.xml", "media_times_progress", "layout_gravity"));
        assertEquals("1000", given("media_hud.xml", "media_times_progress", "max"));
        assertEquals("@drawable/hud_track",
                given("media_hud.xml", "media_times_progress", "progressDrawable"));
        String track = source("res/drawable/hud_track.xml");
        assertTrue(track.matches("(?s).*@android:id/background.*@color/hud_track.*"
                + "@android:id/progress.*<clip>.*@color/hud_red.*"));
        assertEquals("#4DFFFFFF", hud().get("hud_track"));
        assertEquals("#E50920", hud().get("hud_red"));
    }

    /**
     * the reference layout: the two times, 15 sp, white, their letters spaced
     * as the theme of the reference layout spaces them; the round button off-white, its sign in the
     * middle.
     */
    @Test public void theTimesAreThoseOfReferenceLayout() throws Exception {
        for (String id : new String[] {"media_times_played", "media_times_length"}) {
            assertEquals(15, dp(id, "textSize"), 0);
            assertEquals("@color/hud_text", given("media_hud.xml", id, "textColor"));
            assertEquals("1", given("media_hud.xml", id, "maxLines"));
            assertEquals("@dimen/hud_time_letter_spacing",
                    given("media_hud.xml", id, "letterSpacing"));
        }
        assertEquals("@drawable/hud_play_ground",
                given("media_hud.xml", "media_hud_play", "background"));
        assertTrue(source("res/drawable/hud_play_ground.xml")
                .matches("(?s).*android:shape=\"oval\".*@color/hud_play\".*"));
        assertEquals(24, dp("media_hud_play_sign", "layout_width"), 0);
        assertEquals("center", given("media_hud.xml", "media_hud_play_sign", "layout_gravity"));
        assertEquals("@null",
                given("media_hud.xml", "media_hud_play_sign", "contentDescription"));
        String hud = source("java/tv/mooncast/receiver/MediaHud.java");
        assertTrue("the sign is not that of the reference layout: a pause while it plays, play while it"
                + " is paused", hud.contains(
                        "paused ? R.drawable.hud_play : R.drawable.hud_pause"));
        assertTrue("a paused stream is described when the sign changes", hud.contains(
                "sign.setContentDescription(paused ? resources.getString("
                        + "R.string.media_paused) : null);"));
    }

    /**
     * the reference layout: under the bar, "Audio · …" and
     * "Sous-titres · …", 29 dp high, white at 8 % with corners of 6 dp, 13 dp in, a pictogram
     * of 17 dp, 8 dp, words of 12 sp, 16 dp between the two, the two in the middle of the
     * screen: 640..987 and 1020..1280 by 962..1019 px on the plate. The three choices add quality alongside sound and captions, in one row when their
     * full-sized words fit, otherwise stacked. Their logical focus never takes an Android key.
     */
    @Test public void threeTrackChoicesGrowWithTheFontWithoutClipping() throws Exception {
        assertEquals("@integer/hud_fit_quick_orientation",
                given("media_hud.xml", "media_hud_quick", "orientation"));
        assertEquals("tv.mooncast.receiver.hud.HudQuickRow", tag("media_hud_quick"));
        for (String glyph : new String[] {"quality", "audio", "subtitles"}) {
            assertTrue(source("res/layout/media_hud.xml").contains("@drawable/hud_" + glyph));
        }
        for (String kind : new String[] {"quality", "sound", "captions"}) {
            String id = "media_hud_" + kind;
            assertEquals("tv.mooncast.receiver.hud.FocusFrame", tag(id));
            assertEquals("wrap_content", given("media_hud.xml", id, "layout_height"));
            assertEquals("wrap_content", given("media_hud.xml", id + "_words", "layout_height"));
            assertEquals(12, dp(id + "_words", "textSize"), 0);
            assertEquals("@color/hud_text", given("media_hud.xml", id + "_words", "textColor"));
        }
        String hud = source("java/tv/mooncast/receiver/MediaHud.java");
        assertTrue(hud.contains("choices.focus(focused)"));
        assertTrue(hud.contains("int titleBottom = band.getHeight()"));
        String motion = source("java/tv/mooncast/receiver/HudMotion.java");
        assertTrue("hidden band must remain measured for the minimal/full relay",
                motion.contains("visible(View.INVISIBLE)"));
    }

    @Test public void speedUsesTheSamePillAndStartsHiddenUntilAvailable() throws Exception {
        String layout = "media_hud.xml";
        assertEquals(given(layout, "media_hud_quality", "background"),
                given(layout, "media_hud_speed", "background"));
        assertEquals(given(layout, "media_hud_quality", "minHeight"),
                given(layout, "media_hud_speed", "minHeight"));
        assertEquals("gone", given(layout, "media_hud_speed", "visibility"));
        String french = source("res/values-fr/strings.xml");
        assertTrue(french.contains("<string name=\"hud_speed\">Vitesse · %1$s</string>"));
        assertTrue(french.contains("<string name=\"hud_speed_normal\">Normale</string>"));
    }

    /** The words of the indications are those of the reference layout, in English and in French. */
    @Test public void theWordsOfTheIndicationsAreThoseOfReferenceLayout() throws Exception {
        String english = source("res/values/strings.xml");
        String french = source("res/values-fr/strings.xml");
        assertTrue(english.contains("<string name=\"hud_sound\">Audio · %1$s</string>"));
        assertTrue(english.contains(
                "<string name=\"hud_captions\">Subtitles · %1$s</string>"));
        assertTrue(english.contains("<string name=\"hud_captions_off\">Off</string>"));
        assertTrue(english.contains("<string name=\"hud_captions_forced\">Forced</string>"));
        assertTrue(english.contains("<string name=\"hud_words_language\">en</string>"));
        assertTrue(french.contains("<string name=\"hud_sound\">Audio · %1$s</string>"));
        assertTrue(french.contains(
                "<string name=\"hud_captions\">Sous-titres · %1$s</string>"));
        assertTrue(french.contains("<string name=\"hud_captions_off\">Désactivés</string>"));
        assertTrue(french.contains("<string name=\"hud_captions_forced\">Forcés</string>"));
        assertTrue(french.contains("<string name=\"hud_words_language\">fr</string>"));
        // A track is named in the language of the app, not in that of the device: a device
        // in German reads the app in English, and "English", not "Englisch".
        String hud = source("java/tv/mooncast/receiver/HudChoiceRows.java");
        assertTrue(hud.contains("Locale.forLanguageTag(resources.getString(R.string.hud_words_language))"));
        assertEquals(0, count(hud, "Locale.getDefault"));
    }

    /**
     * The arrow that hides the HUD is a
     * box of 34 dp, 33 dp from the left and 21 dp from the top, its drawing of 23 dp in the
     * middle: 66..133 by 42..109 px on the plate.
     */
    @Test public void theArrowStandsWhereReferenceLayoutHasIt() throws Exception {
        assertEquals(33, dp("media_hud_top", "paddingStart"), 0);
        assertEquals(21, dp("media_hud_top", "paddingTop"), 0);
        assertEquals(21, dp("media_hud_top", "paddingBottom"), 0);
        assertEquals(34, dp("media_hud_hide", "layout_width"), 0);
        assertEquals(34, dp("media_hud_hide", "layout_height"), 0);
        assertEquals("center", given("media_hud.xml", "media_hud_hide", "scaleType"));
        assertEquals("@drawable/hud_back", given("media_hud.xml", "media_hud_hide", "src"));
        assertEquals("@drawable/hud_top_band",
                given("media_hud.xml", "media_hud_top", "background"));
    }

    /**
     * The title is set in
     * Bebas Neue leaning, white with a black shadow blurred over 7 px, on two lines at the
     * most, 40 dp from the left and 165 dp above the bottom. The 14 sp channel line sits
     * 8 dp under it and keeps its height when empty.
     */
    @Test public void theTitleIsThatOfReferenceLayout() throws Exception {
        assertEquals(40, dp("media_hud_heading", "layout_marginStart"), 0);
        assertEquals(165, dp("media_hud_heading", "layout_marginBottom"), 0);
        assertEquals("bottom|start", given("media_hud.xml", "media_hud_heading",
                "layout_gravity"));
        assertEquals("@font/bebas_neue", given("media_hud.xml", "media_hud_title", "fontFamily"));
        assertEquals("italic", given("media_hud.xml", "media_hud_title", "textStyle"));
        assertEquals("@color/hud_text", given("media_hud.xml", "media_hud_title", "textColor"));
        assertEquals("@color/hud_title_shadow",
                given("media_hud.xml", "media_hud_title", "shadowColor"));
        assertEquals("7", given("media_hud.xml", "media_hud_title", "shadowRadius"));
        assertEquals("@integer/hud_title_lines",
                given("media_hud.xml", "media_hud_title", "maxLines"));
        assertEquals("false", given("media_hud.xml", "media_hud_title", "includeFontPadding"));
        assertEquals(8, dp("media_hud_title_line", "layout_marginTop"), 0);
        assertEquals(14, dp("media_hud_title_line", "textSize"), 0);
        assertEquals("false",
                given("media_hud.xml", "media_hud_title_line", "includeFontPadding"));
        String hud = source("java/tv/mooncast/receiver/MediaHud.java");
        assertTrue("the title is not sized to 55 % of what its margin leaves",
                hud.contains("R.fraction.hud_title_width")
                        && hud.contains("- resources.getDimension(R.dimen.hud_fit_title_start)"));
        assertTrue("the title does not give way to the sign of a wait",
                hud.contains("titled(shown.hudTitle());"));
        assertTrue("the title is not sized between 28 and 58 sp",
                hud.contains("sp(R.dimen.hud_title_size_min), sp(R.dimen.hud_title_size_max)"));
    }

    @Test public void theChannelUsesTheReservedLineBelowTheTitle() throws Exception {
        String layout = "media_hud.xml";
        String line = "media_hud_title_line";
        assertEquals("@color/hud_text", given(layout, line, "textColor"));
        assertEquals("1", given(layout, line, "maxLines"));
        assertEquals("end", given(layout, line, "ellipsize"));
        assertEquals("invisible", given(layout, line, "visibility"));
        assertEquals("yes", given(layout, line, "importantForAccessibility"));
    }

    /**
     * Captions rest 14 dp above the measured play row, not at the minimum travel distance.
     * A taller stack raises both buttons and this boundary together. The HUD stays below it.
     */
    @Test public void theCaptionsStandOverTheBandOfTheHud() throws Exception {
        String screen = source("res/layout/media_activity.xml");
        int hud = screen.indexOf("<include layout=\"@layout/media_hud\" />");
        int captions = screen.indexOf("<tv.mooncast.receiver.CaptionView");
        assertTrue("the HUD is not under the captions", hud >= 0 && hud < captions);
        double row = 70 + dp("media_hud_play", "layout_height");
        float gap = Float.parseFloat(hud().get("hud_captions_above_play").replace("dp", ""));
        assertEquals(14, gap, 0);
        double clear = HudMotion.captionBottom(151, 30, gap);
        assertEquals(row + gap, clear, 0);
        for (int height : new int[] {151, 221, 310}) {
            assertEquals("captions follow a restacked band", height - 30 + gap,
                    HudMotion.captionBottom(height, 30, gap), 0);
        }
        assertTrue("captions are not kept above the band", source(
                "java/tv/mooncast/receiver/MediaOverlays.java")
                .contains("Math.round(hud.captionsBottom())"));
        // The button of the minimal HUD stands where that of the full HUD does: the captions
        // stand as high over either, not 120 dp as in the reference layout.
        assertTrue("captions are over the minimal button", clear
                >= dp("media_hud_minimal", "paddingBottom") + dp("media_hud_minimal_play",
                        "layout_height"));
        assertEquals("captions are not kept above the minimal HUD as above the full one", 2,
                count(source("java/tv/mooncast/receiver/MediaOverlays.java"),
                        "Math.round(hud.captionsBottom())"));
        // The one state of the HUD of a video that the rules give, passed as it is.
        String overlays = source("java/tv/mooncast/receiver/MediaOverlays.java");
        assertEquals(1, count(overlays, "Overlay.Hud nextHud = shown.videoHudState();"));
        assertEquals("the screen makes up the state of the HUD itself", 0,
                count(overlays, "Overlay.Hud.MINIMAL"));
        assertEquals("the title and the top arrow reserve full-HUD room", 3,
                count(overlays, "Overlay.Hud.FULL"));
        assertTrue(overlays.contains(
                "captions.clearOf(captionsBelow(taken),"));
        assertTrue(overlays.contains("return CaptionRoom.below(videoHud,"));
        assertTrue(overlays.contains("return CaptionRoom.above(videoHud,"));
    }

    /**
     * While the message that the network is lost shows, captions stand above its glass, not
     * only above the band of the HUD under it ({@code BottomPlace.captions}), and the title is
     * told of them so; the message is measured once it shows, and the captions are kept clear
     * of it then. Only the two calls of {@code captionsBelow} were held: made the band alone,
     * every test stayed green and the captions went under the message.
     */
    @Test public void theCaptionsStandAboveTheMessageThatTheNetworkIsLost() throws Exception {
        String overlays = source("java/tv/mooncast/receiver/MediaOverlays.java")
                .replaceAll("\\s+", " ");
        assertTrue(overlays.contains("private int captionsBelow(int taken) { Rect room = network.room(); "
                + "return BottomPlace.captions(taken, Boolean.TRUE.equals(network.getTag()), "
                + "message(taken) + network.getHeight() - room.top - room.bottom); }"));
        assertTrue(overlays.contains("network.addOnLayoutChangeListener((view, left, top, right, "
                + "bottom, oldLeft, oldTop, oldRight, oldBottom) -> keepCaptionsClear());"));
        assertTrue("the message is not told it shows",
                overlays.contains("fade(network, shown.networkMessage());"));
        assertTrue(overlays.contains("private static void fade(View view, boolean in) { "
                + "if (in == Boolean.TRUE.equals(view.getTag())) return; view.setTag(in);"));
    }

    /**
     * the reference layout: the title stands above the captions as they stand
     * while the HUD is up, so that it is in its place from the first picture of the HUD and
     * moves only for a caption that changes under it ({@code HudTitleTest}). The captions
     * tell the HUD how high they would stand under the full HUD, whatever is up, and the
     * title moves by what {@link tv.mooncast.receiver.hud.HudTitle#shift} says of them.
     * Before, they told where they were drawn: the HUD hidden, a caption at the foot did not
     * reach the title, which then rose 98 px once the HUD was up, behind the caption first.
     */
    @Test public void theTitleIsToldOfTheCaptionsAsTheyStandUnderTheFullHud() throws Exception {
        String view = source("java/tv/mooncast/receiver/CaptionView.java");
        assertEquals("drawing an empty caption frame does not allocate", 1,
                count(view, "new float[0]"));
        assertTrue(view.contains("drawnSoHigh(NO_HEIGHTS);"));
        assertTrue(view.contains("drawnSoHigh(frame.heightsUnder(said, hudBelow, hudAbove,"));
        assertEquals("the heights told are those of the captions drawn", 0,
                count(view, "CaptionLayout.heights("));
        assertTrue(view.matches("(?s).*void heightsUnder\\(int bottom, int top\\) \\{[^}]*"
                + "hudBelow = bottom;\\s*hudAbove = top;\\s*invalidate\\(\\);.*"));
        String overlays = source("java/tv/mooncast/receiver/MediaOverlays.java");
        assertTrue(overlays.contains("captions.heightsTo(hud::captions);"));
        assertTrue(overlays.contains(
                "captions.heightsUnder(captionsBelow(Overlay.Hud.FULL), "
                        + "above(Overlay.Hud.FULL));"));
        assertTrue("the captions are not told of the full HUD before they are drawn",
                overlays.matches("(?s).*MediaOverlays\\(View root, [^)]*\\) \\{.*"
                        + "captions = root\\.findViewById\\(R\\.id\\.media_captions\\);.*"
                        + "soundCard = root\\.findViewById\\(R\\.id\\.media_sound_card\\);"
                        + "\\s*//[^\\n]*\\s*keepCaptionsClear\\(\\);\\s*\\}.*"));
        String hud = source("java/tv/mooncast/receiver/MediaHud.java");
        assertTrue(hud.contains("((ViewGroup.MarginLayoutParams) heading.getLayoutParams()).bottomMargin,"));
        assertTrue(hud.matches("(?s).*void captions\\(float\\[\\] heights\\) \\{[^}]*"
                + "captionsHeights = heights;\\s*rise\\(\\);\\s*\\}.*"));
    }

    /**
     * A telephone that turns under a pause, the full HUD up: nothing new is laid over the
     * video. The caption boundary follows the band's measured height and motion, and the
     * title stands above the captions. On a turn, both use the HUD's new width and band
     * rather than retaining the estimates from its previous orientation.
     */
    @Test public void aTurnedScreenKeepsTheCaptionsAndTheTitleWhereTheHudNowLeavesThem()
            throws Exception {
        String overlays = source("java/tv/mooncast/receiver/MediaOverlays.java");
        assertTrue("the captions are not kept clear of the HUD as it is after a turn",
                overlays.matches("(?s).*\\bvoid sized\\(\\) \\{[^}]*"
                        + "keepCaptionsClear\\(\\);\\s*\\}.*"));
        assertTrue("the screen does not tell its overlays of a turn",
                source("java/tv/mooncast/receiver/MediaActivity.java").matches("(?s).*"
                        + "void onConfigurationChanged\\(Configuration changed\\) \\{[^}]*"
                        + "overlays\\.sized\\(\\);.*"));
        String hud = source("java/tv/mooncast/receiver/MediaHud.java");
        assertTrue("the title does not stand above the captions from its place after a turn",
                hud.matches("(?s).*private void sized\\(\\) \\{\\s*fitted\\(\\);\\s*"
                        + "rise\\(\\);.*"));
        assertTrue(hud.matches("(?s).*private void rise\\(\\) \\{[^}]*"
                + "heading\\.getLayoutParams\\(\\)\\)\\.bottomMargin[^}]*captionsHeights.*"));
    }

    /** The controls move together; only the title has its own move above captions. */
    @Test public void bothHudsMoveWithTheirVeilAndKeepTheirTitleRise() throws Exception {
        assertEquals("180", hud().get("hud_title_rise_millis"));
        String hud = source("java/tv/mooncast/receiver/MediaHud.java");
        assertTrue(hud.contains("fullMotion = new HudMotion(controls, shade, band, band::getHeight);"));
        assertTrue(hud.contains("minimalMotion = new HudMotion(minimal, shade, minimal, band::getHeight);"));
        assertTrue(hud.contains("HudMotion.shareVeil(fullMotion, minimalMotion);"));
        assertTrue(hud.contains("HudMotion.showTogether(fullMotion, minimalMotion, now.full(), now.minimal());"));
        assertTrue(hud.contains("HudMotion.showTogether(fullMotion, minimalMotion, now.full(), now.minimal());"));
        assertFalse(hud.contains("controls.setVisibility("));
        assertFalse(hud.contains("minimal.setVisibility("));
        assertEquals(1, count(hud, "setDuration("));
        assertTrue(hud.contains("setDuration(millis(R.integer.hud_title_rise_millis))"));
    }

    /**
     * the reference layout: a row at the bottom, 39 dp from the sides, a round
     * button and the line alone, 3 dp high, to the end of the row. Its button is that of the
     * full HUD, the same sign in it, and stands where the full HUD has its own, not smaller
     * and lower as in the reference layout (48 dp, 50 dp from the bottom): it jumped 21.5 dp, 43 px on
     * a Philips television, each time the full HUD came over it (the design rule of
     * 20 November 2026). The line starts 18 dp from it, as the time of the full HUD does.
     */
    @Test public void theMinimalHudStandsWhereReferenceLayoutHasIt() throws Exception {
        assertEquals("bottom", given("media_hud.xml", "media_hud_minimal", "layout_gravity"));
        assertEquals(39, dp("media_hud_minimal", "paddingStart"), 0);
        assertEquals(39, dp("media_hud_minimal", "paddingEnd"), 0);
        assertEquals(70, dp("media_hud_minimal", "paddingBottom"), 0);
        assertEquals("center_vertical", given("media_hud.xml", "media_hud_minimal", "gravity"));
        double play = dp("media_hud_minimal_play", "layout_width");
        assertEquals(51, play, 0);
        assertEquals(play, dp("media_hud_minimal_play", "layout_height"), 0);
        assertEquals(78 / 2.0, dp("media_hud_minimal", "paddingStart"), 0);
        assertEquals(39 + 51 + 18, dp("media_hud_minimal", "paddingStart") + play
                + dp("media_hud_minimal_progress", "layout_marginStart"), 0);
        assertEquals((1920 - 1842) / 2.0, dp("media_hud_minimal", "paddingEnd"), 0);
        assertEquals(3, dp("media_hud_minimal_progress", "layout_height"), 0);
        assertEquals(3, dp("media_hud_minimal_progress", "minHeight"), 0);
        assertEquals(3, dp("media_hud_minimal_progress", "maxHeight"), 0);
        assertEquals("1", given("media_hud.xml", "media_hud_minimal_progress", "layout_weight"));
        assertEquals("1000", given("media_hud.xml", "media_hud_minimal_progress", "max"));
        assertEquals("@drawable/hud_track",
                given("media_hud.xml", "media_hud_minimal_progress", "progressDrawable"));
        assertEquals("tv.mooncast.receiver.hud.FocusFrame", tag("media_hud_minimal_play"));
        assertEquals("@drawable/hud_play_ground",
                given("media_hud.xml", "media_hud_minimal_play", "background"));
        assertEquals(24, dp("media_hud_minimal_play_sign", "layout_width"), 0);
        assertEquals("center",
                given("media_hud.xml", "media_hud_minimal_play_sign", "layout_gravity"));
        assertEquals("@null",
                given("media_hud.xml", "media_hud_minimal_play_sign", "contentDescription"));
    }

    /**
     * The button of the minimal HUD is the box of the button of the full HUD, on a television
     * and on a narrow screen alike: the same size, as far from the side, as high above the
     * bottom. Nothing moves under the finger when the full HUD comes over the minimal one.
     */
    @Test public void theMinimalButtonIsTheBoxOfTheFullButton() throws Exception {
        assertEquals(given("media_hud.xml", "media_hud_play", "layout_width"),
                given("media_hud.xml", "media_hud_minimal_play", "layout_width"));
        assertEquals(given("media_hud.xml", "media_hud_play", "layout_height"),
                given("media_hud.xml", "media_hud_minimal_play", "layout_height"));
        assertEquals(given("media_hud.xml", "media_hud_band", "paddingStart"),
                given("media_hud.xml", "media_hud_minimal", "paddingStart"
                ).replace("minimal_", "band_"));
        String[] fits = {"res/values/hud_fit.xml", "res/values-w600dp/hud_fit.xml"};
        for (String fit : fits) {
            Map<String, String> values = new HashMap<>(hud());
            Matcher found = VALUE.matcher(source(fit));
            while (found.find()) values.put(found.group(1), found.group(2).trim());
            double above = number(values, "hud_band_padding_vertical")
                    + number(values, "hud_fit_quick_row_height")
                    + number(values, "hud_band_spacing");
            assertEquals(fit, above, number(values, "hud_fit_minimal_padding_bottom"), 0);
        }
        // The sizes of the reference layout the minimal HUD had for its button, its line and captions
        // over it are gone: kept, read by nothing, they said they placed it.
        for (String gone : new String[] {"hud_minimal_play_size", "hud_minimal_spacing",
                "hud_minimal_captions_bottom"}) {
            assertFalse(gone + " is still in hud.xml", hud().containsKey(gone));
        }
    }

    /** A value in dp, following a reference to another value. */
    private static double number(Map<String, String> values, String name) {
        String value = values.get(name);
        assertTrue(name + " has no value", value != null);
        if (value.startsWith("@dimen/")) return number(values, value.substring(7));
        return Double.parseDouble(value.replaceAll("(dp|sp)$", ""));
    }

    /**
     * the reference layout: the minimal HUD is drawn apart from the full one, under the
     * same veil but without its band or its words; its button turns
     * white, grows and is cut round as that of the full HUD does, for it has the focus.
     */
    @Test public void theMinimalHudMovesApartUnderTheSameVeil() throws Exception {
        String layout = source("res/layout/media_hud.xml");
        Matcher row = Pattern.compile("<LinearLayout\\s[^<>]*android:id=\"@\\+id/"
                + "media_hud_minimal\"[^<>]*>").matcher(layout);
        assertTrue(row.find());
        String before = layout.substring(0, row.start());
        assertEquals("the minimal HUD is not apart from the full one, in the HUD alone", 1,
                count(before, "<FrameLayout") - count(before, "</FrameLayout>"));
        assertTrue("the minimal HUD has a ground", !row.group().contains("android:background"));
        assertEquals("gone", given("media_hud.xml", "media_hud_minimal", "visibility"));
        String minimal = layout.substring(row.start());
        assertTrue("the minimal HUD has words or times", !minimal.contains("TextView"));
        String hud = source("java/tv/mooncast/receiver/MediaHud.java");
        assertTrue(hud.contains("HudMotion.showTogether(fullMotion, minimalMotion, now.full(), now.minimal());"));
        assertTrue(hud.contains("minimalMotion = new HudMotion(minimal, shade, minimal, band::getHeight);"));
        assertTrue(hud.contains("HudMotion.shareVeil(fullMotion, minimalMotion);"));
        assertTrue(hud.contains("minimalPlay.focusedTint("
                + "resources.getColor(R.color.hud_play_focused, null));"));
        assertTrue(hud.contains(
                "minimalPlay.focusedScale(resources.getFloat(R.dimen.hud_focus_scale));"));
        assertTrue(hud.contains("minimalPlay.setClipToOutline(true);"));
        assertTrue(hud.contains("sign(minimalSign, shown.paused);"));
        assertTrue(hud.contains("minimalProgress.setProgress(shown.thousandths);"));
    }

    /** The words a file of strings gives for {@code name}. */
    private static String string(String values, String name) throws Exception {
        Matcher said = Pattern.compile("<string name=\"" + name + "\"[^>]*>([^<]*)</string>")
                .matcher(source("res/" + values + "/strings.xml"));
        assertTrue("no " + name + " in " + values, said.find());
        return said.group(1);
    }

    /**
     * A stream without end: the HUD of a video says "En direct" in place of its length,
     * "En direct" where a finite stream has a length, and keeps its line with nothing of it
     * played. The minimal HUD keeps its line too.
     */
    @Test public void aStreamWithoutEndSaysEnDirectOverALineWithNothingPlayed() throws Exception {
        assertEquals("En direct", string("values-fr", "hud_live"));
        assertEquals("Live", string("values", "hud_live"));
        String hud = source("java/tv/mooncast/receiver/MediaHud.java");
        assertTrue(hud.contains("times = new MediaTimes(controls);"));
        assertEquals("the minimal line is hidden somewhere", 0,
                count(hud, "minimalProgress.setVisibility("));
        String times = source("java/tv/mooncast/receiver/MediaTimes.java");
        assertTrue(times.matches("(?s).*if \\(shown\\.live\\(\\)\\) \\{\\s*"
                + "length\\.setText\\(R\\.string\\.hud_live\\);\\s*"
                + "progress\\.setProgress\\(0\\);\\s*"
                + "progress\\.setVisibility\\(View\\.VISIBLE\\);.*"));
    }

    private static int count(String text, String part) {
        int found = 0;
        for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + 1)) found++;
        return found;
    }

    /** The opening tag of the view with {@code id} in the layout of the HUD. */
    private static String tag(String id) throws Exception {
        Matcher view = Pattern.compile("<([A-Za-z.]+)\\s[^<>]*android:id=\"@\\+id/" + id
                + "\"[^<>]*>").matcher(source("res/layout/media_hud.xml"));
        assertTrue("no view " + id, view.find());
        return view.group(1);
    }

    /**
     * The arrow, the button and the bar show the focus as a tile of the reference layout does
     * (FocusTile, the reference layout), and their halo, 18 dp outside them, is
     * clipped by nothing that holds them: the band of the top keeps 21 dp around the arrow
     * and the band of the bottom 30 dp around its row, 12 dp more than the bar above and
     * under it. The arrow and the bar have a blue ground with the focus; the button turns
     * white, grows by 2.5 % and is cut round; the arrow is black on a white disc.
     */
    @Test public void theArrowTheButtonAndTheBarShowTheFocusOfReferenceLayout() throws Exception {
        String frame = "tv.mooncast.receiver.hud.FocusFrame";
        assertEquals(frame, tag("media_hud_hide_tile"));
        assertEquals(frame, tag("media_hud_play"));
        assertEquals(frame, tag("media_hud_bar"));
        for (String holder : new String[] {"media_hud_top", "media_hud_band"}) {
            assertEquals("false", given("media_hud.xml", holder, "clipChildren"));
            assertEquals("false", given("media_hud.xml", holder, "clipToPadding"));
        }
        assertEquals("false", given("media_hud.xml", "media_hud_row", "clipChildren"));
        double reach = 3 * Double.parseDouble(hud().get("focus_halo_width").replace("dp", ""));
        assertTrue(dp("media_hud_top", "paddingTop") >= reach);
        assertTrue(dp("media_hud_top", "paddingStart") >= reach);
        assertTrue(dp("media_hud_band", "paddingTop")
                + (dp("media_hud_play", "layout_height") - dp("media_hud_bar", "layout_height"))
                / 2 >= reach);
        String hud = source("java/tv/mooncast/receiver/MediaHud.java");
        assertTrue(hud.contains("hideTile.focusedGround(focusGround);"));
        assertTrue(hud.contains("bar.focusedGround(focusGround);"));
        assertTrue(hud.contains("R.color.hud_focus_ground"));
        assertTrue(hud.contains(
                "play.focusedTint(resources.getColor(R.color.hud_play_focused, null));"));
        assertTrue(hud.contains("play.focusedScale(resources.getFloat(R.dimen.hud_focus_scale));"));
        assertTrue(hud.contains("play.setClipToOutline(true);"));
        assertTrue(hud.contains("onHide ? R.drawable.hud_icon_disc : 0"));
        assertTrue(hud.contains("R.color.hud_icon_focused"));
        assertTrue(source("res/drawable/hud_icon_disc.xml")
                .matches("(?s).*android:shape=\"oval\".*@color/hud_icon_focused_ground\".*"));
        assertEquals("#24228CFF", hud().get("hud_focus_ground"));
        assertEquals("#FFFFFF", hud().get("hud_play_focused"));
        assertEquals("#000000", hud().get("hud_icon_focused"));
    }

    /**
     * The wiring of the HUD that no test runs: it draws what {@link
     * tv.mooncast.receiver.media.HudLook} says, which {@code HudLookTest} runs, whole at each
     * overlay (the title, channel, sign, times and tracks of a full HUD), at each focus and
     * at a clear, veil and all. Focus changes do not restart their visibility motion.
     */
    @Test public void theHudDrawsWhatItsLookSaysWhole() throws Exception {
        String hud = source("java/tv/mooncast/receiver/MediaHud.java");
        assertEquals("the look is changed elsewhere than where it is drawn", 2,
                count(hud, "look = "));
        assertEquals(1, count(hud, "look = now;"));
        assertTrue(hud.contains("private HudLook look = HudLook.NONE;"));
        assertTrue("an overlay is not drawn whole", hud.matches("(?s).*"
                + "void show\\(Overlay shown\\) \\{\\s*choices\\.speed\\(shown\\.speed\\);\\s*"
                + "HudLook now = look\\.shown\\(shown\\);\\s*"
                + "if \\(now\\.full\\(\\)\\) \\{\\s*titled\\(shown\\.hudTitle\\(\\)\\);\\s*"
                + "channel\\(shown\\.hudChannel\\(\\)\\);\\s*"
                + "sign\\(playSign, shown\\.paused\\);\\s*times\\.show\\(shown\\);\\s*"
                + "choices\\.playing\\(shown\\.tracks\\);\\s*\\}\\s*if \\(now\\.minimal\\(\\)\\) \\{\\s*"
                + "sign\\(minimalSign, shown\\.paused\\);\\s*"
                + "minimalProgress\\.setProgress\\(shown\\.thousandths\\);\\s*\\}\\s*"
                + "apply\\(now\\);\\s*\\}.*"));
        assertTrue("a focus is not drawn whole", hud.matches("(?s).*"
                + "void focus\\(HudFocus\\.Control focused\\) \\{\\s*"
                + "apply\\(look\\.focused\\(focused\\)\\);\\s*\\}.*"));
        assertTrue(hud.contains("fullMotion.clear();"));
        assertTrue(hud.contains("minimalMotion.clear();"));
        assertTrue(hud.contains("HudMotion.showTogether(fullMotion, minimalMotion, now.full(), now.minimal());"));
        assertTrue(hud.contains("HudMotion.showTogether(fullMotion, minimalMotion, now.full(), now.minimal());"));
        assertTrue(hud.contains("minimalPlay.focused(now.minimalFocused());"));
        assertTrue(hud.contains("HudFocus.Control focused = now.fullFocus();"));
        assertTrue(hud.contains("play.focused(focused == HudFocus.Control.PLAY);"));
        assertTrue(hud.contains("bar.focused(focused == HudFocus.Control.BAR);"));
    }

    /**
     * A device asleep under a paused video stops its screen and keeps it, the focus on the
     * button: the halo rests while its frame is not seen and breathes again when it is
     * ({@link tv.mooncast.receiver.hud.HaloPulse#breathes}). Before, it woke the main thread
     * at each frame of the display for as long as the device slept.
     */
    @Test public void theHaloRestsWhileItIsNotSeen() throws Exception {
        String frame = source("java/tv/mooncast/receiver/hud/FocusFrame.java");
        assertTrue(frame.contains("public void onVisibilityAggregated(boolean isVisible) {"));
        assertTrue(frame.contains("seen = isVisible;"));
        assertTrue("a halo not seen is not made to rest", frame.matches("(?s).*"
                + "if \\(!HaloPulse\\.breathes\\(focused, seen, durationScale\\)\\) \\{\\s*"
                + "rest\\(\\);\\s*\\}.*"));
        assertTrue("a halo that rests is still called at each frame", frame.matches("(?s).*"
                + "private void rest\\(\\) \\{[^}]*breathing = false;[^}]*"
                + "Choreographer\\.getInstance\\(\\)\\.removeFrameCallback\\(breath\\);\\s*\\}.*"));
        assertTrue("the halo of a frame taken off its window does not rest", frame.matches(
                "(?s).*void onDetachedFromWindow\\(\\) \\{[^}]*seen = false;\\s*rest\\(\\);.*"));
        assertEquals("the halo is started where it is seen, and then by its breath alone", 2,
                count(frame, "postFrameCallback(breath)"));
    }

    /**
     * The wiring of the screen that no test runs: it serves the keys and the focus by
     * {@link tv.mooncast.receiver.media.HudRemote}, which {@code HudRemoteTest} and
     * {@code ViewerRemoteTest} run, telling it of each video and of each overlay, and draws
     * the focus where it says after each; each control of the HUD shows it for its own.
     */
    @Test public void theScreenServesTheRemoteAndDrawsTheFocusOnEachControl() throws Exception {
        String screen = source("java/tv/mooncast/receiver/MediaActivity.java");
        assertEquals(1, count(screen, "new HudRemote()"));
        assertEquals(0, count(screen, "new HudFocus()"));
        assertEquals(0, count(screen, "new ViewerKeys()"));
        assertTrue(screen.matches("(?s).*void onVideo\\(\\) \\{[^}]*remote\\.video\\(\\);.*"));
        assertTrue(screen.matches("(?s).*void onOverlay\\(Overlay shown\\) \\{[^}]*"
                + "remote\\.seen\\(shown\\);[^}]*overlays\\.focus\\(remote\\.focused\\(\\)\\);.*"));
        assertTrue(screen.matches("(?s).*boolean onKeyDown\\([^)]*\\) \\{.*?remote\\.pressed\\("
                + "[^}]*presenter\\.onViewer\\(order, pressed\\.heldMs\\);[^}]*"
                + "overlays\\.focus\\(remote\\.focused\\(\\)\\);.*"));
        String overlays = source("java/tv/mooncast/receiver/MediaOverlays.java");
        // Drawn on none of the controls while the side panel of the subtitles is open.
        assertTrue(overlays.contains("this.focused = focused;\n        hud.focus(drawnFocus());"));
        assertTrue(overlays.contains("return captionPanel.open() ? null : focused;"));
        String hud = source("java/tv/mooncast/receiver/MediaHud.java");
        assertTrue(hud.contains("HudFocus.Control focused = now.fullFocus();"));
        assertTrue(hud.contains("boolean onHide = focused == HudFocus.Control.HIDE;"));
        assertTrue(hud.contains("hideTile.focused(onHide);"));
        assertTrue(hud.contains("play.focused(focused == HudFocus.Control.PLAY);"));
        assertTrue(hud.contains("bar.focused(focused == HudFocus.Control.BAR);"));
        assertTrue(hud.contains("minimalPlay.focused(now.minimalFocused());"));
        assertTrue(hud.contains("hideTile = root.findViewById(R.id.media_hud_hide_tile);"));
        assertTrue(hud.contains("play = root.findViewById(R.id.media_hud_play);"));
        assertTrue(hud.contains("bar = root.findViewById(R.id.media_hud_bar);"));
        assertTrue(hud.contains(
                "minimalPlay = root.findViewById(R.id.media_hud_minimal_play);"));
    }

    /**
     * On a telephone a finger held still on the screen is a tap when it lifts, however long
     * it stayed, as on any button of Android. The GestureDetector keeps a press of more than
     * 400 ms as a long one, for itself, and tells no tap of it: such a press raised no HUD,
     * worked no button and moved nothing.
     */
    @Test public void aPressHeldLongIsATapWhenItLifts() throws Exception {
        String screen = source("java/tv/mooncast/receiver/MediaActivity.java");
        assertTrue("a press held long is no tap", screen.matches("(?s).*"
                + "taps = new GestureDetector\\(.*\\}\\);\\s*(//[^\\n]*\\s*)*"
                + "taps\\.setIsLongpressEnabled\\(false\\);.*"));
        assertEquals(0, count(screen, "onLongPress("));
    }

    /**
     * Two taps near each other are two taps, as on any button of Android. A
     * SimpleOnGestureListener is also a listener of double taps, which the GestureDetector
     * then takes: the second of two taps 40 to 300 ms apart went to it and told no tap, and
     * the round button, the arrow and the bar did nothing of it.
     */
    @Test public void aSecondTapSoonAfterTheFirstIsATapAsWell() throws Exception {
        String screen = source("java/tv/mooncast/receiver/MediaActivity.java");
        assertTrue("a second tap is kept for a double tap", screen.matches("(?s).*"
                + "taps = new GestureDetector\\(.*\\}\\);\\s*((//|taps\\.)[^\\n]*\\s*)*"
                + "taps\\.setOnDoubleTapListener\\(null\\);.*"));
        assertEquals(0, count(screen, "onDoubleTap"));
    }

    /**
     * Each size that differs on a narrow screen (res/values/hud_fit.xml, {@code HudFitTest})
     * is that of the screen as it is: the layout gives it to the view it sizes, and
     * MediaHud updates the margins at each width ({@code fitted}, called by {@code sized});
     * HudQuickRow measures its choices and reads the orientation policy. The layout's
     * divider supplies the gap in either orientation. Captions follow the measured band.
     */
    @Test public void eachSizeOfANarrowScreenIsGivenAgainAtEachWidth() throws Exception {
        String hud = source("java/tv/mooncast/receiver/MediaHud.java");
        assertTrue("the HUD is not fitted at each new width", hud.matches("(?s).*"
                + "if \\(right - left != oldRight - oldLeft\\) view\\.post\\(this::sized\\);.*"
                + "private void sized\\(\\) \\{\\s*fitted\\(\\);.*"));
        Matcher body = Pattern.compile("(?s)private void fitted\\(\\) \\{(.*?)\\n    \\}")
                .matcher(hud);
        assertTrue("no fitted()", body.find());
        String fitted = body.group(1);
        String layout = source("res/layout/media_hud.xml");
        Matcher named = Pattern.compile("name=\"(hud_fit_[a-z_]+)\"")
                .matcher(source("res/values/hud_fit.xml"));
        int names = 0;
        while (named.find()) {
            String name = named.group(1);
            names++;
            if (name.equals("hud_fit_quick_gap_height")) {
                assertTrue(source("res/drawable/hud_quick_gap.xml")
                        .contains("\"@dimen/hud_fit_quick_gap_height\""));
                assertEquals("@drawable/hud_quick_gap",
                        given("media_hud.xml", "media_hud_quick", "divider"));
            } else if (name.equals("hud_fit_quick_orientation")) {
                assertTrue(source("java/tv/mooncast/receiver/hud/HudQuickRow.java")
                        .contains("getInteger(R.integer.hud_fit_quick_orientation)"));
            } else if (name.equals("hud_fit_captions_bottom")) {
                assertTrue(source("java/tv/mooncast/receiver/HudMotion.java")
                        .contains("getDimension(R.dimen.hud_fit_captions_bottom)"));
            } else {
                assertTrue(name + " is not given again at a new width",
                        fitted.contains("R.dimen." + name + ")")
                                || fitted.contains("R.integer." + name + ")"));
                assertTrue(name + " is not given by the layout",
                        layout.contains("\"@dimen/" + name + "\"")
                                || layout.contains("\"@integer/" + name + "\""));
            }
        }
        assertEquals(10, names);
    }

    /**
     * The bar is reached half of what a finger needs beside its ends, the arrow and the
     * button within their bounds grown to it ({@code HudTouchTest}); the button is tried
     * first, the bar reached beside its end coming near it.
     */
    @Test public void theBarIsTouchedBesideItsEndsAndTheButtonBeforeIt() throws Exception {
        String hud = source("java/tv/mooncast/receiver/MediaHud.java");
        assertTrue(hud.matches("(?s).*"
                + "if \\(reaches\\(play, x, y, least, 0\\)\\) return HudTouch\\.Target\\.PLAY;"
                + "\\s*if \\(reaches\\(hideTile, x, y, least, 0\\)\\) return HudTouch\\.Target"
                + "\\.HIDE;\\s*if \\(reaches\\(bar, x, y, least, least / 2\\)\\) return "
                + "HudTouch\\.Target\\.BAR;.*"));
        // The minimal HUD has its button, which a touch reaches as that of the full HUD.
        assertTrue(hud.matches("(?s).*if \\(look\\.minimal\\(\\)\\) \\{\\s*"
                + "return reaches\\(minimalPlay, x, y, least, 0\\) \\? HudTouch\\.Target\\.PLAY"
                + "\\s*: HudTouch\\.Target\\.NOTHING;.*"));
    }

    /**
     * The button, the times and the bar stand from left to right whatever the language of
     * the device, as the minimal HUD: the line of progress then fills from the left, where
     * a touch of the bar counts from ({@code HudTouch.along}), and Right takes the focus
     * from the button to the bar beside it ({@code HudFocus}). Written from right to left,
     * the rows turned over sent a touch at a quarter of the bar to three quarters of the
     * video, including with right-to-left text.
     */
    @Test public void menusAreAboveTheCaptionSiblingAndScrollAtLargeFontSizes() throws Exception {
        String menu = source("java/tv/mooncast/receiver/HudChoices.java");
        assertTrue(menu.contains("root = view.findViewById(R.id.media_root)"));
        assertTrue(menu.contains("new ScrollView(view.getContext())"));
        assertTrue(menu.contains("root.addView(scroll,"));
        assertTrue(menu.contains("setMaxHeight") || menu.contains("root.getHeight() - dp(64)"));
    }

    @Test public void theRowsOfTheBarGoFromLeftToRightInEveryLanguage() throws Exception {
        assertEquals("ltr", given("media_hud.xml", "media_hud_row", "layoutDirection"));
        assertEquals("ltr", given("media_hud.xml", "media_hud_minimal", "layoutDirection"));
    }

    /**
     * On a telephone the arrow and the bar are touched: each has the name the reference layout gives
     * it (media_ui_hide_controls and media_ui_progress, in English and in French), for
     * whoever has the screen read out.
     */
    @Test public void theArrowAndTheBarHaveTheNamesReferenceLayoutGivesThem() throws Exception {
        assertEquals("@string/hud_hide",
                given("media_hud.xml", "media_hud_hide_tile", "contentDescription"));
        assertEquals("@string/hud_progress",
                given("media_hud.xml", "media_hud_bar", "contentDescription"));
        String english = source("res/values/strings.xml");
        String french = source("res/values-fr/strings.xml");
        assertTrue(english.contains("<string name=\"hud_hide\">Hide controls</string>"));
        assertTrue(english.contains("<string name=\"hud_progress\">Progress</string>"));
        assertTrue(french.contains("<string name=\"hud_hide\">Masquer le HUD</string>"));
        assertTrue(french.contains("<string name=\"hud_progress\">Progression</string>"));
    }
}
