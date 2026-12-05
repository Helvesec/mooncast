package tv.mooncast.receiver;

import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;

/**
 * The words of the card of a sound handed over by its address, states 30 to 32 of the
 * design, in both languages; which line says which state is the rule of
 * {@link tv.mooncast.receiver.media.SoundFace}. What the card then looks like is the proof
 * of the bench.
 */
public class SoundCardWordsTest {
    private static String read(String file) throws Exception {
        return new String(Files.readAllBytes(new File("src/main/" + file).toPath()),
                StandardCharsets.UTF_8);
    }

    private static void says(String language, String name, String words) throws Exception {
        String strings = read("res/" + language + "/strings.xml");
        assertTrue(language + " " + name, strings.contains(
                "<string name=\"" + name + "\">" + words + "</string>"));
    }

    @Test public void theCardSaysWhatTheDesignSays() throws Exception {
        says("values-fr", "sound_card_playing", "Lecture audio");
        says("values-fr", "music_card_paused", "En pause");
        says("values-fr", "hud_live", "En direct");
        says("values-fr", "music_card_untitled", "Audio de votre appareil");
        says("values-fr", "music_card_origin", "AirPlay · %1$s");
        says("values", "sound_card_playing", "Playing audio");
        says("values", "music_card_paused", "Paused");
        says("values", "hud_live", "Live");
        says("values", "music_card_untitled", "Audio from your device");
    }
}
