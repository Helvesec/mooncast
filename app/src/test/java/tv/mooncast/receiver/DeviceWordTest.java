package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

/**
 * A card names this device by its kind where the design says "la TV": a
 * telephone or a tablet is not a TV. The texts are read from the resource files as they are
 * in the sources: the test runs from the directory of the app module.
 */
public class DeviceWordTest {
    private static final Pattern STRING =
            Pattern.compile("<string name=\"([a-z_0-9]+)\"[^>]*>(.*?)</string>", Pattern.DOTALL);
    /** The texts the design wrote "la TV" in (states 4, 36 and 46). */
    private static final List<String> NAMING = Arrays.asList("home_no_network_say",
            "media_failed_clock", "music_card_silenced", "music_card_restored");
    /**
     * The words of the service of the card's remote in the settings of Android, whose French
     * names the television.
     */
    private static final String SERVICE_DESCRIPTION = "card_remote_description";

    private static Map<String, String> texts(String directory) throws Exception {
        Map<String, String> texts = new HashMap<>();
        Matcher found = STRING.matcher(new String(Files.readAllBytes(
                new File("src/main/res/" + directory + "/strings.xml").toPath()),
                StandardCharsets.UTF_8));
        while (found.find()) texts.put(found.group(1), found.group(2));
        return texts;
    }

