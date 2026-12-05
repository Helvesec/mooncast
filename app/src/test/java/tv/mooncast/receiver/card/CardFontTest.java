package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.EnumMap;
import java.util.Map;
import org.junit.Test;

/**
 * The cards are written in Instrument Sans, a variable font whose weights the cards pick on
 * its axis. The
 * table of {@link CardFont} records those weights, and each of them must
 * lie on the axis the font file carries. The font goes nowhere without the text of its
 * licence. Both are read from the sources: the test runs from the directory of the app
 * module.
 */
public class CardFontTest {
    private static final File FONTS = new File("src/main/res/font");
    private static final File FONT = new File(FONTS, "instrument_sans.ttf");
    private static final File LICENCES = new File("src/main/assets/licenses");
    private static final File LICENCE = new File(LICENCES, "InstrumentSans-OFL.txt");
    private static final File SOURCE = new File(LICENCES, "InstrumentSans-SOURCE.txt");

    private static ByteBuffer font() throws Exception {
        return ByteBuffer.wrap(Files.readAllBytes(FONT.toPath()));
    }

    /** Where the table {@code tag} of a TrueType font starts. */
    private static int table(ByteBuffer font, String tag) {
        assertEquals("not a TrueType font", 0x00010000, font.getInt(0));
        int tables = font.getShort(4) & 0xFFFF;
        for (int i = 0; i < tables; i++) {
            int entry = 12 + 16 * i;
            String found = new String(new byte[] {font.get(entry), font.get(entry + 1),
                    font.get(entry + 2), font.get(entry + 3)}, StandardCharsets.US_ASCII);
            if (found.equals(tag)) return font.getInt(entry + 8);
        }
        throw new AssertionError("the font has no table " + tag);
    }

    /** What the naming table says under {@code id}, as Windows reads it. */
    private static String named(ByteBuffer font, int id) {
        int table = table(font, "name");
        int records = font.getShort(table + 2) & 0xFFFF;
        int strings = table + (font.getShort(table + 4) & 0xFFFF);
        for (int r = 0; r < records; r++) {
            int record = table + 6 + 12 * r;
            if ((font.getShort(record) & 0xFFFF) != 3) continue;
            if ((font.getShort(record + 6) & 0xFFFF) != id) continue;
            byte[] text = new byte[font.getShort(record + 8) & 0xFFFF];
            font.position(strings + (font.getShort(record + 10) & 0xFFFF));
            font.get(text);
            return new String(text, StandardCharsets.UTF_16BE);
        }
        throw new AssertionError("the font names nothing under " + id);
    }

    /** The least, the default and the most of the axis {@code tag} of a variable font. */
    private static double[] axis(ByteBuffer font, String tag) {
        int table = table(font, "fvar");
        int axes = table + (font.getShort(table + 4) & 0xFFFF);
        int count = font.getShort(table + 8) & 0xFFFF;
        int size = font.getShort(table + 10) & 0xFFFF;
        for (int a = 0; a < count; a++) {
            int axis = axes + a * size;
            String found = new String(new byte[] {font.get(axis), font.get(axis + 1),
                    font.get(axis + 2), font.get(axis + 3)}, StandardCharsets.US_ASCII);
            if (!found.equals(tag)) continue;
            return new double[] {font.getInt(axis + 4) / 65536.0,
                    font.getInt(axis + 8) / 65536.0, font.getInt(axis + 12) / 65536.0};
        }
        throw new AssertionError("the font has no axis " + tag);
    }

    /** Whether the font can set its figures to one width, by the feature {@code tag}. */
    private static boolean hasFeature(ByteBuffer font, String tag) {
        int table = table(font, "GSUB");
        int features = table + (font.getShort(table + 6) & 0xFFFF);
        int count = font.getShort(features) & 0xFFFF;
        for (int f = 0; f < count; f++) {
            int record = features + 2 + 6 * f;
            String found = new String(new byte[] {font.get(record), font.get(record + 1),
                    font.get(record + 2), font.get(record + 3)}, StandardCharsets.US_ASCII);
            if (found.equals(tag)) return true;
        }
        return false;
    }

    @Test public void theFontOfTheCardsIsInstrumentSans() throws Exception {
        ByteBuffer font = font();
        assertEquals("Instrument Sans", named(font, 1));
        assertTrue(named(font, 13).contains("SIL Open Font License, Version 1.1"));
    }

