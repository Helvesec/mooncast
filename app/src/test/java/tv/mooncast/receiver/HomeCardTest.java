package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import tv.mooncast.receiver.Announcement.Record;
import tv.mooncast.receiver.HomeCard.Action;
import tv.mooncast.receiver.HomeCard.Covered;
import tv.mooncast.receiver.HomeCard.Icon;
import tv.mooncast.receiver.HomeCard.Retry;

/**
 * What the card of the home screen says in each state of the receiver, read from the French
 * texts of the app: one test a state.
 */
public class HomeCardTest {
    private static final String NAME = "Salon";
    /** How the French names a television (DeviceWord). */
    private static final String TV = "la TV";
    private static final String CHOOSE = "Choisissez Salon dans AirPlay\nou Recopie de l’écran.";
    private final Announcement announcement = new Announcement();
    private final HomeCard.Texts french = texts("values-fr");

    @Test public void journalOmitsTheAirPlayAnnouncementName() {
        String marker = "fixture airplay label";
        announced(marker, "0200000000AB@" + marker);
        assertFalse("The home card journal exposed the AirPlay name",
                HomeCard.diagnosis(listening(false, null)).contains(marker));
    }

    @Test public void journalOmitsTheSeparateRaopAnnouncementName() {
        String marker = "fixture raop label";
        announced(NAME, "0200000000AB@" + marker);
        assertFalse("The home card journal exposed the RAOP name",
                HomeCard.diagnosis(listening(false, null)).contains(marker));
    }

    @Test public void journalOmitsTheStartFailureMessage() {
        String marker = "fixture address detail";
        Readiness failed = Readiness.of(NAME, 0, 7000, marker, announcement, true, false, null);
        assertFalse("The home card journal exposed the startup exception",
                HomeCard.diagnosis(failed).contains(marker));
    }

    /** 01, prêt: the name, a green dot and "Prêt", what to choose; nothing to press. */
    @Test public void ready() {
        announced(NAME, "A1B2C3D4E5F6@" + NAME);
        HomeCard card = card(listening(false, null));
        assertNamed(card, true, "Prêt", CHOOSE);
        assertFalse(card.ring);
        assertEquals(Collections.emptyList(), card.actions);
    }

    /** 02, démarrage: the same card, "Préparation…", and the ring. */
    @Test public void starting() {
        HomeCard card = card(Readiness.of(NAME, 0, 7000, null, announcement, true, false, null));
        assertNamed(card, false, "Préparation…", CHOOSE);
        assertTrue(card.ring);
        assertEquals(Collections.emptyList(), card.actions);
    }

    /** 03, annonce: "Connexion au réseau…" until the system answered for both records. */
    @Test public void announcing() {
        announcement.begin(7000);
        HomeCard card = card(listening(false, null));
        assertNamed(card, false, "Connexion au réseau…", CHOOSE);
        assertTrue(card.ring);
        assertEquals(Collections.emptyList(), card.actions);
    }

    /** 04, aucun réseau: the wide card, the Wi-Fi, "Fermer" and "Connexion". */
    @Test public void noNetwork() {
        announced(NAME, "A1B2C3D4E5F6@" + NAME);
        Readiness now = Readiness.of(NAME, 7000, 7000, null, announcement, false, false, null);
        HomeCard card = card(now);
        assertTitled(card, Icon.WIFI, "Aucun réseau",
                "Connectez la TV et votre appareil au même réseau.");
        assertTrue(card.wide);
        assertFalse(card.ring);
        assertEquals(Arrays.asList(Action.CLOSE, Action.CONNECTION), card.actions);
        // A telephone is named as one.
        assertEquals("Connectez ce téléphone et votre appareil au même réseau.",
                HomeCard.of(now, french, false, true, "ce téléphone").sentence);
        // "Connexion" is hidden where Android has no screen for the network.
        assertEquals(Collections.singletonList(Action.CLOSE),
                HomeCard.of(now, french, false, false, TV).actions);
    }

