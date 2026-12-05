package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

/**
 * Regression values for the colours, sizes and timings of the cards. Each value of
 * res/values/card.xml records its source value in brackets; this test converts that value
 * according to the rules at the head of card.xml and compares it with the Android resource.
 * The file is read as it is in the sources from the app module directory.
 */
public class CardValuesTest {
    private static final Pattern PIECE = Pattern.compile(
            "<!--(.*?)-->|<(color|dimen|integer|fraction|item)\\s[^>]*name=\"([a-z_0-9]+)\""
                    + "[^>]*>([^<]+)</\\2>", Pattern.DOTALL);
    private static final Pattern SAID = Pattern.compile("\\[([^\\]]+)\\]");
    /** 1920 px across, a hundredth of it, 2 px a dp. */
    private static final BigDecimal DP_PER_CQW = new BigDecimal("9.6");
    /** No card text is smaller than 12 sp. */
    private static final BigDecimal LEAST_SP = new BigDecimal("12");

    /** A value of card.xml, the kind of resource it is, and the comment nearest above it. */
    private static final class Value {
        final String kind;
        final String text;
        final String comment;

        Value(String kind, String text, String comment) {
            this.kind = kind;
            this.text = text;
            this.comment = comment;
        }

        List<String> said() {
            List<String> said = new ArrayList<>();
            Matcher token = SAID.matcher(comment);
            while (token.find()) said.add(token.group(1));
            return said;
        }
    }

    private static Map<String, Value> values() throws Exception {
        String file = new String(Files.readAllBytes(new File("src/main/res/values/card.xml")
                .toPath()), StandardCharsets.UTF_8);
        Map<String, Value> values = new LinkedHashMap<>();
        String comment = "";
        Matcher piece = PIECE.matcher(file);
        while (piece.find()) {
            if (piece.group(1) != null) {
                comment = piece.group(1);
                continue;
            }
            Value old = values.put(piece.group(3),
                    new Value(piece.group(2), piece.group(4).trim(), comment));
            assertTrue(piece.group(3) + " is given twice", old == null);
        }
        assertTrue(values.size() > 100);
        return values;
    }

    /**
     * What a value of {@code kind}, written {@code text}, is when its line writes
     * {@code said}: the rules of the head of card.xml. Null for a colour said
     * "transparent", which is any colour of no alpha.
     */
    static String value(String kind, String text, List<String> said, String comment) {
        switch (kind) {
            case "color":
                return colour(said);
            case "dimen":
                return text.endsWith("sp") ? sp(said, comment) : dp(said);
            case "item":
                return number(said);
            case "integer":
                return millisOrDegrees(said);
            case "fraction":
                assertEquals(said.toString(), 1, said.size());
                assertTrue(said.get(0), said.get(0).endsWith("%"));
                return said.get(0);
            default:
                throw new AssertionError(kind);
        }
    }

    private static String colour(List<String> said) {
        String first = said.get(0).toLowerCase(Locale.ROOT);
        if (said.size() == 2) {
            // "#rrggbb" at "N%".
            assertTrue(first, first.matches("#[0-9a-f]{6}"));
            int alpha = new BigDecimal(percent(said.get(1))).multiply(new BigDecimal("2.55"))
                    .setScale(0, RoundingMode.HALF_UP).intValueExact();
            return String.format(Locale.ROOT, "#%02X%s", alpha,
                    first.substring(1).toUpperCase(Locale.ROOT));
        }
        assertEquals(said.toString(), 1, said.size());
        if (first.equals("white")) return "#FFFFFF";
        if (first.equals("transparent")) return null;
        assertTrue(first, first.matches("#([0-9a-f]{3,4}|[0-9a-f]{6}|[0-9a-f]{8})"));
        String hex = first.substring(1);
        if (hex.length() <= 4) {
            StringBuilder longer = new StringBuilder();
            for (char digit : hex.toCharArray()) longer.append(digit).append(digit);
            hex = longer.toString();
        }
        hex = hex.toUpperCase(Locale.ROOT);
        return hex.length() == 8 ? "#" + hex.substring(6) + hex.substring(0, 6) : "#" + hex;
    }

    private static String percent(String said) {
        assertTrue(said, said.endsWith("%"));
        return said.substring(0, said.length() - 1);
    }

    /** A size of the screen: a cqw is 9.6 dp, to the tenth; a px of CSS half a dp. */
    private static BigDecimal size(String said) {
        if (said.endsWith("cqw")) {
            return new BigDecimal(said.substring(0, said.length() - 3)).multiply(DP_PER_CQW)
                    .setScale(1, RoundingMode.HALF_UP);
        }
        if (said.endsWith("px")) {
            return new BigDecimal(said.substring(0, said.length() - 2))
                    .divide(new BigDecimal(2));
        }
        if (said.endsWith("dp")) return new BigDecimal(said.substring(0, said.length() - 2));
        throw new AssertionError("no size: " + said);
    }