    /**
     * "400 (texte), 450 (chiffres du code, bouton secondaire), 500 (heure, nom du récepteur,
     * titre audio), 550 (titre de carte), 600 (bouton), 700 (logo)."
     */
    @Test public void eachUseHasTheWeightOfTheDesign() {
        Map<CardFont, Integer> study = new EnumMap<>(CardFont.class);
        study.put(CardFont.TEXT, 400);
        study.put(CardFont.BOOK, 450);
        study.put(CardFont.MEDIUM, 500);
        study.put(CardFont.TITLE, 550);
        study.put(CardFont.BUTTON, 600);
        study.put(CardFont.LOGO, 700);
        assertEquals(study.size(), CardFont.values().length);
        for (CardFont weight : CardFont.values()) {
            assertEquals(weight.name(), study.get(weight).intValue(), weight.weight);
        }
    }

    /** "graisse de 400 à 700, largeur de 75 à 100": every weight is one the file can draw. */
    @Test public void everyWeightLiesOnTheAxisOfTheFont() throws Exception {
        double[] weights = axis(font(), "wght");
        assertEquals(400, weights[0], 0);
        assertEquals(700, weights[2], 0);
        for (CardFont weight : CardFont.values()) {
            assertTrue(weight.name(), weight.weight >= weights[0] && weight.weight <= weights[2]);
        }
        // The cards never narrow it: the width they get is its default, the widest.
        double[] widths = axis(font(), "wdth");
        assertEquals(100, widths[1], 0);
        assertEquals(100, widths[2], 0);
    }

    /** What Android is told: the CSS syntax of font-variation-settings. */
    @Test public void aWeightIsSetOnTheAxisOfTheFont() {
        assertEquals("'wght' 550", CardFont.TITLE.variation());
        assertEquals("'wght' 400", CardFont.TEXT.variation());
    }

    /**
     * A variable font draws the weight set on its axis, whatever weight its typeface is
     * told it has: each typeface built sets its own. Read from the source of CardFont.
     */
    @Test public void eachTypefaceIsBuiltOnItsWeightOfTheAxis() throws Exception {
        String source = new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/card/CardFont.java").toPath()),
                StandardCharsets.UTF_8);
        assertTrue(source.contains("new Font.Builder(resources, R.font.instrument_sans)\n"
                + "                    .setFontVariationSettings(variation())\n"
                + "                    .setWeight(weight)"));
        assertTrue(source.contains("new FontStyle(weight, FontStyle.FONT_SLANT_UPRIGHT)"));
    }

    /** "Chiffres à largeur fixe partout où un temps s'affiche". */
    @Test public void theFiguresOfATimeAreSetToOneWidth() throws Exception {
        assertEquals("'tnum'", CardFont.FIGURES_OF_ONE_WIDTH);
        assertTrue(hasFeature(font(), "tnum"));
    }

    @Test public void theFontTravelsWithTheTextOfItsLicence() throws Exception {
        String licence = new String(Files.readAllBytes(LICENCE.toPath()), StandardCharsets.UTF_8);
        assertTrue(licence.contains("The Instrument Sans Project Authors"));
        assertTrue(licence.contains("SIL OPEN FONT LICENSE Version 1.1"));
        // The whole text, its conditions and its disclaimer, not the first lines of it.
        assertTrue(licence.contains("PERMISSION & CONDITIONS"));
        assertTrue(licence.contains("DISCLAIMER"));
    }

    @Test public void theFontTravelsWithItsSource() throws Exception {
        String source = new String(Files.readAllBytes(SOURCE.toPath()), StandardCharsets.UTF_8);
        ByteBuffer file = font();
        assertTrue(source.contains("res/font/instrument_sans.ttf"));
        assertTrue(source.contains("Instrument Sans Regular, version 1.000"));
        assertEquals("Version 1.000;gftools[0.9.28]", named(file, 5));
        assertTrue(source.contains("https://github.com/Instrument/instrument-sans"));
        assertTrue(source.contains("Rodrigo Fuenzalida"));
        assertTrue(source.contains(LICENCE.getName()));
        StringBuilder print = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(
                Files.readAllBytes(FONT.toPath()))) {
            print.append(String.format("%02x", b));
        }
        assertTrue("the source gives the print of another file",
                source.contains("SHA-256 " + print + "."));
    }

    /**
     * Every font of the app has the text of its licence beside the others, named after it:
     * bebas_neue.ttf has BebasNeue-OFL.txt, instrument_sans.ttf InstrumentSans-OFL.txt.
     */
    @Test public void everyFontOfTheAppHasItsLicence() {
        String[] fonts = FONTS.list();
        assertTrue(fonts.length > 0);
        for (String font : fonts) {
            assertTrue(font, font.endsWith(".ttf"));
            StringBuilder named = new StringBuilder();
            for (String word : font.substring(0, font.length() - 4).split("_")) {
                named.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
            }
            assertTrue(font + " has no licence",
                    new File(LICENCES, named + "-OFL.txt").isFile());
        }
    }
}
