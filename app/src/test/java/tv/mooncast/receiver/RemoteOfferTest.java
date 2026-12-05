package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import tv.mooncast.receiver.ForegroundPlace.Note;
import tv.mooncast.receiver.HomeCard.Action;
import tv.mooncast.receiver.HomeCard.Icon;
import tv.mooncast.receiver.HomeMessages.Message;
import tv.mooncast.receiver.MirrorScreenAccess.Offer;

/**
 * The home card offers the service that gives the card of the music the remote at each opening of the app while it is off: after the
 * messages of today, on a television that has the screen of Accessibility, the permission to
 * display over other apps given. "Ouvrir les réglages" opens that screen, "Plus tard" leaves it;
 * either answer holds until the next opening, and nothing of it is kept (20 November 2026).
 */
public class RemoteOfferTest {
    // ---- When it is offered ----

    /**
     * Offered on a television with the permission to display over other apps (without it no
     * card is laid: nothing to reach), the service off; in no other case. Where no screen of
     * the settings opens, the card still says the way (the settings-flow rule).
     */
    @Test public void offeredExactlyOnATelevisionWithTheOverlayAndTheServiceOff() {
        for (int each = 0; each < 8; each++) {
            boolean television = (each & 1) != 0;
            boolean overlayAllowed = (each & 2) != 0;
            boolean serviceOn = (each & 4) != 0;
            assertEquals("case " + each, television && overlayAllowed && !serviceOn,
                    RemoteOffer.due(television, overlayAllowed, serviceOn));
        }
    }

    /**
     * The service is on only when the list of Android holds it, in full or in the short form;
     * not for nothing, another service, the same class in another package, or another class
     * whose name starts with it.
     */
    @Test public void theServiceIsOnWhenTheListOfAndroidHoldsIt() {
        String app = "tv.mooncast.receiver";
        String service = "tv.mooncast.receiver.CardRemoteService";
        String other = "com.example.reader/com.example.reader.ReaderService";
        assertFalse(RemoteOffer.lists(null, app, service));
        assertFalse(RemoteOffer.lists("", app, service));
        assertFalse(RemoteOffer.lists(other, app, service));
        assertFalse(RemoteOffer.lists("tv.mooncast.receiver", app, service));
        assertFalse(RemoteOffer.lists("tv.mooncast.receiver.trial/.CardRemoteService", app,
                service));
        // The same class in full, under another package: the package is compared too.
        assertFalse(RemoteOffer.lists(
                "tv.mooncast.receiver.trial/tv.mooncast.receiver.CardRemoteService", app, service));
        assertFalse(RemoteOffer.lists("tv.mooncast.receiver/.CardRemoteServiceOld", app,
                service));
        assertTrue(RemoteOffer.lists("tv.mooncast.receiver/.CardRemoteService", app, service));
        assertTrue(RemoteOffer.lists(app + "/" + service, app, service));
        assertTrue(RemoteOffer.lists(other + ":tv.mooncast.receiver/.CardRemoteService", app,
                service));
        assertTrue(RemoteOffer.lists(other + ":" + app + "/" + service + ":" + other, app,
                service));
        // An app whose package is not that of its classes: the long form only.
        assertTrue(RemoteOffer.lists(app + ".trial/" + service, app + ".trial", service));
    }

    // ---- Each opening of the app ----

    /** The message the card says first at {@code opening}, on a television, nothing else due. */
    private static Message first(HomeAnswers opening, boolean serviceOn) {
        return HomeMessages.first(Note.NONE, null, Offer.NOTHING, false,
                RemoteOffer.due(true, true, serviceOn), opening.answered(null));
    }