    private static String dp(List<String> said) {
        assertEquals(said.toString(), 1, said.size());
        return size(said.get(0)).toPlainString() + "dp";
    }

    /** A text: as large as specified, never under 12 sp; 68 sp for a code. */
    private static String sp(List<String> said, String comment) {
        String last = said.get(said.size() - 1);
        if (last.endsWith("sp")) {
            assertTrue("an explicit text size must be marked",
                    comment.contains("explicit"));
            return last;
        }
        assertEquals(said.toString(), 1, said.size());
        return size(said.get(0)).max(LEAST_SP).toPlainString() + "sp";
    }

    /** A number as written, or the spacing of letters: a cqw of a size in cqw, in em. */
    private static String number(List<String> said) {
        if (said.size() == 1) return new BigDecimal(said.get(0)).toPlainString();
        assertEquals(said.toString(), 2, said.size());
        BigDecimal spacing = new BigDecimal(said.get(0).replace("cqw", ""));
        BigDecimal size = new BigDecimal(said.get(1).replace("cqw", ""));
        return spacing.divide(size, 3, RoundingMode.HALF_UP).toPlainString();
    }

    private static String millisOrDegrees(List<String> said) {
        assertEquals(said.toString(), 1, said.size());
        String one = said.get(0);
        if (one.endsWith("ms")) return one.substring(0, one.length() - 2);
        if (one.endsWith("deg")) return one.substring(0, one.length() - 3);
        if (one.endsWith("s")) {
            return new BigDecimal(one.substring(0, one.length() - 1))
                    .multiply(new BigDecimal(1000)).stripTrailingZeros().toPlainString();
        }
        throw new AssertionError("no time: " + one);
    }

    /** Whether {@code text} is {@code expected}, as numbers with their unit, or as colours. */
    private static void same(String name, String expected, String text) {
        if (expected == null) {
            assertTrue(name + " is not transparent", text.matches("#00[0-9A-F]{6}"));
            return;
        }
        Matcher a = Pattern.compile("(-?[0-9.]+)([a-z%]*)").matcher(expected);
        Matcher b = Pattern.compile("(-?[0-9.]+)([a-z%]*)").matcher(text);
        if (!expected.startsWith("#") && a.matches() && b.matches()) {
            assertEquals(name, a.group(2), b.group(2));
            assertEquals(name + " is " + text + ", not " + expected, 0,
                    new BigDecimal(a.group(1)).compareTo(new BigDecimal(b.group(1))));
            return;
        }
        assertEquals(name, expected, text);
    }

    @Test public void eachValueRecordsItsSourceValue() throws Exception {
        for (Map.Entry<String, Value> value : values().entrySet()) {
            String comment = value.getValue().comment;
            assertTrue(value.getKey() + " says not what its line writes",
                    !value.getValue().said().isEmpty());
        }
    }

    @Test public void eachValueIsWhatItsLineWrites() throws Exception {
        for (Map.Entry<String, Value> entry : values().entrySet()) {
            Value value = entry.getValue();
            same(entry.getKey(), value(value.kind, value.text, value.said(), value.comment),
                    value.text);
        }
    }

