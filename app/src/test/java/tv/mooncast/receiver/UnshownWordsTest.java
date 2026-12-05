package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** What the viewer reads of a screen that did not come, in the texts the app ships. */
public class UnshownWordsTest {
    private static final Unshown FROM_ANNA =
            Unshown.of(false, "Anna's iPhone", MirrorScreenAccess.CAN_BE_GRANTED);
    private static final Unshown NAMELESS =
            Unshown.of(false, null, MirrorScreenAccess.CAN_BE_GRANTED);
    private static final Unshown CODE =
            Unshown.of(true, "Anna's iPhone", MirrorScreenAccess.CAN_BE_GRANTED);
    private static final Unshown NO_PERMISSION_HERE =
            Unshown.of(false, "Anna's iPhone", MirrorScreenAccess.UNAVAILABLE);

    // ---- The toast of a television ----

    /**
     * The bubble of the design (state 39), in a line of the system: what could not be
     * shown, then to open the app. It says what is (the restart wording): nothing waits.
     */
    @Test public void theToastNamesTheSenderAndSaysToOpenTheApp() throws Exception {
        assertEquals("Stream from “Anna's iPhone” not shown. Open MoonCast.",
                UnshownWords.toast(texts("values"), FROM_ANNA));
        assertEquals("Diffusion de « Anna's iPhone » non affichée. Ouvrez MoonCast.",
                UnshownWords.toast(texts("values-fr"), FROM_ANNA));
    }

    @Test public void theToastOfASenderWithoutANameNamesNobody() throws Exception {
        assertEquals("Stream not shown. Open MoonCast.",
                UnshownWords.toast(texts("values"), NAMELESS));
        assertEquals("Diffusion non affichée. Ouvrez MoonCast.",
                UnshownWords.toast(texts("values-fr"), NAMELESS));
    }

    @Test public void theToastOfACodeSaysACode() throws Exception {
        assertEquals("Code not shown. Open MoonCast.",
                UnshownWords.toast(texts("values"), CODE));
        assertEquals("Code non affiché. Ouvrez MoonCast.",
                UnshownWords.toast(texts("values-fr"), CODE));
    }

    /** A toast cannot be pressed: it says the same as the notification, then what to do. */
    @Test public void theToastBeginsWithTheTitleOfTheNotification() throws Exception {
        for (String language : List.of("values", "values-fr")) {
            UnshownWords.Texts texts = texts(language);
            for (Unshown unshown : List.of(FROM_ANNA, NAMELESS, CODE, NO_PERMISSION_HERE)) {
                String title = UnshownWords.what(texts, unshown);
                String toast = UnshownWords.toast(texts, unshown);
                assertFalse(title.isEmpty());
                assertTrue(toast, toast.startsWith(title + ". "));
                assertTrue(toast, toast.length() > title.length() + 2);
            }
        }
    }

    // ---- The notification ----

    /** The notification of the design (state 38), short, and true: nothing waits. */
    @Test public void theNotificationIsShortAndPromisesNothing() throws Exception {
        for (String language : List.of("values", "values-fr")) {
            UnshownWords.Texts texts = texts(language);
            for (Unshown unshown : List.of(FROM_ANNA, NAMELESS, CODE, NO_PERMISSION_HERE)) {
                String title = UnshownWords.what(texts, unshown);
                String remedy = UnshownWords.remedy(texts, unshown);
                // A few words of the app's own around the name the sender gave.
                assertTrue(title, title.length() - unshown.sender.length() <= 30);
                assertFalse(title, title.endsWith("."));
                assertTrue(remedy, remedy.length() <= 70);
                for (String said : List.of(title, remedy)) {
                    assertFalse(said, said.contains("wait"));
                    assertFalse(said, said.contains("attend"));
                }
            }
        }
        assertEquals("Stream from “Anna's iPhone” not shown",
                UnshownWords.what(texts("values"), FROM_ANNA));
        assertEquals("Code non affiché", UnshownWords.what(texts("values-fr"), CODE));
    }

    @Test public void theNotificationSaysToAllowWhereThePermissionCanBeGiven() throws Exception {
        assertEquals("Open MoonCast and allow it to appear, then start again.",
                UnshownWords.remedy(texts("values"), FROM_ANNA));
        assertEquals("Ouvrez MoonCast et autorisez-le à s’afficher, puis relancez.",
                UnshownWords.remedy(texts("values-fr"), FROM_ANNA));
    }