    /**
     * Answered at one opening, "Plus tard" or "Ouvrir les réglages", the offer comes back at the
     * next one while the service is off, whatever was answered before. It did not: answered once,
     * it was made again only if the service was known to have run since, and on an
     * emulator the service had run under a version that kept nothing of it, then a forced stop
     * had turned it off; only some twenty presses in the settings of Android were left
     * (20 November 2026). "Ouvrir les réglages" answers nothing: back from the settings, the
     * service still off, the card shows the steps again (RemoteTrip, the settings-flow rule).
     */
    @Test public void answeredAtOneOpeningTheOfferComesBackAtTheNext() {
        for (Action answer : new Action[] {Action.LATER, Action.OPEN_SETTINGS}) {
            HomeAnswers opening = new HomeAnswers();
            RemoteTrip trip = new RemoteTrip();
            for (int time = 0; time < 3; time++) {
                assertEquals(answer + " " + time, Message.REMOTE, first(opening, false));
                if (answer == Action.LATER) {
                    opening.answer(Message.REMOTE, null);
                    assertNull(first(opening, false));
                } else {
                    trip.left("settings/Accessibility", false, 0);
                    opening.cardOpened();
                    assertFalse(opening.stopped(false, false, false));
                    trip.stopped(false, false, false);
                    // Back from the screen of Accessibility, the service still off.
                    opening.inFront();
                    assertEquals(RemoteTrip.Outcome.NOT_YET, trip.back(false, 20_000));
                    assertEquals(Message.REMOTE, first(opening, false));
                }
                // Left by Home: the screen in front again is the next opening.
                assertEquals(answer == Action.LATER, opening.stopped(false, false, false));
                trip.stopped(false, false, false);
                assertEquals(RemoteTrip.Stage.ASK, trip.stage());
                opening.inFront();
            }
            // A new home screen, or a new process: the same.
            assertEquals(Message.REMOTE, first(new HomeAnswers(), false));
        }
    }

    /**
     * "Ouvrir les réglages", then back from the screen of Accessibility: the service still off, the
     * card shows the steps again, "Le réglage n'est pas encore activé" (the design rule
     * G1); turned on, "Le réglage est activé" once, then the receiver; the next opening, the
     * service off, it offers it again. Back, the card said "Prêt", and the steps were gone
     * until the app was opened again.
     */
    @Test public void backFromTheScreenOfAccessibilityTheCardSaysWhatComesNext() {
        HomeAnswers opening = new HomeAnswers();
        RemoteTrip trip = new RemoteTrip();
        assertEquals(Message.REMOTE, first(opening, false));
        trip.left("settings/Accessibility", false, 0);
        opening.cardOpened();
        // The screen of Accessibility lies over the home screen, which stops.
        assertFalse(opening.stopped(false, false, false));
        trip.stopped(false, false, false);
        opening.inFront();
        assertEquals(RemoteTrip.Outcome.NOT_YET, trip.back(false, 9_000));
        assertEquals(Message.REMOTE, first(opening, false));
        assertEquals(RemoteTrip.Stage.NOT_YET, trip.stage());
        // Again, and this time the service is turned on there.
        trip.left("settings/Accessibility", false, 10_000);
        opening.cardOpened();
        assertFalse(opening.stopped(false, false, false));
        opening.inFront();
        assertEquals(RemoteTrip.Outcome.ON, trip.back(true, 31_000));
        assertEquals(Message.REMOTE_ON, HomeMessages.first(Note.NONE, null, Offer.NOTHING,
                false, RemoteOffer.due(true, true, true), trip.saysOn(),
                opening.answered(null)));
        trip.onSaid();
        assertNull(HomeMessages.first(Note.NONE, null, Offer.NOTHING, false,
                RemoteOffer.due(true, true, true), trip.saysOn(), opening.answered(null)));
        // The next opening, the service turned off since.
        opening.stopped(false, false, false);
        trip.stopped(false, false, false);
        opening.inFront();
        assertEquals(Message.REMOTE, first(opening, false));
    }