    /** The expected card values, expressed in their source units. */
    private static Map<String, String[]> documentedValues() {
        Map<String, String[]> values = new LinkedHashMap<>();
        // Le verre : "Dégradé à 135° : #263A4F à 77 % (c4) vers #101E2B à 87 % (de), atteint
        // à 70 % de la diagonale", "blur(26px)", "Filet : 1 px, #D6E8FF à 14 % (23)",
        // "Reflet : trait intérieur de 1 px en haut, #E9F6FF à 10 % (1a)", "Ombre : décalée
        // de 46 px vers le bas, floue de 96 px, noir à 33 %", "Coins : 2 cqw".
        values.put("card_glass_angle", new String[] {"135deg"});
        values.put("card_glass_start_blurred", new String[] {"#263a4fc4"});
        values.put("card_glass_end_blurred", new String[] {"#101e2bde"});
        values.put("card_glass_end_at", new String[] {"70%"});
        values.put("card_glass_blur", new String[] {"26px"});
        values.put("card_glass_rim", new String[] {"#d6e8ff23"});
        values.put("card_glass_rim_width", new String[] {"1px"});
        values.put("card_glass_gleam", new String[] {"#e9f6ff1a"});
        values.put("card_glass_gleam_width", new String[] {"1px"});
        values.put("card_glass_shadow_y", new String[] {"46px"});
        values.put("card_glass_shadow_blur", new String[] {"96px"});
        values.put("card_glass_shadow", new String[] {"#0005"});
        values.put("card_corner", new String[] {"2cqw"});
        // The unblurred glass uses the same gradient at 92 % and 96 % opacity.
        values.put("card_glass_start", new String[] {"#263a4f", "92%"});
        values.put("card_glass_end", new String[] {"#101e2b", "96%"});
        // Le fond de scène : "#060D19 à 31 % en haut, rien à 30 %, #061021 à 21 % à 70 %,
        // #030912 à 50 % en bas", "un voile uni #020814 à 19 %", "pour le code un second voile
        // #020817 à 33 %".
        values.put("card_scene_top", new String[] {"#060d1950"});
        values.put("card_scene_clear_above", new String[] {"transparent"});
        values.put("card_scene_clear_below", new String[] {"transparent"});
        values.put("card_scene_clear_at", new String[] {"30%"});
        values.put("card_scene_lower", new String[] {"#06102135"});
        values.put("card_scene_lower_at", new String[] {"70%"});
        values.put("card_scene_bottom", new String[] {"#03091280"});
        values.put("card_scene_veil", new String[] {"#02081430"});
        values.put("card_code_veil", new String[] {"#02081755"});
        // Tailles, in their column of cqw.
        values.put("card_width", new String[] {"40cqw"});
        values.put("card_width_wide", new String[] {"47cqw"});
        values.put("card_padding", new String[] {"3cqw"});
        values.put("card_padding_bottom", new String[] {"2.7cqw"});
        values.put("card_icon_size", new String[] {"3.8cqw"});
        values.put("card_title_size", new String[] {"2.65cqw"});
        values.put("card_title_line", new String[] {"1.12"});
        values.put("card_name_size", new String[] {"3.35cqw"});
        values.put("card_sentence_size", new String[] {"1.37cqw"});
        values.put("card_sentence_line", new String[] {"1.55"});
        values.put("card_sentence_width", new String[] {"34cqw"});
        values.put("card_status_size", new String[] {"1.1cqw"});
        values.put("card_ready_size", new String[] {"0.5cqw"});
        values.put("card_code_label_size", new String[] {"1.45cqw"});
        values.put("card_code_label_icon", new String[] {"2cqw"});
        // Pairing-code digits are 68 sp.
        values.put("card_code_digits_size", new String[] {"68sp"});
        values.put("card_button_size", new String[] {"1.18cqw"});
        values.put("card_button_height", new String[] {"3.2cqw"});
        values.put("card_button_width", new String[] {"7.5cqw"});
        values.put("card_button_corner", new String[] {"0.9cqw"});
        values.put("card_buttons_gap", new String[] {"0.85cqw"});
        values.put("card_ring_size", new String[] {"2.6cqw"});
        values.put("card_ring_stroke", new String[] {"2px"});
        values.put("card_ring_small_size", new String[] {"1.8cqw"});
        values.put("card_ring_small_stroke", new String[] {"1.5px"});
        values.put("card_audio_width", new String[] {"47cqw"});
        values.put("card_audio_padding", new String[] {"1.7cqw"});
        values.put("card_audio_corner", new String[] {"1.8cqw"});
        values.put("card_audio_left", new String[] {"5%"});
        values.put("card_audio_bottom", new String[] {"12%"});
        values.put("card_artwork_size", new String[] {"8.5cqw"});
        values.put("card_artwork_corner", new String[] {"0.85cqw"});
        values.put("card_origin_size", new String[] {"0.85cqw"});
        values.put("card_track_size", new String[] {"1.85cqw"});
        values.put("card_artist_size", new String[] {"1.15cqw"});
        values.put("card_state_size", new String[] {"1.05cqw"});
        values.put("card_round_size", new String[] {"3.2cqw"});
        values.put("card_round_sign_size", new String[] {"1.5cqw"});
        values.put("card_progress_height", new String[] {"0.22cqw"});
        values.put("card_thumb_size", new String[] {"0.75cqw"});
        values.put("card_times_size", new String[] {"0.95cqw"});
        values.put("card_network_size", new String[] {"1.4cqw"});
        values.put("card_network_sentence_size", new String[] {"1.1cqw"});
        values.put("card_network_icon_size", new String[] {"2.1cqw"});
        values.put("card_logo_height", new String[] {"26dp"});
        values.put("card_logo_left", new String[] {"4.5%"});
        values.put("card_logo_top", new String[] {"5.4%"});
        values.put("card_clock_size", new String[] {"2.45cqw"});
        values.put("card_clock_right", new String[] {"4.5%"});
        values.put("card_clock_top", new String[] {"5.3%"});
        // Couleurs.
        values.put("card_text", new String[] {"white"});
        values.put("card_icon", new String[] {"#edf6ff"});
        values.put("card_sentence", new String[] {"#c3cfdc"});
        values.put("card_status", new String[] {"#bdcbd9"});
        values.put("card_helper", new String[] {"#a5b5c7"});
        values.put("card_origin", new String[] {"#9fb1c6"});
        values.put("card_button", new String[] {"#d8e9fa", "91%"});
        values.put("card_button_text", new String[] {"#102033"});
        values.put("card_button_quiet", new String[] {"#ffffff", "3.5%"});
        values.put("card_button_quiet_text", new String[] {"#c1cedd"});
        values.put("card_round", new String[] {"#ffffff0c"});
        values.put("card_round_sign", new String[] {"#f6faff"});
        values.put("card_played", new String[] {"#dfebf8"});
        values.put("card_unplayed", new String[] {"#ffffff", "15%"});
        values.put("card_thumb", new String[] {"#edf5ff"});
        values.put("card_ring_track", new String[] {"#ffffff25"});
        values.put("card_ring_arc", new String[] {"#d9e8f8"});
        values.put("card_ready", new String[] {"#82c7a7"});
        values.put("card_artwork_empty", new String[] {"#152332"});
        values.put("card_artwork_gleam", new String[] {"#48617c", "50%"});
        values.put("card_artwork_note", new String[] {"#b5c6d8"});
        // Additional artwork values used by their rendering steps.
        values.put("card_artwork_gleam_x", new String[] {"30%"});
        values.put("card_artwork_gleam_y", new String[] {"25%"});
        values.put("card_artwork_gleam_end", new String[] {"75%"});
        values.put("card_progress_least_height", new String[] {"2px"});
        values.put("card_artist", new String[] {"#bfccdc"});
        values.put("card_state", new String[] {"#afc3d9"});
        values.put("card_times", new String[] {"#b8c8d9"});
        // Mouvements: "180 ms, opacité 0 à 1, monte de 8,6 px (4,3 dp)", "180 ms, descend de
        // 6,7 px (3,4 dp)", "rien pendant 500 ms, puis fondu de 200 ms", "un tour par seconde".
        values.put("card_enter_millis", new String[] {"180ms"});
        values.put("card_enter_rise", new String[] {"4.3dp"});
        values.put("card_leave_millis", new String[] {"180ms"});
        values.put("card_leave_fall", new String[] {"3.4dp"});
        values.put("card_wait_delay_millis", new String[] {"500ms"});
        values.put("card_wait_fade_millis", new String[] {"200ms"});
        values.put("card_ring_turn_millis", new String[] {"1s"});
        return values;
    }

