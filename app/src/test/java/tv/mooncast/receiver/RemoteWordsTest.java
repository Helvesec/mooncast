package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import tv.mooncast.receiver.HomeCard.Action;
import tv.mooncast.receiver.RemoteScreens.Choice;
import tv.mooncast.receiver.RemoteScreens.Kind;

/**
 * The card that offers remote control says the numbered steps using the words of the screen
 * opened by "Ouvrir les réglages". It names the complete path so a viewer does not have to
 * guess where the service appears in Android's Accessibility screen.
 */
public class RemoteWordsTest {
    private static final String TV = RemoteScreens.TV_SETTINGS;
    private static final String PHILIPS = RemoteScreens.PHILIPS_SETTINGS;
    /** The emulator of the bench: the screen of Accessibility, by its request. */
    static final Choice EMULATOR = new Choice(Kind.ACCESSIBILITY, RemoteScreens.ORDINARY, TV,
            TV + ".oemlink.AccessibilitySettingsActivity", TV);
    /** A Philips television: "Paramètres" of Android. */
    static final Choice PHILIPS_ANDROID = new Choice(Kind.ANDROID_SETTINGS, null, TV,
            RemoteScreens.ANDROID_SETTINGS_CLASS, PHILIPS);
    static final Choice OTHER_ANDROID = new Choice(Kind.ANDROID_SETTINGS, null, TV,
            RemoteScreens.ANDROID_SETTINGS_CLASS, "com.example.settings");
    /** The same, "Paramètres" closed: its menu "Réglages". */
    static final Choice PHILIPS_MENU = new Choice(Kind.SETTINGS, RemoteScreens.GENERAL, PHILIPS,
            PHILIPS + ".setupmenu.SetupMenuActivity", PHILIPS);
    static final Choice OTHER_SETTINGS = new Choice(Kind.SETTINGS, RemoteScreens.GENERAL,
            "com.example.settings", "com.example.settings.Home", "com.example.settings");
    static final Choice PHILIPS_NONE = new Choice(Kind.NONE, null, null, null, PHILIPS);
    static final Choice NONE = new Choice(Kind.NONE, null, null, null, null);
    /** The page of the setting itself: the image Google TV of the SDK, Vendor. */
    static final Choice PAGE = new Choice(Kind.SERVICE_PAGE, RemoteScreens.SERVICE_PAGE, TV,
            RemoteScreens.SERVICE_PAGE_CLASS, TV);

    private static final HomeCard.Texts FRENCH = texts("values-fr");
    private static final HomeCard.Texts ENGLISH = texts("values");
    private static final List<Action> LATER_OPEN =
            Arrays.asList(Action.LATER, Action.OPEN_SETTINGS);
    private static final List<Action> LATER_CONTINUE =
            Arrays.asList(Action.LATER, Action.CONTINUE);
    private static final List<Action> CONTINUE = Collections.singletonList(Action.CONTINUE);

    /** What is gained: its letter is held by RemoteWordsTableTest. */
    private static final String ENGLISH_GAIN = ENGLISH.of(R.string.home_remote_gain);
    private static final String GAIN = FRENCH.of(R.string.home_remote_gain);
    private static final List<String> PHILIPS_STEPS = Arrays.asList(
            "Ouvrez « Paramètres Android »",
            "Ouvrez « Préférences relatives à l’appareil »",
            "Ouvrez « Accessibilité », presque en bas (c’est bien là)",
            "Ouvrez « MoonCast : contrôler la musique »",
            "Choisissez « Activer », puis « OK »");
    private static final List<String> ENGLISH_PHILIPS_STEPS = Arrays.asList(
            "Open the Android settings",
            "Open the device preferences",
            "Open “Accessibility”, near the bottom (that’s the right place)",
            "Open “MoonCast: control the music”",
            "Choose “Enable”, then “OK”");
    private static final List<String> GENERAL_STEPS = Arrays.asList(
            "Ouvrez « Accessibilité » (c’est bien là)",
            "Ouvrez « MoonCast : contrôler la musique »",
            "Activez le réglage, puis choisissez « OK »");