    /**
     * "Ouvrir les réglages", then Home on the screen of Accessibility, the service still off, then
     * MoonCast opened again: the card offers it again at once, from its first words. It
     * waited for the app to be left and opened a second time; and "Ouvrir les réglages" answers nothing now, so the opening is told
     * whether answers were forgotten or not.
     */
    @Test public void homeOnTheScreenOfAccessibilityThenMoonCastAgainIsTheNextOpening() {
        HomeAnswers opening = new HomeAnswers();
        RemoteTrip trip = new RemoteTrip();
        assertEquals(Message.REMOTE, first(opening, false));
        trip.left("settings/Accessibility", false, 0);
        opening.cardOpened();
        assertFalse(opening.stopped(false, false, false));
        trip.stopped(false, false, false);
        // Home there: the home screen, already stopped, hears nothing; MoonCast again.
        assertTrue(opening.openingRequested());
        trip.openedAgain();
        opening.inFront();
        assertEquals(RemoteTrip.Outcome.NOTHING, trip.back(false, 30_000));
        assertEquals(RemoteTrip.Stage.ASK, trip.stage());
        assertEquals(Message.REMOTE, first(opening, false));
        assertNull(first(opening, true));
    }

    /**
     * Within one opening the answer holds under a screen of a session, while the device
     * sleeps and while the system builds the screen again: none of them is an opening.
     */
    @Test public void neitherASessionNorSleepNorATurnIsAnOpening() {
        HomeAnswers opening = new HomeAnswers();
        opening.answer(Message.REMOTE, null);
        assertFalse(opening.stopped(false, true, false));
        assertFalse(opening.stopped(false, false, true));
        assertFalse(opening.stopped(true, false, false));
        opening.inFront();
        assertNull(first(opening, false));
        HomeAnswers rebuilt = new HomeAnswers();
        rebuilt.keep(opening.kept());
        assertNull(first(rebuilt, false));
    }

    // ---- Its place among the messages of the home card ----

    /** It comes after every message of today, and only when it is offered. */
    @Test public void itComesAfterTheMessagesOfToday() {
        Set<Message> answered = EnumSet.noneOf(Message.class);
        for (Message expected : new Message[] {Message.FOREGROUND, Message.UNSHOWN,
            Message.ALLOW, Message.KEEP_OPEN, Message.NOTIFICATIONS, Message.REMOTE}) {
            Message now = HomeMessages.first(Note.REFUSED,
                    Unshown.of(false, "iPhone d’Anna", MirrorScreenAccess.CAN_BE_GRANTED),
                    Offer.SETTING, true, true, answered);
            assertEquals(expected, now);
            answered.add(now);
        }
        assertNull(HomeMessages.first(Note.NONE, null, Offer.NOTHING, false, true, answered));
        assertEquals(Message.REMOTE, HomeMessages.first(Note.NONE, null, Offer.NOTHING, false,
                true, EnumSet.noneOf(Message.class)));
    }

    /** Not offered, the messages are those of today, in the same order. */
    @Test public void notOfferedTheMessagesAreThoseOfToday() {
        for (Offer offer : Offer.values()) {
            for (boolean notifications : new boolean[] {false, true}) {
                Set<Message> answered = EnumSet.noneOf(Message.class);
                for (int step = 0; step < 8; step++) {
                    Message today = HomeMessages.first(Note.REFUSED, null, offer, notifications,
                            answered);
                    assertEquals(today, HomeMessages.first(Note.REFUSED, null, offer,
                            notifications, false, answered));
                    if (today == null) break;
                    answered.add(today);
                }
            }
        }
    }

    /**
     * The card shows the steps, then "Continuer" leads to the separate disclosure before the
     * settings can open; the words of each screen are held by RemoteWordsTest.
     */
    @Test public void theCardSaysTheStepsAndOpensTheScreenTheyStartFrom() {
        HomeCard french = HomeMessages.card(Message.REMOTE, texts("values-fr"), Note.NONE, null,
                Offer.NOTHING, "", RemoteWordsTest.EMULATOR, RemoteTrip.Stage.ASK);
        assertEquals(Icon.AIRPLAY, french.icon);
        assertEquals("Contrôler la musique depuis l’accueil", french.title);
        assertEquals(RemoteWords.card(texts("values-fr"), RemoteWordsTest.EMULATOR,
                RemoteTrip.Stage.ASK), french);
        assertEquals(Arrays.asList(Action.LATER, Action.CONTINUE), french.actions);
        assertEquals(2, french.steps.size());
        assertTrue(french.wide);
        HomeCard english = HomeMessages.card(Message.REMOTE, texts("values"), Note.NONE, null,
                Offer.NOTHING, "", RemoteWordsTest.EMULATOR, RemoteTrip.Stage.ASK);
        assertEquals("Control the music from the home screen", english.title);
        assertTrue(Arrays.stream(HomeMessages.TEXTS)
                .anyMatch(id -> id == R.string.home_remote_title));
    }

