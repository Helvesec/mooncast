package tv.mooncast.receiver.hud;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import org.junit.Test;

/**
 * The title of a video is written in Bebas Neue, and the font goes
 * nowhere without its licence: the SIL Open Font License 1.1 asks that its text travel with
 * the font. Both are read from the sources; the test runs from the directory of the app
 * module.
 */
public class HudFontTest {
    private static final File FONT = new File("src/main/res/font/bebas_neue.ttf");
    private static final File LICENCE = new File("src/main/assets/licenses/BebasNeue-OFL.txt");
    private static final File SOURCE = new File("src/main/assets/licenses/BebasNeue-SOURCE.txt");

    /** What the naming table of a TrueType font says under {@code id}, as Windows reads it. */
    private static String named(ByteBuffer font, int id) {
        assertEquals("not a TrueType font", 0x00010000, font.getInt(0));
        int tables = font.getShort(4) & 0xFFFF;
        for (int i = 0; i < tables; i++) {
            int entry = 12 + 16 * i;
            String tag = new String(new byte[] {font.get(entry), font.get(entry + 1),
                    font.get(entry + 2), font.get(entry + 3)}, StandardCharsets.US_ASCII);
            if (!tag.equals("name")) continue;
            int table = font.getInt(entry + 8);
            int records = font.getShort(table + 2) & 0xFFFF;
            int strings = table + (font.getShort(table + 4) & 0xFFFF);
            for (int r = 0; r < records; r++) {
                int record = table + 6 + 12 * r;
                int platform = font.getShort(record) & 0xFFFF;
                int name = font.getShort(record + 6) & 0xFFFF;
                if (platform != 3 || name != id) continue;
                int length = font.getShort(record + 8) & 0xFFFF;
                int offset = font.getShort(record + 10) & 0xFFFF;
                byte[] text = new byte[length];
                font.position(strings + offset);
                font.get(text);
                return new String(text, StandardCharsets.UTF_16BE);
            }
        }
        throw new AssertionError("the font names nothing under " + id);
    }

    @Test public void theFontOfTheTitleIsBebasNeue() throws Exception {
        ByteBuffer font = ByteBuffer.wrap(Files.readAllBytes(FONT.toPath()));
        assertEquals("Bebas Neue", named(font, 1));
        assertTrue(named(font, 13).contains("SIL Open Font License, Version 1.1"));
    }

    @Test public void theFontTravelsWithTheTextOfItsLicence() throws Exception {
        String licence = new String(Files.readAllBytes(LICENCE.toPath()), StandardCharsets.UTF_8);
        assertTrue(licence.contains("SIL OPEN FONT LICENSE Version 1.1"));
        assertTrue(licence.contains("Dharma Type"));
        // The whole text, its conditions and its disclaimer, not the first lines of it.
        assertTrue(licence.contains("PERMISSION & CONDITIONS"));
        assertTrue(licence.contains("DISCLAIMER"));
    }

    /**
     * Where the font comes from is written beside its licence, as the credit of the landscape
     * of the lake is: its file, its version and its address, those its naming table gives,
     * and the print of the file itself, which a font changed without its source fails.
     */
    @Test public void theFontTravelsWithItsSource() throws Exception {
        String source = new String(Files.readAllBytes(SOURCE.toPath()), StandardCharsets.UTF_8);
        ByteBuffer font = ByteBuffer.wrap(Files.readAllBytes(FONT.toPath()));
        assertTrue(source.contains("res/font/bebas_neue.ttf"));
        assertTrue(source.contains("Bebas Neue Regular, version 2.000"));
        assertEquals("Version 2.000", named(font, 5));
        assertTrue(source.contains("https://github.com/dharmatype/Bebas-Neue"));
        assertTrue(named(font, 0).contains("https://github.com/dharmatype/Bebas-Neue"));
        assertTrue(source.contains("Ryoichi Tsunekawa"));
        assertEquals("Ryoichi Tsunekawa", named(font, 9));
        assertTrue(source.contains(LICENCE.getName()));
        StringBuilder print = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(
                Files.readAllBytes(FONT.toPath()))) {
            print.append(String.format("%02x", b));
        }
        assertTrue("the source gives the print of another file",
                source.contains("SHA-256 " + print + "."));
    }

    /** Each file of res/font, {@code bebas_neue.ttf}, has its text, {@code BebasNeue-OFL.txt}. */
    @Test public void everyFontOfTheAppHasItsLicence() {
        String[] fonts = FONT.getParentFile().list();
        assertTrue(fonts.length > 0);
        for (String font : fonts) {
            StringBuilder name = new StringBuilder();
            for (String word : font.substring(0, font.lastIndexOf('.')).split("_")) {
                name.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
            }
            File licence = new File(LICENCE.getParentFile(), name + "-OFL.txt");
            assertTrue(font + " travels without " + licence.getName(), licence.isFile());
        }
    }
}
