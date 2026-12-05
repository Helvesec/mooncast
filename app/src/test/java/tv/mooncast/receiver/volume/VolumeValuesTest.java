package tv.mooncast.receiver.volume;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

/**
 * The volume sizes in res/values/volume.xml reuse the generous media-control scale, and each
 * is a value of the HUD
 * (res/values/hud.xml) or made of such values as its comment says. Nothing is larger than
 * the controls of the HUD, the column stands clear of its bands when it is up, and the
 * drawings take no colour but those of the HUD. The files are read as they are in the
 * sources: the test runs from the directory of the app module.
 */
public class VolumeValuesTest {
    /** A television, in dp: 1920 by 1080 px at 2 px a dp. */
    private static final double SCREEN_WIDTH = 960;
    private static final double SCREEN_HEIGHT = 540;
    /** The red of one step of the line. */
    private static final double STEP_DP = 9;
    private static final Pattern PIECE = Pattern.compile(
            "<!--(.*?)-->|<(color|dimen|integer|fraction|item)\\s[^>]*name=\"([a-z_0-9]+)\"[^>]*>"
                    + "([^<]+)</\\2>", Pattern.DOTALL);
    private static final Pattern NAME_OF_THE_HUD = Pattern.compile("\\b(hud|card)_[a-z_]+");

    /** A value as written, and the comment just above it. */
    private static final class Value {
        final String text;
        final String said;

        Value(String text, String said) {
            this.text = text;
            this.said = said;
        }
    }

    static String source(String file) throws Exception {
        return new String(Files.readAllBytes(new File("src/main/res/" + file).toPath()),
                StandardCharsets.UTF_8);
    }

    private static Map<String, Value> values(String file) throws Exception {
        return valuesIn(NARROW, file);
    }

    private static Map<String, Value> valuesIn(String folder, String file) throws Exception {
        Map<String, Value> values = new LinkedHashMap<>();
        String said = "";
        Matcher piece = PIECE.matcher(source(folder + "/" + file));
        while (piece.find()) {
            if (piece.group(1) != null) {
                said = piece.group(1);
                continue;
            }
            values.put(piece.group(3), new Value(piece.group(4).trim(), said));
            said = "";
        }
        return values;
    }

    private static Map<String, Value> volume() throws Exception {
        return values("volume.xml");
    }

    /** The values of a screen narrower than 600 dp, the first the resources have. */
    private static final String NARROW = "values";
    /** Those of a screen 600 dp wide or more, a television or a telephone on its side. */
    private static final String WIDE = "values-w600dp";

    /** A size in dp, following a reference to another size of the app. */
    private static double dp(String name) throws Exception {
        return dp(NARROW, name);
    }

    /**
     * A size in dp on the screens of {@code folder}, which gives what it has and leaves the
     * rest to the values of every screen.
     */
    private static double dp(String folder, String name) throws Exception {
        for (String file : new String[] {"volume.xml", "hud.xml", "card.xml", "hud_fit.xml"}) {
            Value value = null;
            if (new File("src/main/res/" + folder + "/" + file).exists()) {
                value = valuesIn(folder, file).get(name);
            }
            if (value == null) value = values(file).get(name);
            if (value == null) continue;
            if (value.text.startsWith("@dimen/")) {
                return dp(folder, value.text.substring("@dimen/".length()));
            }
            assertTrue(name + " is not in dp: " + value.text, value.text.endsWith("dp"));
            return Double.parseDouble(value.text.substring(0, value.text.length() - 2));
        }
        throw new AssertionError("no size " + name);
    }

    private static void refersTo(String name, String toTheHud) throws Exception {
        Value value = volume().get(name);
        assertNotNull(name + " is missing", value);
        assertEquals(name, "@dimen/" + toTheHud, value.text);
    }

    /** The button of the full HUD, and the box of its signs: not a dp more. */
    @Test public void theButtonAndItsSignAreThoseOfTheHud() throws Exception {
        refersTo("hud_volume_button_size", "hud_play_size");
        refersTo("hud_volume_sign_size", "hud_play_sign_size");
        assertEquals(51, dp("hud_volume_button_size"), 0);
        assertEquals(24, dp("hud_volume_sign_size"), 0);
    }