    /** The card before any way to the settings. */
    private static HomeCard ask(HomeCard.Texts texts, Choice screen) {
        return RemoteWords.card(texts, screen, RemoteTrip.Stage.ASK);
    }

    private static void assertCard(String sentence, List<String> steps, List<Action> actions,
            HomeCard card) {
        assertEquals(HomeCard.Icon.AIRPLAY, card.icon);
        assertEquals("Contrôler la musique depuis l’accueil", card.title);
        assertEquals(sentence, card.sentence);
        assertEquals(steps, card.steps);
        assertEquals(actions, card.actions);
        assertTrue(card.wide);
        assertFalse(card.titleIsName);
    }

    /**
     * D: the emulator, whose "Ouvrir les réglages" opens the screen of Accessibility: two
     * lines, "Activer" and its OK in the second (the words of 20 November 2026, 15 h 55).
     */
    @Test public void onTheScreenOfAccessibility() {
        assertCard(GAIN + "\n\nSur l’écran de réglages « Accessibilité » qui va s’ouvrir :",
                Arrays.asList("Ouvrez « MoonCast : contrôler la musique »",
                        "Choisissez « Activer », puis « OK »"), LATER_CONTINUE,
                ask(FRENCH, EMULATOR));
        HomeCard english = ask(ENGLISH, EMULATOR);
        assertEquals("Control the music from the home screen", english.title);
        assertEquals(ENGLISH_GAIN + "\n\nOn the “Accessibility” settings screen that will open:",
                english.sentence);
        assertEquals(Arrays.asList("Open “MoonCast: control the music”",
                "Choose “Enable”, then “OK”"), english.steps);
    }

    /**
     * The page of the setting itself: what is gained, what leads
     * to the step, then the one step, "Activer" and its OK, alone: the existing line, which
     * promises no more than the page shows. What leads to it names the page by the title it
     * shows, the name of the setting, in the words posed from their table (20 November 2026,
     * evening). After a failure the card is given the list, and says it with its words of today.
     */
    @Test public void onThePageOfTheSettingOneStep() {
        assertCard(GAIN + "\n\nSur l’écran de réglages « MoonCast : contrôler la musique » qui va s’ouvrir :",
                Collections.singletonList("Choisissez « Activer », puis « OK »"), LATER_CONTINUE,
                ask(FRENCH, PAGE));
        HomeCard english = ask(ENGLISH, PAGE);
        assertEquals(ENGLISH_GAIN + "\n\nOn the “MoonCast: control the music” settings screen that will open:",
                english.sentence);
        assertEquals(Collections.singletonList("Choose “Enable”, then “OK”"), english.steps);
        assertEquals(R.string.home_remote_lead_page, RemoteWords.lead(PAGE));
        for (HomeCard.Texts texts : new HomeCard.Texts[] {FRENCH, ENGLISH}) {
            assertTrue(texts.of(R.string.home_remote_lead_page)
                    .contains(texts.of(R.string.card_remote_name)));
            assertEquals(Collections.singletonList(texts.of(R.string.home_remote_step_enable)),
                    ask(texts, PAGE).steps);
        }
        assertTrue(Arrays.stream(RemoteWords.TEXTS)
                .anyMatch(id -> id == R.string.home_remote_lead_page));
        // After a failure, the list: "pas encore" and the detour say its two lines.
        assertEquals(ask(FRENCH, EMULATOR).steps,
                RemoteWords.card(FRENCH, EMULATOR, RemoteTrip.Stage.NOT_YET).steps);
        assertEquals(2, RemoteWords.card(FRENCH, EMULATOR, RemoteTrip.Stage.DETOUR).steps.size());
        for (RemoteTrip.Stage stage : new RemoteTrip.Stage[] {RemoteTrip.Stage.ASK,
            RemoteTrip.Stage.DETOUR, RemoteTrip.Stage.NOT_YET}) {
            assertEquals(stage.toString(), LATER_CONTINUE,
                    RemoteWords.card(FRENCH, PAGE, stage).actions);
        }
    }

