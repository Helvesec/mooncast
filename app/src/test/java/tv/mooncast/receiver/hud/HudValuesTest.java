package tv.mooncast.receiver.hud;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

/**
 * Regression values for the colours and sizes of the video HUD. The values are read from
 * res/values/hud.xml as it is in the sources: the test runs from the app module directory.
 */
public class HudValuesTest {
    private static final Pattern PIECE = Pattern.compile(
            "<!--(.*?)-->|<(color|dimen|integer|fraction|item)\\s[^>]*name=\"([a-z_0-9]+)\"[^>]*>"
                    + "([^<]+)</\\2>", Pattern.DOTALL);
    private static final Pattern BLANK_LINE = Pattern.compile("\\n[ \\t]*\\n");

    /** A value of hud.xml and the comment nearest above it. */
    private static final class Value {
        final String text;
        final String said;

        Value(String text, String said) {
            this.text = text;
            this.said = said;
        }
    }

    /**
     * A value as a table expects it.
     */
    private static final class Expected {
        final String text;
        Expected(String text) {
            this.text = text;
        }
    }

    private static Expected of(String text) {
        return new Expected(text);
    }

    private static String file() throws Exception {
        return new String(Files.readAllBytes(new File("src/main/res/values/hud.xml").toPath()),
                StandardCharsets.UTF_8);
    }

    private static Map<String, Value> values() throws Exception {
        return values(file());
    }

    /**
     * The values of a file of resources, each with the comment just above it or above the
     * group it closes up to: a blank line ends a group, and what follows it has said
     * nothing until a comment of its own.
     */
    private static Map<String, Value> values(String file) {
        Map<String, Value> values = new LinkedHashMap<>();
        String said = "";
        int end = 0;
        Matcher piece = PIECE.matcher(file);
        while (piece.find()) {
            if (BLANK_LINE.matcher(file.substring(end, piece.start())).find()) said = "";
            end = piece.end();
            if (piece.group(1) != null) {
                said = piece.group(1);
                continue;
            }
            Value old = values.put(piece.group(3), new Value(piece.group(4).trim(), said));
            assertTrue(piece.group(3) + " is given twice", old == null);
        }
        return values;
    }

    /** The primary video HUD values, held one by one. */
    private static Map<String, Expected> documentedValues() {
        Map<String, Expected> values = new LinkedHashMap<>();
        // "Bandeau du haut : marges 33 et 21 dp. Pictogrammes de 23 dp dans un carré de 34 dp."
        values.put("hud_top_padding_horizontal", of("33dp"));
        values.put("hud_top_padding_vertical", of("21dp"));
        values.put("hud_icon_box", of("34dp"));
        // "Titre : à 40 dp du bord, 165 dp au-dessus du bas, 55 % de la largeur. Taille
        // choisie entre 28 et 58 sp pour tenir en deux lignes."
        values.put("hud_title_start", of("40dp"));
        values.put("hud_title_bottom", of("165dp"));
        values.put("hud_title_width", of("55%"));
        values.put("hud_title_size_min", of("28sp"));
        values.put("hud_title_size_max", of("58sp"));
        values.put("hud_title_lines", of("2"));
        // The title keeps an 8 dp gap above a reserved 14 sp line beneath it.
        values.put("hud_title_spacing", of("8dp"));
        values.put("hud_title_line_size", of("14sp"));
        // "Bouton lecture : marge 39 dp. Rond blanc cassé de 51 dp (#E5E5E5, blanc pur au
        // focus). Dedans, en noir."
        values.put("hud_band_padding_horizontal", of("39dp"));
        values.put("hud_play_size", of("51dp"));
        values.put("hud_play", of("#E5E5E5"));
        values.put("hud_play_focused", of("#FFFFFF"));
        values.put("hud_play_sign", of("#000000"));
        // "Temps joué : 15 sp blanc."
        values.put("hud_text", of("#FFFFFF"));
        values.put("hud_time_size", of("15sp"));
        // "Barre : trait de 3 dp, fond blanc à 30 %, partie jouée rouge #E50920. Zone de
        // focus de 27 dp de haut."
        values.put("hud_track_height", of("3dp"));
        values.put("hud_track", of("#4DFFFFFF"));
        values.put("hud_red", of("#E50920"));
        values.put("hud_bar_height", of("27dp"));
        // "Deux boutons : 29 dp de haut, fond blanc à 8 %, 12 sp".
        values.put("hud_quick_height", of("29dp"));
        values.put("hud_quick", of("#14FFFFFF"));
        values.put("hud_quick_text_size", of("12sp"));
        // "Fond de la bande basse : dégradé du transparent au noir à 94 %, marges 39 et
        // 30 dp."
        values.put("hud_bottom_band", of("#F0000000"));
        values.put("hud_band_padding_vertical", of("30dp"));
        // "HUD minimal : le bouton rond (48 dp) et la barre rouge, à 50 dp du bas." The
        // button and the bottom are those of the full HUD since 20 November 2026.
        values.put("hud_minimal_padding_vertical", of("50dp"));
        // "un halo bleu flou autour de l'élément (#3A8DFF, trait de 6 dp flouté sur 12 dp)
        // et un liseré clair de 1,5 dp (#C4E2FF)."
        values.put("focus_halo", of("#3A8DFF"));
        values.put("focus_halo_width", of("6dp"));
        values.put("focus_halo_blur", of("12dp"));
        values.put("focus_halo_rim_width", of("1.5dp"));
        values.put("focus_halo_rim", of("#C4E2FF"));
        // "Bouton lecture au focus : grossit de 2,5 %."
        values.put("hud_focus_scale", of("1.025"));
        // "Titre qui monte au-dessus des sous-titres : 180 ms."
        values.put("hud_title_rise_millis", of("180"));
        // The full bottom band travels its height, with room for caption ink.
        values.put("hud_motion_caption_gap", of("12dp"));
        values.put("hud_enter_millis", of("300"));
        values.put("hud_leave_millis", of("250"));
        return values;
    }