    @Test public void theLineIsThatOfTheHudFourTimesAsThickWithRoundEnds() throws Exception {
        assertEquals(4 * dp("hud_track_height"), dp("hud_volume_track_width"), 0);
        assertEquals(12, dp("hud_volume_track_width"), 0);
        assertEquals(dp("hud_volume_track_width") / 2, dp("hud_volume_track_corner"), 0);
    }

    @Test public void theLineIsSixteenStepsOfNineDp() throws Exception {
        assertEquals(VolumeShown.STEPS * STEP_DP, dp("hud_volume_track_height"), 0);
        assertEquals(144, dp("hud_volume_track_height"), 0);
    }

    @Test public void theColumnIsSpacedAndPlacedAsTheBandOfTheHud() throws Exception {
        refersTo("hud_volume_spacing", "hud_band_row_spacing");
        refersTo("hud_volume_margin_end", "hud_band_padding_horizontal");
        assertEquals(18, dp("hud_volume_spacing"), 0);
        assertEquals(39, dp("hud_volume_margin_end"), 0);
    }

    /** Volume controls are no larger than the other HUD controls. */
    @Test public void nothingIsLargerThanTheControlsOfTheHud() throws Exception {
        assertTrue(dp("hud_volume_button_size") <= dp("hud_play_size"));
        assertTrue(dp("hud_volume_sign_size") <= dp("hud_play_sign_size"));
        assertTrue(dp("hud_volume_track_width") < dp("hud_volume_button_size"));
    }

    /**
     * Where the column stands on a television, as the specification puts it: the line from
     * x = 889.5 to 901.5 dp and y = 163.5 to 307.5 dp, the button from x = 870 to 921 dp and
     * y = 325.5 to 376.5 dp. With the full HUD up it touches neither the band of the top
     * (0 to 76 dp) nor that of the bottom, which starts at 389 dp, and stays at least
     * hud_band_spacing above it; its right edge is where the bar of the HUD ends.
     */
    @Test public void theColumnStandsClearOfTheBandsOfTheHud() throws Exception {
        double button = dp("hud_volume_button_size");
        double height = dp("hud_volume_track_height") + dp("hud_volume_spacing") + button;
        double top = (SCREEN_HEIGHT - height) / 2;
        double bottom = top + height;
        double right = SCREEN_WIDTH - dp("hud_volume_margin_end");
        assertEquals(163.5, top, 0);
        assertEquals(376.5, bottom, 0);
        assertEquals(921, right, 0);
        assertEquals(325.5, bottom - button, 0);
        double middle = right - button / 2;
        assertEquals(889.5, middle - dp("hud_volume_track_width") / 2, 0);
        double topBand = 2 * dp("hud_top_padding_vertical") + dp("hud_icon_box");
        double bottomBand = 2 * dp("hud_band_padding_vertical") + dp("hud_play_size")
                + dp("hud_band_spacing") + dp("hud_quick_height");
        assertEquals(76, topBand, 0);
        assertEquals(389, SCREEN_HEIGHT - bottomBand, 0);
        assertTrue(top > topBand);
        assertTrue(bottom + dp("hud_band_spacing") <= SCREEN_HEIGHT - bottomBand);
        assertEquals(SCREEN_WIDTH - dp("hud_band_padding_horizontal"), right, 0);
    }

    /**
     * The room of the column on the screens of {@code folder}, from the values as they are
     * written, at 1 px a dp, made as the view makes it ({@code VolumeLayoutTest} holds that it
     * names the same values).
     */
    private static VolumeRoom.Sizes sizes(String folder) throws Exception {
        return VolumeRoom.Sizes.ofHud((float) dp(folder, "hud_top_padding_vertical"),
                (float) dp(folder, "hud_icon_box"),
                (float) dp(folder, "hud_band_padding_vertical"),
                (float) dp(folder, "hud_play_size"), (float) dp(folder, "hud_band_spacing"),
                (float) dp(folder, "hud_fit_quick_row_height"),
                (float) dp(folder, "hud_volume_button_size"),
                (float) dp(folder, "hud_volume_spacing"),
                (float) dp(folder, "hud_volume_track_height"),
                (float) dp(folder, "hud_volume_track_least_height"));
    }