    /** A-Philips: the Philips televisions tried, "Paramètres" of Android, four lines. */
    @Test public void aPhilipsFromTheSettingsOfAndroid() {
        assertCard(GAIN + "\n\nSur l’écran de réglages « Paramètres » qui va s’ouvrir :",
                PHILIPS_STEPS.subList(1, 5), LATER_CONTINUE,
                ask(FRENCH, PHILIPS_ANDROID));
        HomeCard english = ask(ENGLISH, PHILIPS_ANDROID);
        assertEquals(ENGLISH_GAIN + "\n\nOn the settings screen that will open:",
                english.sentence);
        assertEquals(ENGLISH_PHILIPS_STEPS.subList(1, 5), english.steps);
    }

    /** A: "Paramètres" of Android on another television: the three lines of its settings. */
    @Test public void anotherTelevisionFromTheSettingsOfAndroid() {
        assertCard(GAIN + "\n\nSur l’écran de réglages qui va s’ouvrir :", GENERAL_STEPS,
                LATER_CONTINUE, ask(FRENCH, OTHER_ANDROID));
    }

    /** P: the menu "Réglages" of a Philips, five lines, one a screen. */
    @Test public void aPhilipsFromItsMenu() {
        assertCard(GAIN + "\n\nDans le menu « Réglages » du téléviseur qui va s’ouvrir :",
                PHILIPS_STEPS, LATER_CONTINUE, ask(FRENCH, PHILIPS_MENU));
        HomeCard english = ask(ENGLISH, PHILIPS_MENU);
        assertEquals(ENGLISH_GAIN + "\n\nIn the TV’s settings menu that will open:",
                english.sentence);
        assertEquals(ENGLISH_PHILIPS_STEPS, english.steps);
    }

    /** R: the settings of another television, three lines that promise no other word. */
    @Test public void anotherTelevisionFromItsSettings() {
        assertCard(GAIN + "\n\nDans le menu de réglages du téléviseur qui va s’ouvrir :",
                GENERAL_STEPS, LATER_CONTINUE, ask(FRENCH, OTHER_SETTINGS));
        assertEquals(Arrays.asList("Open “Accessibility” (that’s the right place)",
                "Open “MoonCast: control the music”", "Turn on the setting, then choose “OK”"),
                ask(ENGLISH, OTHER_SETTINGS).steps);
    }

    /**
     * N-Philips and N: nothing opens; the card tells which settings to open, the way from
     * them, and "Continuer". A Philips is never told to look for "Accessibilité" from its
     * menu: it is not there, and "Accès universel" is another menu.
     */
    @Test public void nothingOpensAndTheCardStillSaysTheWay() {
        assertCard(GAIN + "\n\nOuvrez le menu « Réglages » de votre téléviseur, puis :",
                PHILIPS_STEPS, CONTINUE, ask(FRENCH, PHILIPS_NONE));
        assertFalse(ask(FRENCH, PHILIPS_NONE).steps.contains(GENERAL_STEPS.get(0)));
        assertCard(GAIN + "\n\nOuvrez les réglages de votre téléviseur, puis :",
                GENERAL_STEPS, CONTINUE, ask(FRENCH, NONE));
        assertEquals(ENGLISH_GAIN + "\n\nOpen your TV’s settings, then:",
                ask(ENGLISH, NONE).sentence);
        assertEquals(ENGLISH_GAIN + "\n\nOpen your TV’s settings menu, then:",
                ask(ENGLISH, PHILIPS_NONE).sentence);
    }