    /**
     * Additional values needed to hold every video HUD resource.
     */
    private static Map<String, Expected> additionalValues() {
        Map<String, Expected> read = new LinkedHashMap<>();
        // the reference layout: black on a white disc with the focus, white at rest.
        read.put("hud_icon_focused_ground", of("#FFFFFF"));
        read.put("hud_icon_focused", of("#000000"));
        read.put("hud_icon", of("#FFFFFF"));
        // Blue #228CFF at 14 % under a control.
        read.put("hud_focus_ground", of("#24228CFF"));
        // Black at 65 % over the top band.
        read.put("hud_top_band", of("#A6000000"));
        // the reference layout.
        read.put("hud_title_shadow", of("#000000"));
        // The title box and shadow geometry.
        read.put("hud_title_height_max", of("88dp"));
        read.put("hud_title_above_captions", of("12dp"));
        // Eleven dp from the round button to the buttons under it.
        read.put("hud_band_spacing", of("11dp"));
        read.put("hud_band_row_spacing", of("18dp"));
        // A 0.5 sp tracking interval over 15 sp text.
        read.put("hud_time_letter_spacing", of("0.0333"));
        // The box hud_play and hud_pause are traced in, a unit a dp.
        read.put("hud_play_sign_size", of("24dp"));
        // The line is inset 3 dp from each end of the bar.
        read.put("hud_track_inset", of("3dp"));
        read.put("hud_track_corner", of("4dp"));
        // the reference layout.
        read.put("hud_captions_bottom", of("135dp"));
        read.put("hud_captions_above_play", of("14dp"));
        // The two buttons are 16 dp apart, with a 17 dp pictogram inside 13 dp padding.
        read.put("hud_quick_row_spacing", of("16dp"));
        read.put("hud_quick_corner", of("6dp"));
        read.put("hud_quick_padding_horizontal", of("13dp"));
        read.put("hud_quick_padding_vertical", of("6dp"));
        read.put("hud_quick_spacing", of("8dp"));
        read.put("hud_quick_glyph", of("17dp"));
        // A 0.5 sp tracking interval over 12 sp text.
        read.put("hud_quick_letter_spacing", of("0.0417"));
        // The minimal controls start 39 dp from the edge.
        read.put("hud_minimal_padding_horizontal", of("39dp"));
        // A tile with 5 dp corners and a halo with 6 dp corners.
        read.put("hud_tile_corner", of("5dp"));
        read.put("focus_halo_corner", of("6dp"));
        return read;
    }

    @Test public void theHudHasItsDocumentedValues() throws Exception {
        hasTheValues(documentedValues());
    }

    @Test public void theHudHasItsAdditionalValues() throws Exception {
        hasTheValues(additionalValues());
    }

    private static void hasTheValues(Map<String, Expected> table) throws Exception {
        Map<String, Value> values = values();
        for (Map.Entry<String, Expected> said : table.entrySet()) {
            Value value = values.get(said.getKey());
            assertNotNull(said.getKey() + " is missing", value);
            assertEquals(said.getKey(), said.getValue().text, value.text);
        }
    }

    /** Every value of the file is read, whatever its type and its name, and so held. */
    @Test public void everyValueOfTheFileIsRead() throws Exception {
        Matcher named = Pattern.compile("\\sname=\"").matcher(file());
        int names = 0;
        while (named.find()) names++;
        assertEquals(names, values().size());
    }

    /** A value no table holds could change and no test would say it. */
    @Test public void everyValueOfTheHudIsInATable() throws Exception {
        Set<String> held = new HashSet<>(documentedValues().keySet());
        for (String name : additionalValues().keySet()) {
            assertTrue(name + " is in both tables", held.add(name));
        }
        for (String name : values().keySet()) {
            assertTrue(name + " is in no table", held.contains(name));
        }
    }

    @Test public void theHaloBlursTwiceItsStroke() throws Exception {
        Map<String, Value> values = values();
        double width = dp(values.get("focus_halo_width").text);
        assertEquals(2 * width, dp(values.get("focus_halo_blur").text), 0);
    }

    /** A colour alpha is the byte Compose gives it: round(a × 255). */
    @Test public void anAlphaIsTheByteComposeGivesIt() throws Exception {
        Map<String, Value> values = values();
        assertEquals(alpha(0.30), values.get("hud_track").text.substring(1, 3));
        assertEquals(alpha(0.08), values.get("hud_quick").text.substring(1, 3));
        assertEquals(alpha(0.65), values.get("hud_top_band").text.substring(1, 3));
        assertEquals(alpha(0.94), values.get("hud_bottom_band").text.substring(1, 3));
    }

    private static String alpha(double alpha) {
        return String.format("%02X", (int) (alpha * 255 + 0.5));
    }

    private static double dp(String size) {
        assertTrue(size, size.endsWith("dp"));
        return Double.parseDouble(size.substring(0, size.length() - 2));
    }
}