    /**
     * The bands of the full HUD the column keeps clear of, 76 dp at the top and 151 at the
     * bottom, and the 11 dp it keeps from them, made of the values of the HUD as the view
     * makes them: the view wrote the sum itself, and a band counted short or a spacing of
     * nothing left every test green.
     */
    @Test public void theRoomOfTheColumnIsMadeOfTheBandsOfTheHud() throws Exception {
        VolumeRoom.Sizes sizes = sizes(WIDE);
        assertEquals(76, sizes.topBand, 0);
        assertEquals(151, sizes.bottomBand, 0);
        assertEquals(11, sizes.clearance, 0);
        assertEquals(dp("hud_volume_button_size"), sizes.button, 0);
        assertEquals(dp("hud_volume_spacing"), sizes.spacing, 0);
        assertEquals(dp("hud_volume_track_height"), sizes.line, 0);
        assertEquals(dp("hud_volume_track_least_height"), sizes.leastLine, 0);
    }

    /** No step of a shortened line is thinner than the line of the HUD. */
    @Test public void theShortestLineIsSixteenStepsOfTheLineOfTheHud() throws Exception {
        assertEquals(VolumeShown.STEPS * dp("hud_track_height"),
                dp("hud_volume_track_least_height"), 0);
    }

    /**
     * On a television the room of the column is the place above: the whole line, in the
     * middle. On a telephone on its side, 640 by 360 dp, the bottom band of the full HUD starts
     * at 209 dp: the button stands alone, 11 dp above it, and clear of the top band.
     */
    @Test public void theRoomOfTheColumnKeepsItClearOfTheBandsOnEachScreen() throws Exception {
        VolumeRoom television = VolumeRoom.of(sizes(WIDE), (float) SCREEN_HEIGHT);
        assertEquals(dp("hud_volume_track_height"), television.line, 0);
        assertEquals(0, television.shift);
        VolumeRoom telephone = VolumeRoom.of(sizes(WIDE), 360);
        assertEquals(0, telephone.line);
        double button = dp("hud_volume_button_size");
        double top = (360 - button) / 2 + telephone.shift;
        assertTrue(top + button + dp("hud_band_spacing") <= 209 + 0.5);
        assertTrue(top >= 76 + dp("hud_band_spacing"));
    }

    /**
     * Narrower than 600 dp the three choices of the full HUD stand one above the other,
     * their initial row 99 dp high instead of 29 (values/hud_fit.xml), and its band of the bottom is
     * 221 dp high before any growth for the font. The column keeps 11 dp clear of that
     * band, shortening its line when the screen cannot hold it whole.
     */
    @Test public void onANarrowScreenTheColumnKeepsClearOfTheHigherBand() throws Exception {
        VolumeRoom.Sizes narrow = sizes(NARROW);
        assertEquals(76, narrow.topBand, 0);
        assertEquals(221, narrow.bottomBand, 0);
        assertEquals(11, narrow.clearance, 0);
        VolumeRoom low = VolumeRoom.of(narrow, 500);
        double length = low.line + dp("hud_volume_spacing") + dp("hud_volume_button_size");
        assertTrue(low.line <= dp("hud_volume_track_height"));
        assertEquals(268, (500 - length) / 2 + low.shift + length, 1);
        VolumeRoom upright = VolumeRoom.of(narrow, 640);
        assertEquals(dp("hud_volume_track_height"), upright.line, 0);
        assertTrue(upright.shift <= 0);
    }

    /** Each value names a value of the HUD it is, or that it is made of. */
    @Test public void eachValueSaysWhichValueOfTheHudItComesFrom() throws Exception {
        for (Map.Entry<String, Value> value : volume().entrySet()) {
            Matcher named = NAME_OF_THE_HUD.matcher(value.getValue().said);
            assertTrue(value.getKey() + " names no value of the HUD", named.find());
            if (value.getValue().text.startsWith("@dimen/")) {
                assertTrue(value.getKey() + " does not say what it refers to",
                        value.getValue().said.contains(
                                value.getValue().text.substring("@dimen/".length())));
            }
        }
    }