    /**
     * Each line that names the service says the name Android shows, in its language, between
     * the quotes of that language; the lines of a Philips in English put no quotes around the
     * words of its first menus, none of which was seen in English; the last line of every way
     * says its OK.
     */
    @Test public void theLinesSayTheNameOfTheServiceAndOnlyTheWordsSeen() {
        for (HomeCard.Texts texts : new HomeCard.Texts[] {FRENCH, ENGLISH}) {
            String name = texts.of(R.string.card_remote_name);
            for (Choice screen : new Choice[] {EMULATOR, PHILIPS_ANDROID, OTHER_ANDROID,
                PHILIPS_MENU, OTHER_SETTINGS, PHILIPS_NONE, NONE}) {
                List<String> steps = ask(texts, screen).steps;
                assertEquals(screen.toString(), 1,
                        steps.stream().filter(step -> step.contains(name)).count());
                assertFalse(steps.toString(), steps.stream().anyMatch(step -> step.contains("%")));
                assertTrue(steps.toString(), steps.get(steps.size() - 1).contains("OK"));
            }
        }
        String frenchName = FRENCH.of(R.string.card_remote_name);
        String englishName = ENGLISH.of(R.string.card_remote_name);
        for (Choice screen : new Choice[] {EMULATOR, PHILIPS_ANDROID, PHILIPS_MENU, NONE}) {
            assertTrue(ask(FRENCH, screen).steps.stream()
                    .anyMatch(step -> step.contains("« " + frenchName + " »")));
            assertTrue(ask(ENGLISH, screen).steps.stream()
                    .anyMatch(step -> step.equals("Open “" + englishName + "”")));
        }
        assertFalse(ask(ENGLISH, PHILIPS_MENU).steps.subList(0, 2).toString().contains("“"));
        assertEquals("Ouvrez « " + frenchName + " »", ask(FRENCH, EMULATOR).steps.get(0));
    }

    /**
     * Two cards that differ by their steps alone are two cards: the screen draws the second,
     * as when a screen closed changes the way and nothing else ({@code MainActivity.render}).
     */
    @Test public void theStepsAreWhatTheCardSays() {
        HomeCard philips = ask(FRENCH, PHILIPS_MENU);
        HomeCard other = HomeCard.steps(philips.icon, philips.title, philips.sentence,
                GENERAL_STEPS, philips.warning, philips.actions);
        assertFalse(philips.equals(other));
        assertEquals(philips, HomeCard.steps(philips.icon, philips.title, philips.sentence,
                PHILIPS_STEPS, philips.warning, philips.actions));
        assertEquals(philips.hashCode(), HomeCard.steps(philips.icon, philips.title,
                philips.sentence, PHILIPS_STEPS, philips.warning, philips.actions).hashCode());
        // The same with the small line under the steps: two cards that differ by it alone.
        assertFalse(philips.equals(HomeCard.steps(philips.icon, philips.title,
                philips.sentence, PHILIPS_STEPS, null, philips.actions)));
        assertTrue(HomeMessages.card(HomeMessages.Message.NOTIFICATIONS, FRENCH,
                ForegroundPlace.Note.NONE, null, MirrorScreenAccess.Offer.NOTHING, "", EMULATOR,
                RemoteTrip.Stage.ASK).steps.isEmpty());
    }

    /**
     * F: the screen "Ouvrir les réglages" opened closed by itself, or refused to open: the card
     * says so in place of what is gained, then the next way, with its buttons. After "Paramètres"
     * of a Philips, its menu "Réglages" and its five lines; after that, the way from the menu
     * the viewer opens, and "Continuer".
     */
    @Test public void aScreenThatClosedLeadsToTheNextWay() {
        String detour = "Votre téléviseur n’ouvre pas cet écran directement : voici les étapes"
                + " pour y aller.";
        assertCard(detour + "\n\nDans le menu « Réglages » du téléviseur qui va s’ouvrir :",
                PHILIPS_STEPS, LATER_CONTINUE,
                RemoteWords.card(FRENCH, PHILIPS_MENU, RemoteTrip.Stage.DETOUR));
        assertCard(detour + "\n\nOuvrez le menu « Réglages » de votre téléviseur, puis :",
                PHILIPS_STEPS, CONTINUE,
                RemoteWords.card(FRENCH, PHILIPS_NONE, RemoteTrip.Stage.DETOUR));
        assertEquals("Your TV does not open this screen directly. Here are the steps to get"
                + " there.\n\nIn the TV’s settings menu that will open:",
                RemoteWords.card(ENGLISH, OTHER_SETTINGS, RemoteTrip.Stage.DETOUR).sentence);
    }