    @Test public void theCardsHaveTheirDocumentedValues() throws Exception {
        Map<String, Value> values = values();
        for (Map.Entry<String, String[]> said : documentedValues().entrySet()) {
            Value value = values.get(said.getKey());
            assertNotNull(said.getKey() + " is missing", value);
            List<String> words = new ArrayList<>(List.of(said.getValue()));
            String comment = said.getKey().equals("card_code_digits_size") ? "explicit" : "";
            same(said.getKey(), value(value.kind, value.text, words, comment), value.text);
        }
    }

    /** A card text is never under 12 sp. */
    @Test public void noTextIsUnderTwelveSp() throws Exception {
        for (Map.Entry<String, Value> value : values().entrySet()) {
            String text = value.getValue().text;
            if (!text.endsWith("sp")) continue;
            if (new BigDecimal(text.substring(0, text.length() - 2)).compareTo(LEAST_SP) < 0) {
                fail(value.getKey() + " is " + text);
            }
        }
    }

    /** The conversion helpers preserve the documented dimensions and colours. */
    @Test public void aCqwIsNineDpAndThreeFifths() {
        assertEquals("384.0dp", dp(List.of("40cqw")));
        assertEquals("25.4sp", sp(List.of("2.65cqw"), ""));
        assertEquals("12sp", sp(List.of("0.85cqw"), ""));
        assertEquals("0.75dp", dp(List.of("1.5px")));
        assertEquals("#C4263A4F", colour(List.of("#263a4fc4")));
        assertEquals("#55000000", colour(List.of("#0005")));
        assertEquals("#EB263A4F", colour(List.of("#263a4f", "92%")));
        assertEquals("-0.025", number(List.of("-.065cqw", "2.65cqw")));
        assertEquals("1000", millisOrDegrees(List.of("1s")));
    }
}