    /** A value no test reads could change and nothing would say it. */
    @Test public void everyValueIsHeldHere() throws Exception {
        Set<String> held = new TreeSet<>(Set.of("hud_volume_button_size", "hud_volume_sign_size",
                "hud_volume_track_width", "hud_volume_track_height", "hud_volume_track_corner",
                "hud_volume_track_least_height",
                "hud_volume_spacing", "hud_volume_margin_end", "volume_card_track_width",
                "volume_card_track_height", "volume_card_track_corner", "volume_card_spacing"));
        assertEquals(held, new TreeSet<>(volume().keySet()));
    }

    /** "Les couleurs du HUD, aucune nouvelle." */
    @Test public void theDrawingsTakeNoColourButThoseOfTheHud() throws Exception {
        for (String file : new String[] {"drawable/hud_volume.xml", "drawable/hud_volume_off.xml",
                "drawable/hud_volume_track.xml", "drawable/hud_play_ground.xml",
                "drawable/volume_card_track.xml",
                "layout/volume_view.xml"}) {
            String drawing = source(file);
            assertTrue(file + " writes a colour of its own", !drawing.contains("\"#"));
            Matcher colour = Pattern.compile("@color/([a-z_]+)").matcher(drawing);
            while (colour.find()) {
                assertTrue(file + " takes " + colour.group(1),
                        colour.group(1).startsWith("hud_")
                                && !colour.group(1).equals("hud_play_focused"));
            }
        }
        assertTrue(source("drawable/hud_volume_track.xml").contains("@color/hud_red"));
        assertTrue(source("drawable/hud_volume_track.xml").contains("@color/hud_track"));
    }

    /**
     * Which colour goes where, and not only that the colours are the HUD's: the ground of the
     * line, white at 30 %, first, and over it the red of the steps, as in hud_track. Swapped,
     * the line would be red and its steps white, and every test above stayed green (review
     * of 18 November).
     */
    @Test public void theRedOfTheStepsRisesOverTheGroundOfTheLine() throws Exception {
        for (String file : new String[] {"drawable/hud_volume_track.xml",
                "drawable/volume_card_track.xml"}) {
            String[] items = source(file).split("<item");
            assertEquals(file, 3, items.length);
            assertTrue(file, items[1].contains("@android:id/background"));
            assertEquals(file, "hud_track", onlyColour(items[1]));
            assertTrue(file, items[2].contains("@android:id/progress"));
            assertEquals(file, "hud_red", onlyColour(items[2]));
        }
    }

    /**
     * The loudspeaker, its arc and the stroke through it are in the black of the signs of
     * play and pause, hud_play_sign; what keeps the stroke apart from the body is in the
     * colour of the button, hud_play, and nothing else is.
     */
    @Test public void eachPieceOfTheSignsHasItsColour() throws Exception {
        String[] sound = pieces(source("drawable/hud_volume.xml"));
        assertEquals(2, sound.length);
        for (String piece : sound) assertEquals(piece, "hud_play_sign", onlyColour(piece));
        String[] silent = pieces(source("drawable/hud_volume_off.xml"));
        assertEquals(3, silent.length);
        assertEquals("hud_play_sign", onlyColour(silent[0]));
        assertEquals("hud_play", onlyColour(silent[1]));
        assertEquals("hud_play_sign", onlyColour(silent[2]));
    }

    /** The paths of a vector drawable, each with what is written of it. */
    private static String[] pieces(String drawable) {
        Matcher path = Pattern.compile("<path\\s[^>]*>").matcher(drawable);
        java.util.List<String> pieces = new java.util.ArrayList<>();
        while (path.find()) pieces.add(path.group());
        return pieces.toArray(new String[0]);
    }