    /**
     * É: back from a visit, the service still off: the same steps again, "Ouvrir les
     * réglages" again.
     */
    @Test public void backTheServiceStillOffTheStepsComeAgain() {
        HomeCard again = RemoteWords.card(FRENCH, PHILIPS_ANDROID, RemoteTrip.Stage.NOT_YET);
        assertEquals("Le réglage n’est pas encore activé", again.title);
        assertEquals(FRENCH.of(R.string.home_remote_again), again.sentence);
        assertEquals(ask(FRENCH, PHILIPS_ANDROID).steps, again.steps);
        assertEquals(LATER_CONTINUE, again.actions);
        assertTrue(again.wide);
        HomeCard english = RemoteWords.card(ENGLISH, EMULATOR, RemoteTrip.Stage.NOT_YET);
        assertEquals("The setting is not turned on yet", english.title);
        assertEquals(ENGLISH.of(R.string.home_remote_again), english.sentence);
    }

    /** S: back, the service on: "Le réglage est activé", what it gives, "Continuer" alone. */
    @Test public void backTheServiceOnTheCardSaysItOnce() {
        HomeCard on = HomeMessages.card(HomeMessages.Message.REMOTE_ON, FRENCH,
                ForegroundPlace.Note.NONE, null, MirrorScreenAccess.Offer.NOTHING, "", EMULATOR,
                RemoteTrip.Stage.ASK);
        assertEquals(RemoteWords.on(FRENCH), on);
        assertEquals("Le réglage est activé", on.title);
        assertEquals(FRENCH.of(R.string.home_remote_on_say), on.sentence);
        assertEquals(CONTINUE, on.actions);
        assertTrue(on.steps.isEmpty());
        assertEquals("The setting is turned on", RemoteWords.on(ENGLISH).title);
        assertEquals(ENGLISH.of(R.string.home_remote_on_say), RemoteWords.on(ENGLISH).sentence);
        // After the card that offers it, once the service is on: no longer offered then.
        assertEquals(HomeMessages.Message.REMOTE_ON, HomeMessages.first(ForegroundPlace.Note.NONE,
                null, MirrorScreenAccess.Offer.NOTHING, false, false, true,
                java.util.EnumSet.noneOf(HomeMessages.Message.class)));
        assertEquals(HomeMessages.Message.REMOTE, HomeMessages.first(ForegroundPlace.Note.NONE,
                null, MirrorScreenAccess.Offer.NOTHING, false, true, true,
                java.util.EnumSet.noneOf(HomeMessages.Message.class)));
    }