    private static String source(String name) throws Exception {
        return new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/" + name + ".java").toPath()),
                StandardCharsets.UTF_8).replaceAll("\\s+", " ");
    }

    @Test public void aTelevisionIsTheTvWhateverItsWidth() {
        assertEquals(R.string.device_television, DeviceWord.of(DeviceKind.TELEVISION, 540));
        assertEquals(R.string.device_television, DeviceWord.of(DeviceKind.TELEVISION, 1080));
    }

    /** A handheld device is a tablet from the width Android takes for one, a telephone below. */
    @Test public void aHandheldDeviceIsATelephoneOrATabletByItsWidth() {
        assertEquals(R.string.device_telephone, DeviceWord.of(DeviceKind.HANDHELD, 360));
        assertEquals(R.string.device_telephone, DeviceWord.of(DeviceKind.HANDHELD, 599));
        assertEquals(R.string.device_tablet, DeviceWord.of(DeviceKind.HANDHELD, 600));
        assertEquals(R.string.device_tablet, DeviceWord.of(DeviceKind.HANDHELD, 800));
    }

    @Test public void theWordsSayTheDeviceWithItsArticle() throws Exception {
        Map<String, String> english = texts("values");
        Map<String, String> french = texts("values-fr");
        assertEquals("the TV", english.get("device_television"));
        assertEquals("this phone", english.get("device_telephone"));
        assertEquals("this tablet", english.get("device_tablet"));
        assertEquals("la TV", french.get("device_television"));
        assertEquals("ce téléphone", french.get("device_telephone"));
        assertEquals("cette tablette", french.get("device_tablet"));
    }

    /**
     * The texts of the design that named the TV take the device instead, in both
     * languages; on a television they say what the design says, word for word.
     */
    @Test public void theTextsThatNamedTheTvTakeTheDevice() throws Exception {
        Map<String, String> french = texts("values-fr");
        for (String language : new String[] {"values", "values-fr"}) {
            Map<String, String> texts = texts(language);
            for (String name : NAMING) {
                String text = texts.get(name);
                assertTrue(language + " " + name + ": " + text, text.contains("%1$s"));
                assertFalse(language + " " + name + ": " + text, text.contains("TV"));
            }
        }
        String tv = french.get("device_television");
        assertEquals("Connectez la TV et votre appareil au même réseau.",
                String.format(Locale.ROOT, french.get("home_no_network_say"), tv));
        assertEquals("Vérifiez la date de la TV",
                String.format(Locale.ROOT, french.get("media_failed_clock"), tv));
        assertEquals("Son coupé sur la TV",
                String.format(Locale.ROOT, french.get("music_card_silenced"), tv));
        assertEquals("Son rétabli sur la TV",
                String.format(Locale.ROOT, french.get("music_card_restored"), tv));
        assertEquals("Son coupé sur ce téléphone", String.format(Locale.ROOT,
                french.get("music_card_silenced"), french.get("device_telephone")));
    }

    /**
     * The English texts that name the device, filled in, read word for word as the French
     * are: "Sound off on the %1$s" said "Sound off on the the TV", and every test stayed green.
     */
    @Test public void theEnglishTextsSayTheDeviceWordForWord() throws Exception {
        Map<String, String> english = texts("values");
        String tv = english.get("device_television");
        String phone = english.get("device_telephone");
        String tablet = english.get("device_tablet");
        assertEquals("Sound off on the TV",
                String.format(Locale.ROOT, english.get("music_card_silenced"), tv));
        assertEquals("Sound back on the TV",
                String.format(Locale.ROOT, english.get("music_card_restored"), tv));
        assertEquals("Sound off on this phone",
                String.format(Locale.ROOT, english.get("music_card_silenced"), phone));
        assertEquals("Sound back on this phone",
                String.format(Locale.ROOT, english.get("music_card_restored"), phone));
        assertEquals("Check the date on this tablet",
                String.format(Locale.ROOT, english.get("media_failed_clock"), tablet));
        assertEquals("Check the date on the TV",
                String.format(Locale.ROOT, english.get("media_failed_clock"), tv));
        assertEquals("Connect this phone and your device to the same network.",
                String.format(Locale.ROOT, english.get("home_no_network_say"), phone));
        assertEquals("Connect the TV and your device to the same network.",
                String.format(Locale.ROOT, english.get("home_no_network_say"), tv));
    }

    /**
     * The device is told by the narrowest width of its screen, which a telephone keeps when it
     * turns: by its width of the moment, a telephone on its side, 800 dp wide, was "this
     * tablet".
     */
    @Test public void theDeviceIsToldByTheNarrowestWidthOfItsScreen() throws Exception {
        String word = source("DeviceWord");
        assertTrue(word.contains("return context.getString(of(ThisDevice.kind(context), "
                + "context.getResources().getConfiguration().smallestScreenWidthDp));"));
        assertFalse(word.contains("screenWidthDp));"));
    }

    /**
     * The card of the music keeps the word it is given, which it says when the sound is off
     * on this device or back on: without it the card said "Son coupé sur ".
     */
    @Test public void theCardOfTheMusicKeepsTheWordItIsGiven() throws Exception {
        String card = source("card/MusicCard");
        int follows = card.indexOf("public void follow(NowPlaying<Bitmap> music, "
                + "BooleanSupplier soundArrives, boolean album, String device) {");
        int next = card.indexOf("}", follows);
        assertTrue(follows > 0);
        assertTrue(card.substring(follows, next), card.substring(follows, next)
                .contains("this.device = device;"));
        assertTrue(card.contains("String state = stateText(resources, face.state, device);"));
        assertTrue(card.contains("show(stateView, state);"));
    }

    /**
     * No other text of the app names the TV: on a telephone it would be wrong. The card that
     * offers the remote of the card names the settings of the television: it is offered on a
     * television only (RemoteOffer.due), and its words are those the owner sees there. Only
     * the texts that card says ({@link RemoteWords#TEXTS}) are left out, not every name that
     * looks like theirs: a text added later elsewhere stays under the rule. So is the French description of the service in the settings
     * ({@link #SERVICE_DESCRIPTION}), by its name alone, which says "le téléviseur affiche un
     * avertissement" (the words of 20 November 2026, 15 h 55); its English says "your device"
     * and is under the rule. Android shows it under the name of the service wherever the app
     * is, a telephone too, where the offer is never made: there "le téléviseur" is wrong, and
     * the words are to be asked again of their writer.
     */
    @Test public void noOtherTextNamesTheTv() throws Exception {
        assertFalse(RemoteOffer.due(false, true, false));
        Set<String> cardOfTheRemote = namesOf(RemoteWords.TEXTS);
        assertEquals(RemoteWords.TEXTS.length, cardOfTheRemote.size());
        assertFalse(cardOfTheRemote.contains(SERVICE_DESCRIPTION));
        for (String language : new String[] {"values", "values-fr"}) {
            for (Map.Entry<String, String> text : texts(language).entrySet()) {
                if (text.getKey().equals("device_television")) continue;
                if (cardOfTheRemote.contains(text.getKey())) continue;
                if (language.equals("values-fr") && text.getKey().equals(SERVICE_DESCRIPTION)) {
                    continue;
                }
                String said = text.getValue().toLowerCase(Locale.ROOT);
                assertFalse(language + " " + text.getKey() + ": " + text.getValue(),
                        said.matches("(?s).*\\btv\\b.*") || said.contains("télévis")
                                || said.contains("televis"));
            }
        }
    }

    /** The names of the texts {@code ids}, as R.string declares them. */
    private static Set<String> namesOf(int[] ids) throws Exception {
        Set<String> names = new HashSet<>();
        for (Field field : R.string.class.getFields()) {
            int id = field.getInt(null);
            for (int wanted : ids) {
                if (wanted == id) names.add(field.getName());
            }
        }
        return names;
    }

    /** Each screen that shows one of these texts gives it the device. */
    @Test public void theCardsGiveTheTextsTheDevice() throws Exception {
        assertTrue(source("HomeCard").contains(
                "format(texts.of(R.string.home_no_network_say), device)"));
        assertTrue(source("MainActivity").contains("HomeCard.of(readiness, this::getString, "
                + "retrying, SettingScreens.network(this) != null, DeviceWord.of(this))"));
        assertTrue(source("FailureCardActivity").contains(
                "title.setText(getString(FailureWords.title(cause), DeviceWord.of(this)));"));
        String card = source("card/MusicCard");
        assertTrue(card.contains(
                "case SILENCED: return resources.getString(R.string.music_card_silenced, device);"));
        assertTrue(card.contains(
                "case RESTORED: return resources.getString(R.string.music_card_restored, device);"));
        assertTrue(source("MusicCardWindow").contains(
                "card.follow(music, keys::refreshPlayback, false, DeviceWord.of(drawn));"));
        assertTrue(source("MusicActivity").contains(
                "card.follow(music, service::soundPlaying, DeviceWord.of(this));"));
    }
}