    /** The one colour {@code part} takes, however many times it names it. */
    private static String onlyColour(String part) {
        Set<String> colours = new TreeSet<>();
        Matcher colour = Pattern.compile("@color/([a-z_]+)").matcher(part);
        while (colour.find()) colours.add(colour.group(1));
        assertEquals(part, 1, colours.size());
        return colours.iterator().next();
    }

    /**
     * In the card of the music the line is that of the screens as much smaller as the round
     * of the card is than the button of the HUD, as high as the cover so that the card grows
     * no higher, and in the middle of the room the card keeps after its round, so that it
     * fits there and takes none from the words.
     */
    @Test public void theLineOfTheCardIsThatOfTheScreensAtTheSizeOfTheCard() throws Exception {
        assertEquals(dp("hud_volume_track_width") * dp("card_round_size") / dp("hud_play_size"),
                dp("volume_card_track_width"), 0.05);
        assertEquals(dp("volume_card_track_width") / 2, dp("volume_card_track_corner"), 0);
        refersTo("volume_card_track_height", "card_artwork_size");
        assertEquals(dp("card_audio_padding"),
                2 * dp("volume_card_spacing") + dp("volume_card_track_width"), 1e-9);
        assertTrue(dp("volume_card_track_width") < dp("card_round_size"));
        String line = source("drawable/volume_card_track.xml");
        assertEquals(source("drawable/hud_volume_track.xml").replaceAll("(?s)<!--.*?-->", "")
                        .replace("hud_volume_track_corner", "volume_card_track_corner"),
                line.replaceAll("(?s)<!--.*?-->", ""));
    }

    /** The line of the HUD, hud_track, stood upright: its red rises from the bottom. */
    @Test public void theLineIsBuiltAsThatOfTheHudStoodUpright() throws Exception {
        String line = source("drawable/hud_volume_track.xml");
        assertTrue(line.contains("android:clipOrientation=\"vertical\""));
        assertTrue(line.contains("android:gravity=\"bottom\""));
        assertEquals(2, count(line, "@dimen/hud_volume_track_corner"));
        String hud = source("drawable/hud_track.xml");
        assertTrue(hud.contains("@android:id/background") && line.contains("@android:id/background"));
        assertTrue(hud.contains("@android:id/progress") && line.contains("@android:id/progress"));
    }

    /**
     * The two signs are on the grid of the pictograms of the HUD, in the box of the signs of
     * play and pause; their loudspeaker is that of hud_audio, filled as those signs are, and
     * the sound has the arc of hud_audio.
     */
    @Test public void theSignsAreTheLoudspeakerOfTheHud() throws Exception {
        String audio = source("drawable/hud_audio.xml");
        String[] audioPaths = paths(audio);
        for (String name : new String[] {"hud_volume", "hud_volume_off"}) {
            String sign = source("drawable/" + name + ".xml");
            assertTrue(sign.contains("android:viewportWidth=\"24\""));
            assertTrue(sign.contains("android:viewportHeight=\"24\""));
            assertTrue(sign.contains("android:width=\"" + values("hud.xml")
                    .get("hud_play_sign_size").text + "\""));
            String[] paths = paths(sign);
            assertEquals(name, audioPaths[0], paths[0]);
            assertTrue(name + " has a body that is not filled",
                    sign.contains("android:fillColor=\"@color/hud_play_sign\""));
        }
        String[] sound = paths(source("drawable/hud_volume.xml"));
        assertEquals(2, sound.length);
        assertEquals(audioPaths[1], sound[1]);
        String[] silent = paths(source("drawable/hud_volume_off.xml"));
        assertEquals(3, silent.length);
        assertEquals("the stroke and what keeps it apart are not the same", silent[1], silent[2]);
    }

    private static String[] paths(String drawable) {
        Matcher path = Pattern.compile("android:pathData=\"([^\"]+)\"").matcher(drawable);
        java.util.List<String> paths = new java.util.ArrayList<>();
        while (path.find()) paths.add(path.group(1));
        return paths.toArray(new String[0]);
    }

    private static int count(String text, String part) {
        int count = 0;
        for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + 1)) count++;
        return count;
    }
}