    /**
     * Under the steps, however many, a small line says that the television will show a
     * warning of its own, in the words posed from their table (RemoteWordsTableTest): one
     * step on the page of the setting itself, two on the screen of Accessibility, four from
     * "Paramètres" of a Philips, and every other way, on the card that offers the setting, on
     * the card "pas encore" and on that of the detour. A card without steps has no such line:
     * "Le réglage est activé", and the other cards of the home screen.
     */
    @Test public void underTheStepsTheTelevisionsOwnWarningIsAnnounced() {
        String french = "Le téléviseur affichera un avertissement. MoonCast ne lit pas l’écran,"
                + " vous pouvez choisir « OK ».";
        String english = "The TV will show a warning. MoonCast doesn’t read the screen, so you"
                + " can choose “OK”.";
        assertEquals(1, ask(FRENCH, PAGE).steps.size());
        assertEquals(2, ask(FRENCH, EMULATOR).steps.size());
        assertEquals(4, ask(FRENCH, PHILIPS_ANDROID).steps.size());
        for (RemoteTrip.Stage stage : new RemoteTrip.Stage[] {RemoteTrip.Stage.ASK,
            RemoteTrip.Stage.DETOUR, RemoteTrip.Stage.NOT_YET}) {
            for (Choice screen : new Choice[] {PAGE, EMULATOR, PHILIPS_ANDROID, OTHER_ANDROID,
                PHILIPS_MENU, OTHER_SETTINGS, PHILIPS_NONE, NONE}) {
                HomeCard card = RemoteWords.card(FRENCH, screen, stage);
                assertFalse(stage + " " + screen, card.steps.isEmpty());
                assertEquals(stage + " " + screen, french, card.warning);
                assertEquals(stage + " " + screen, english,
                        RemoteWords.card(ENGLISH, screen, stage).warning);
            }
        }
        assertEquals(null, RemoteWords.on(FRENCH).warning);
        assertEquals(null, RemoteWords.on(ENGLISH).warning);
        for (HomeMessages.Message other : new HomeMessages.Message[] {
            HomeMessages.Message.REMOTE_ON, HomeMessages.Message.ALLOW,
            HomeMessages.Message.KEEP_OPEN, HomeMessages.Message.OPEN_FIRST,
            HomeMessages.Message.NOTIFICATIONS}) {
            HomeCard card = HomeMessages.card(other, FRENCH, ForegroundPlace.Note.NONE, null,
                    MirrorScreenAccess.Offer.SETTING, "adb", EMULATOR, RemoteTrip.Stage.ASK);
            assertTrue(other.toString(), card.steps.isEmpty());
            assertEquals(other.toString(), null, card.warning);
        }
        assertEquals(french, HomeMessages.card(HomeMessages.Message.REMOTE, FRENCH,
                ForegroundPlace.Note.NONE, null, MirrorScreenAccess.Offer.NOTHING, "", PAGE,
                RemoteTrip.Stage.ASK).warning);
    }

    /**
     * The button that opens a screen of the settings says so: "Ouvrir les réglages", not
     * "Autoriser", on each card of the way that opens one, and "Continuer" where none opens
     * (the words of 20 November 2026). The card of the permission keeps "Autoriser".
     */
    @Test public void theButtonThatOpensTheSettingsSaysSo() throws Exception {
        for (RemoteTrip.Stage stage : new RemoteTrip.Stage[] {RemoteTrip.Stage.ASK,
            RemoteTrip.Stage.DETOUR, RemoteTrip.Stage.NOT_YET}) {
            for (Choice screen : new Choice[] {EMULATOR, PHILIPS_ANDROID, OTHER_ANDROID,
                PHILIPS_MENU, OTHER_SETTINGS, PHILIPS_NONE, NONE}) {
                List<Action> actions = RemoteWords.card(FRENCH, screen, stage).actions;
                assertEquals(stage + " " + screen, screen.kind == Kind.NONE ? CONTINUE
                        : LATER_CONTINUE, actions);
            }
        }
        assertEquals(LATER_OPEN,
                RemoteWords.card(FRENCH, EMULATOR, RemoteTrip.Stage.DISCLOSURE).actions);
        assertEquals("Ouvrir les réglages", FRENCH.of(R.string.home_open_settings));
        assertEquals("Open the settings", ENGLISH.of(R.string.home_open_settings));
        assertEquals("Autoriser", FRENCH.of(R.string.home_allow));
        assertEquals("Allow", ENGLISH.of(R.string.home_allow));
        assertTrue(Arrays.stream(HomeMessages.TEXTS)
                .anyMatch(id -> id == R.string.home_open_settings));
        assertEquals(Arrays.asList(Action.LATER, Action.ALLOW), HomeMessages.card(
                HomeMessages.Message.ALLOW, FRENCH, ForegroundPlace.Note.NONE, null,
                MirrorScreenAccess.Offer.SETTING, "", EMULATOR, RemoteTrip.Stage.ASK).actions);
        String layout = new String(java.nio.file.Files.readAllBytes(
                new File("src/main/res/layout/home_card.xml").toPath()),
                java.nio.charset.StandardCharsets.UTF_8).replaceAll("\\s+", " ");
        assertTrue(layout.contains("android:id=\"@+id/home_open_settings\""));
        assertTrue(layout.contains("android:text=\"@string/home_open_settings\""));
        String views = new String(java.nio.file.Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/HomeCardViews.java").toPath()),
                java.nio.charset.StandardCharsets.UTF_8).replaceAll("\\s+", " ");
        assertTrue(views.contains("buttons.put(HomeCard.Action.OPEN_SETTINGS, "
                + "texts.findViewById(R.id.home_open_settings));"));
    }