    /** 05, annonce refusée: "AirPlay indisponible", the ring, "Réessayer"; no record, no code. */
    @Test public void notAnnounced() {
        int attempt = announcement.begin(7000);
        announcement.onRegistered(attempt, Record.SCREEN, NAME);
        announcement.onRefused(attempt, Record.SOUND, 3);
        HomeCard card = card(listening(false, null));
        assertTitled(card, Icon.AIRPLAY, "AirPlay indisponible",
                "MoonCast réessaie de se rendre visible sur le réseau.");
        assertFalse(card.wide);
        assertTrue(card.ring);
        assertEquals(Collections.singletonList(Action.RETRY), card.actions);
        // Pressed, it says "Nouvel essai…" a moment.
        assertEquals("Nouvel essai…",
                HomeCard.of(listening(false, null), french, true, true, TV).title);
        // Pressed, the receiver announces itself again at once.
        assertEquals(Retry.ANNOUNCEMENT,
                HomeCard.retry(listening(false, null).phase, false, true));
    }

    /** 06, échec de démarrage: "Réception indisponible", without the message of the error. */
    @Test public void startFailed() {
        Readiness now = Readiness.of(NAME, 0, 7000, "Address already in use", announcement,
                true, false, null);
        HomeCard card = card(now);
        assertTitled(card, Icon.AIRPLAY, "Réception indisponible",
                "MoonCast réessaie de démarrer.");
        assertTrue(card.ring);
        assertEquals(Collections.singletonList(Action.RETRY), card.actions);
        assertEquals("Nouvel essai…", HomeCard.of(now, french, true, true, TV).title);
        assertEquals(Retry.START, HomeCard.retry(now.phase, true, false));
    }

    /**
     * "Réessayer" tries again only what can be: a start while the retry of the service is
     * still waiting, never one already under way, which would have two cores listen at
     * once; an announcement while a receiver listens to be announced.
     */
    @Test public void whatIsUnderWayIsNotTriedAgain() {
        assertEquals(Retry.NOTHING,
                HomeCard.retry(Readiness.Phase.START_FAILED, false, false));
        assertEquals(Retry.START, HomeCard.retry(Readiness.Phase.START_FAILED, true, true));
        assertEquals(Retry.NOTHING,
                HomeCard.retry(Readiness.Phase.NOT_ANNOUNCED, true, false));
        assertEquals(Retry.ANNOUNCEMENT,
                HomeCard.retry(Readiness.Phase.NOT_ANNOUNCED, false, true));
    }

    /** Where nothing failed, "Réessayer" is not on the card, and would try nothing again. */
    @Test public void nothingIsTriedAgainWhereNothingFailed() {
        for (Readiness.Phase phase : new Readiness.Phase[] {Readiness.Phase.STARTING,
                Readiness.Phase.ANNOUNCING, Readiness.Phase.NO_NETWORK,
                Readiness.Phase.READY, Readiness.Phase.SESSION}) {
            assertEquals(phase.toString(), Retry.NOTHING, HomeCard.retry(phase, true, true));
        }
    }

    /** 07, session: "Diffusion en cours" and whence, when the sender gave its name. */
    @Test public void session() {
        announced(NAME, "A1B2C3D4E5F6@" + NAME);
        HomeCard card = card(listening(true, "iPhone d’essai"));
        assertNamed(card, false, "Diffusion en cours", "Depuis iPhone d’essai");
        assertFalse(card.ring);
        assertEquals(Collections.emptyList(), card.actions);
        assertNamed(card(listening(true, null)), false, "Diffusion en cours", null);
    }

    /**
     * 08, lignes rares: another app holds the port, the sound has a name of its own, a code
     * is required. The card is the card 01; those status details go to the log.
     */
    @Test public void rareLinesLeaveTheCardForTheLog() {
        announced(NAME, "A1B2C3D4E5F6@" + NAME + " (2)");
        Readiness now = Readiness.of(NAME, 41234, 7000, null, announcement, true, false, null)
                .requiringCode(true);
        assertNamed(card(now), true, "Prêt", CHOOSE);
        String log = HomeCard.diagnosis(now);
        assertTrue(log, log.contains("port 41234"));
        assertTrue(log, log.contains("another app holds port 7000"));
        assertTrue(log, log.contains("sound has a separate announcement name"));
        assertTrue(log, log.contains("code"));
    }