    /**
     * The log says which screen "Ouvrir les réglages" opens while the card offers the
     * service, and that no screen is asked for while it does not: it said "the remote of the
     * card opens null" there, which reads as no screen, NONE.
     */
    @Test public void theLogSaysTheScreenIsNotAskedForWhileTheCardDoesNotOfferIt() {
        assertEquals("the remote of the card opens " + RemoteWordsTest.EMULATOR,
                RemoteOffer.screenSaid(true, RemoteWordsTest.EMULATOR));
        String notAsked = "the screen for the remote of the card is not asked for: the card"
                + " does not offer the service";
        assertEquals(notAsked, RemoteOffer.screenSaid(false, null));
        assertEquals(notAsked, RemoteOffer.screenSaid(false, RemoteWordsTest.EMULATOR));
    }

    // ---- The home screen, read from the sources ----

    private static String source(String path) throws Exception {
        return new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.UTF_8)
                .replaceAll("\\s+", " ");
    }

    /**
     * "Continuer" first shows the disclosure, then "Ouvrir les réglages" opens Accessibility,
     * not the overlay. The offer is read from the device alone, with no file of the app.
     */
    @Test public void theHomeScreenOpensAccessibilityAndAnswersForThisOpening() throws Exception {
        String home = source("src/main/java/tv/mooncast/receiver/MainActivity.java");
        int pressed = home.indexOf("private void press(HomeCard.Action action) {");
        int overlay = home.indexOf("case ALLOW: openOverlaySetting(); break;", pressed);
        int remote = home.indexOf("case OPEN_SETTINGS: openRemoteSetting(); break;", pressed);
        assertTrue(pressed > 0 && overlay > pressed && remote > pressed);
        assertTrue(home.contains("message == HomeMessages.Message.REMOTE && action == "
                + "HomeCard.Action.CONTINUE && remote.disclose()"));
        int opened = home.indexOf("private void openRemoteSetting() {");
        assertTrue(opened > 0);
        String open = home.substring(opened, home.indexOf("private", opened + 10));
        // "Ouvrir les réglages" answers nothing: back, the card says what comes next.
        assertTrue(open, open.contains("if (remote.open()) answers.cardOpened(); }"));
        assertFalse(open, open.contains("answers.answer("));
        // The screen chosen is the one the card is offered for, read at the same moment, and
        // only then: the screens of the settings are not asked for every second where the
        // card does not offer the service.
        assertTrue(home.contains("offersRemote = RemoteOffer.dueOn(this); "
                + "if (offersRemote) remote.read();"));
        assertTrue(home.contains("+ foregroundNote + \"; \" + RemoteOffer.screenSaid("
                + "offersRemote, remote.screen());"));
        assertEquals(1, home.split("remote\\.read\\(\\)", -1).length - 1);
        assertFalse(home.contains("remoteOffer"));
        assertFalse(home.contains("getFilesDir"));
        assertTrue(home.contains("asksNotifications, offersRemote, remote.saysOn(), "
                + "answers.answered(unshown));"));
        // The way: a second "Ouvrir les réglages" while away does nothing; the departure is noted
        // before the screen is started, even one that cannot be made (a page of the setting
        // whose service is listed no more), and a refusal is told to the way.
        String setting = source("src/main/java/tv/mooncast/receiver/RemoteSetting.java");
        assertTrue(setting, setting.contains("boolean open() { if (!trip.mayOpen() || "
                + "screen == null) return false; Intent setting = SettingScreens.of(home, "
                + "screen);"));
        assertTrue(setting, setting.contains("boolean disclose() { if (screen == null || "
                + "screen.kind == RemoteScreens.Kind.NONE || !trip.mayLeave()) { return false; "
                + "} trip.disclose(); changed.run(); return true; }"));
        assertTrue(setting, setting.contains("trip.left(screen.component(), "
                + "screen.kind.oneChance(), SystemClock.uptimeMillis()); try { if (setting == "
                + "null) throw new IllegalStateException(\"No setting screen\"); "
                + "home.startActivity(setting); main.postDelayed(deadline, "
                + "RemoteTrip.CLOSED_WITHIN_MS);"));
        assertTrue(setting, setting.contains("} catch (RuntimeException refused) {"));
        assertTrue(setting, setting.contains("told(trip.refused()); return false;"));
        assertTrue(setting, setting.contains("screen = SettingScreens.remote(home, "
                + "trip.passedOver());"));
        for (String kept : new String[] {"getFilesDir", "getSharedPreferences",
            "openFileOutput"}) {
            assertFalse(kept, setting.contains(kept));
        }
        String offer = source("src/main/java/tv/mooncast/receiver/RemoteOffer.java");
        // What the device says, in the order of due: no term turned around. The inverted
        // permission and service passed every test.
        assertTrue(offer.contains("static boolean dueOn(Context context) { return "
                + "BuildConfig.CARD_REMOTE_AVAILABLE && due( "
                + "ThisDevice.kind(context) == DeviceKind.TELEVISION, "
                + "OverlayAccess.allowed(context), serviceOn(context)); }"));
        assertTrue(offer.contains("static boolean serviceOn(Context context) { return "
                + "BuildConfig.CARD_REMOTE_AVAILABLE && "
                + "lists(Settings.Secure.getString(context.getContentResolver(), "
                + "Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), context.getPackageName(), "
                + "SERVICE_CLASS); }"));
        for (String kept : new String[] {"java.io.File", "getFilesDir", "getSharedPreferences",
            "openFileOutput"}) {
            assertFalse(kept, offer.contains(kept));
        }
        String manifest = source("src/github/AndroidManifest.xml");
        assertTrue(manifest.contains("<intent> <action android:name="
                + "\"android.settings.ACCESSIBILITY_SETTINGS\" /> </intent>"));
    }

    /**
     * The way back is judged once the home screen stays in front, not in the moment Android
     * takes a screen it builds again through being in front under the settings, and pauses
     * it in the same message: judged there, the viewer still in the settings, the service
     * turned on then and Back gave the receiver, never "Le réglage est activé". The judgment waits for the next message, ahead
     * of the drawing of the screen, and the pause takes it back, as it takes back the
     * deadline of a screen that never showed.
     */
    @Test public void theWayBackIsJudgedOnceTheHomeScreenStaysInFront() throws Exception {
        String setting = source("src/main/java/tv/mooncast/receiver/RemoteSetting.java");
        assertTrue(setting, setting.contains("private final Runnable judged = this::judgeBack;"));
        String inFront = setting.substring(setting.indexOf("void inFront() {"),
                setting.indexOf("}", setting.indexOf("void inFront() {")) + 1);
        assertEquals("void inFront() { main.removeCallbacks(judged); "
                + "main.postAtFrontOfQueue(judged); }", inFront);
        assertTrue(setting, setting.contains("void paused() { main.removeCallbacks(judged); "
                + "main.removeCallbacks(deadline); }"));
        // The way is over for the service of the card's remote too (RemoteReturnTest).
        assertTrue(setting, setting.contains("private void judgeBack() { staysInFront.run(); "
                + "main.removeCallbacks(deadline); returns().over(); "
                + "told(trip.back(RemoteOffer.serviceOn(home), SystemClock.uptimeMillis())); }"));
        assertEquals(1, setting.split("trip\\.back\\(", -1).length - 1);
        String home = source("src/main/java/tv/mooncast/receiver/MainActivity.java");
        assertTrue(home.contains("private final Handler main = new Handler("
                + "Looper.getMainLooper());"));
        assertTrue(home.contains("new RemoteSetting(this, main, answers::inFront, "
                + "this::lookAgain);"));
    }

    /** The texts of {@code src/main/res/<folder>/strings.xml}, as the app reads them. */
    private static HomeCard.Texts texts(String folder) {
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