    /** The disclosure is a separate card immediately before the settings can open. */
    @Test public void disclosureExplainsTheAccessibilityServiceBeforeSettings() {
        HomeCard french = RemoteWords.card(FRENCH, EMULATOR, RemoteTrip.Stage.DISCLOSURE);
        assertEquals("Utilisation du service d’accessibilité Android", french.title);
        assertEquals("Cette fonction utilise le service d’accessibilité Android. Pendant que "
                + "l’encadré de musique est affiché, MoonCast connaît les touches de la "
                + "télécommande sur lesquelles vous appuyez pour le piloter. Le reste du temps, "
                + "MoonCast connaît seulement quelle application vient de s’ouvrir, pour "
                + "reconnaître l’écran d’accueil. MoonCast ne lit ni le contenu de l’écran ni le "
                + "texte saisi. Ces informations restent sur votre téléviseur. Elles ne sont ni "
                + "conservées ni envoyées. Cette fonction est facultative et la musique fonctionne "
                + "sans elle.", french.sentence);
        assertEquals(LATER_OPEN, french.actions);
        assertTrue(french.steps.isEmpty());
        assertEquals(null, french.warning);

        HomeCard english = RemoteWords.card(ENGLISH, EMULATOR, RemoteTrip.Stage.DISCLOSURE);
        assertEquals("Use of the Android accessibility service", english.title);
        assertTrue(english.sentence.contains("which remote control buttons you press"));
        assertTrue(english.sentence.contains("which app has just opened"));
        assertTrue(english.sentence.contains("does not read screen content or typed text"));
        assertTrue(english.sentence.contains("neither stored nor sent"));
        assertTrue(english.sentence.contains("optional"));
    }

    /** Every text of the card is in both languages, the same in neither. */
    @Test public void everyTextIsInBothLanguages() {
        for (int id : RemoteWords.TEXTS) {
            assertFalse(ENGLISH.of(id), ENGLISH.of(id).equals(FRENCH.of(id)));
        }
    }

    /** The texts of {@code src/main/res/<folder>/strings.xml}, as the app reads them. */
    static HomeCard.Texts texts(String folder) {
        Map<Integer, String> byId = new HashMap<>();
        try {
            NodeList declared = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                    .parse(new File("src/main/res/" + folder + "/strings.xml"))
                    .getElementsByTagName("string");
            Map<String, String> byName = new HashMap<>();
            for (int i = 0; i < declared.getLength(); i++) {
                Element text = (Element) declared.item(i);
                byName.put(text.getAttribute("name"), text.getTextContent());
            }
            for (Field field : R.string.class.getFields()) {
                String text = byName.get(field.getName());
                if (text != null) byId.put(field.getInt(null), text);
            }
        } catch (Exception unreadable) {
            throw new AssertionError(unreadable);
        }
        return id -> {
            String text = byId.get(id);
            if (text == null) throw new AssertionError("no text " + id + " in " + folder);
            return text;
        };
    }
}