    /** The refusal status and the failed start are acknowledged in the log. */
    @Test public void whatTheCardNoLongerSaysIsLogged() {
        int attempt = announcement.begin(7000);
        announcement.onRefused(attempt, Record.SOUND, Announcement.NO_ANSWER);
        String refused = HomeCard.diagnosis(listening(false, null));
        assertTrue(refused, refused.contains(Record.SOUND.serviceType));
        assertTrue(refused, refused.contains("no answer"));
        String failed = HomeCard.diagnosis(Readiness.of(NAME, 0, 7000, "No port is left",
                announcement, true, false, null));
        assertTrue(failed, failed.contains("the receiver could not start"));
    }

    /**
     * 15 and 16, the code: one card on screen. A session that brings its screen up over the
     * home card used to leave the card drawn under it, its name and its state read through
     * the card of the code. Over what is on screen the card closes; on the scene it hides,
     * MoonCast staying open under the session, and comes back after it.
     */
    @Test public void aScreenOfASessionTakesTheCardAway() {
        assertEquals(Covered.CLOSE, HomeCard.covered(CardGround.OVER_SCREEN));
        assertEquals(Covered.HIDE, HomeCard.covered(CardGround.SCENE));
    }

    /**
     * On the scene the card stays under the row of the name and the clock: 5.4 % of the
     * height down, a row of 32 dp and a gutter of 16 dp. 1080 px of a television at 2 px a dp.
     */
    @Test public void onTheSceneTheCardStaysUnderTheRowOfTheName() {
        assertEquals(58 + 64 + 32, HomeCard.sceneClearance(1080, 0.054f, 64, 32));
        assertEquals(0, HomeCard.sceneClearance(0, 0.054f, 64, 32));
    }

    /** Every text of the card is in both languages. */
    @Test public void everyTextOfTheCardIsInBothLanguages() {
        HomeCard.Texts english = texts("values");
        for (int id : HomeCard.TEXTS) {
            assertNotNull(english.of(id));
            assertNotNull(french.of(id));
        }
    }

    private void assertNamed(HomeCard card, boolean dot, String status, String sentence) {
        assertEquals(Icon.AIRPLAY, card.icon);
        assertTrue(card.titleIsName);
        assertEquals(NAME, card.title);
        assertEquals(dot, card.readyDot);
        assertEquals(status, card.status);
        assertEquals(sentence, card.sentence);
        assertFalse(card.wide);
    }

    private static void assertTitled(HomeCard card, Icon icon, String title, String sentence) {
        assertEquals(icon, card.icon);
        assertFalse(card.titleIsName);
        assertEquals(title, card.title);
        assertFalse(card.readyDot);
        assertNull(card.status);
        assertEquals(sentence, card.sentence);
    }

    private HomeCard card(Readiness now) {
        return HomeCard.of(now, french, false, true, TV);
    }

    private Readiness listening(boolean inSession, String sender) {
        return Readiness.of(NAME, 7000, 7000, null, announcement, true, inSession, sender);
    }

    private void announced(String screen, String sound) {
        int attempt = announcement.begin(7000);
        announcement.onRegistered(attempt, Record.SCREEN, screen);
        announcement.onRegistered(attempt, Record.SOUND, sound);
    }

    /** The texts of {@code src/main/res/<folder>/strings.xml}, as the app reads them. */
    private static HomeCard.Texts texts(String folder) {
        Map<Integer, String> byId = new HashMap<>();
        try {
            // Unit tests run in the directory of the module.
            NodeList declared = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                    .parse(new File("src/main/res/" + folder + "/strings.xml"))
                    .getElementsByTagName("string");
            Map<String, String> byName = new HashMap<>();
            for (int i = 0; i < declared.getLength(); i++) {
                Element text = (Element) declared.item(i);
                byName.put(text.getAttribute("name"),
                        text.getTextContent().replace("\\n", "\n"));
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