    /** Telling to allow would lead nowhere on a device that cannot. */
    @Test public void whereItCannotTheNotificationSaysToOpenTheAppFirst() throws Exception {
        String english = UnshownWords.remedy(texts("values"), NO_PERMISSION_HERE);
        assertFalse(english, english.contains("allow"));
        assertEquals("Open MoonCast before you start AirPlay.", english);
        String french = UnshownWords.remedy(texts("values-fr"), NO_PERMISSION_HERE);
        assertFalse(french, french.contains("autoris"));
        assertEquals("Ouvrez MoonCast avant de lancer AirPlay.", french);
    }

    // ---- A "%" in a text ----

    /**
     * A translation writes "100 %" with that sign. The texts were asked of the reading of
     * the system that takes arguments, which reads each of them as a format: with a "%" in
     * a text that has no argument, the process died the moment the viewer was to be told,
     * with neither notification nor toast.
     */
    @Test public void aPercentSignInATextWithoutArgumentIsSaidAsWritten() throws Exception {
        Map<String, String> written = new HashMap<>();
        for (String name : List.of("unshown_session", "unshown_code", "unshown_allow",
                "unshown_open_first")) {
            written.put(name, name + " (0% shown), 100 % sure.");
        }
        UnshownWords.Texts texts = texts("values", written);

        assertEquals("unshown_session (0% shown), 100 % sure.",
                UnshownWords.what(texts, NAMELESS));
        assertEquals("unshown_code (0% shown), 100 % sure.", UnshownWords.what(texts, CODE));
        assertEquals("unshown_allow (0% shown), 100 % sure.",
                UnshownWords.remedy(texts, FROM_ANNA));
        assertEquals("unshown_open_first (0% shown), 100 % sure.",
                UnshownWords.remedy(texts, NO_PERMISSION_HERE));
        // The title goes into the toast as a value: it is not read as a format there either.
        assertEquals("unshown_code (0% shown), 100 % sure.. Open MoonCast.",
                UnshownWords.toast(texts, CODE));
    }

    /** The name of a sender is put into its text, and is not read as a format itself. */
    @Test public void aPercentSignInTheNameOfASenderIsSaidAsWritten() throws Exception {
        Unshown fromOdd = Unshown.of(false, "100% %s %d", MirrorScreenAccess.CAN_BE_GRANTED);
        assertEquals("Stream from “100% %s %d” not shown",
                UnshownWords.what(texts("values"), fromOdd));
    }

    /**
     * The home screen and the service hand {@code Context::getString} over as the texts.
     * The system reads a text two ways under that name, and the one that takes arguments
     * reads it as a format even when given none: the texts are asked for by their id
     * alone, so that only the other reading fits.
     */
    @Test public void theTextsAreAskedForByTheirIdAlone() throws Exception {
        assertEquals(1, UnshownWords.Texts.class.getDeclaredMethods().length);
        assertEquals(String.class,
                UnshownWords.Texts.class.getDeclaredMethod("of", int.class).getReturnType());
    }

    /** The texts of {@code src/main/res/<folder>/strings.xml}, each as it is written. */
    private static UnshownWords.Texts texts(String folder) throws Exception {
        return texts(folder, Map.of());
    }

    /**
     * The texts of {@code src/main/res/<folder>/strings.xml}, each as it is written, as
     * {@code Context.getString(int)} gives them; those of {@code retouched}, by their
     * names, as a translation might have written them instead.
     */
    private static UnshownWords.Texts texts(String folder, Map<String, String> retouched)
            throws Exception {
        // Unit tests run in the directory of the module.
        NodeList declared = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new File("src/main/res/" + folder + "/strings.xml"))
                .getElementsByTagName("string");
        Map<String, String> byName = new HashMap<>();
        for (int i = 0; i < declared.getLength(); i++) {
            Element text = (Element) declared.item(i);
            byName.put(text.getAttribute("name"), text.getTextContent());
        }
        byName.putAll(retouched);
        return id -> {
            String text = byName.get(name(id));
            assertNotNull(name(id) + " in " + folder, text);
            assertFalse("an escape this reader does not undo: " + text, text.contains("\\"));
            return text;
        };
    }

    /** The name the texts give to {@code id}. */
    private static String name(int id) {
        try {
            for (Field text : R.string.class.getFields()) {
                if (text.getInt(null) == id) return text.getName();
            }
        } catch (IllegalAccessException hidden) {
            throw new AssertionError(hidden);
        }
        throw new AssertionError("no text has the id " + id);
    }
}
