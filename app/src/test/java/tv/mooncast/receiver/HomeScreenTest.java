package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Intent;
import android.provider.Settings;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * How the home screen ties what HomeCard decides to Android, as its sources say it: what
 * Android reads of the screen before it runs a line of its own, and the few calls that
 * carry a rule of the card to the window, to the log and to the service. The rules
 * themselves are held by HomeCardTest.
 */
public class HomeScreenTest {
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";

    @Test public void aDeliberateOpeningGrantsMusicOneWakeRequest() {
        HomeMusicOpening opening = new HomeMusicOpening();
        opening.read(false, Intent.FLAG_ACTIVITY_NEW_TASK, false);
        assertTrue("a launcher request needs no extras", opening.take());
        assertFalse("later bindings do not replay the opening", opening.take());
        opening.read(false, 0, false);
        assertTrue("a new intent can grant another opening", opening.take());
    }

    @Test public void rebuildingHistoryAndTheRemoteSettingsReturnDoNotGrantWake() {
        HomeMusicOpening opening = new HomeMusicOpening();
        opening.read(true, 0, false);
        assertFalse(opening.take());
        opening.read(false, Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY, false);
        assertFalse(opening.take());
        opening.read(false, 0, true);
        assertFalse(opening.take());
    }

    @Test public void musicHearsTheOpeningIntentionOnBindingAndOnANewIntent() throws Exception {
        String home = code("MainActivity.java");
        assertTrue(body(home, "void onCreate(").contains(
                "musicOpening.read(savedState != null, getIntent().getFlags(),"));
        String request = body(home, "void onNewIntent(");
        assertTrue(request.contains("musicOpening.read(false, intent.getFlags(),"));
        assertTrue(request.contains("remoteReturn().returning()"));
        assertTrue(request.contains("service != null && musicOpening.take()"
                + " && service.music().onAppOpened(true)"));
        assertTrue(body(home, "void onServiceConnected(")
                .contains("service.music().onAppOpened(musicOpening.take())"));
    }

    /**
     * Over its scene the screen is opaque for Android, and translucent again without it: a
     * screen Android holds translucent keeps what is under it drawn, and takes the
     * orientation of that, so that the home screen of a telephone no longer turned when
     * its launcher does not.
     */
    @Test public void theScreenIsOpaqueForAndroidExactlyWhileItsSceneIsLaid() throws Exception {
        String lay = body(code("MainActivity.java"), "void lay(");
        assertTrue(lay, lay.contains("scene.setVisibility(onScene ? View.VISIBLE : View.GONE)"));
        assertTrue(lay, lay.contains("setTranslucent(!onScene)"));
    }

    /**
     * The card lies over what is on screen, which stays drawn around it: the theme of the
     * screen has no ground of its own and is translucent from the first frame, before the
     * screen has said whether it lays its scene.
     */
    @Test public void theThemeOfTheScreenLetsWhatIsOnScreenShow() throws Exception {
        assertEquals("@android:color/transparent",
                StyleSheet.resolved("values", "ReceiverTheme", "android:windowBackground"));
        assertEquals("true",
                StyleSheet.resolved("values", "ReceiverTheme", "android:windowIsTranslucent"));
        assertEquals("false",
                StyleSheet.resolved("values", "ReceiverTheme", "android:backgroundDimEnabled"));
    }

    /**
     * Since Android 11 an app sees only the screens of other apps its manifest asks to
     * see: without these, "Connexion" and "Ouvrir le réglage" would be hidden everywhere,
     * and "Date et heure" on the card of a failure (SettingScreens, which both cards ask).
     */
    @Test public void theManifestAsksToSeeEverySettingScreenTheCardOffers() throws Exception {
        List<String> asked = askedByTheManifest();
        for (String screen : new String[] {Settings.ACTION_WIFI_SETTINGS,
                Settings.ACTION_WIRELESS_SETTINGS, Settings.ACTION_DATE_SETTINGS,
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION + " of the app",
                Settings.ACTION_ACCESSIBILITY_SETTINGS, RemoteScreens.OEM_LINK,
                Settings.ACTION_SETTINGS}) {
            assertTrue(screen + " is not asked for: " + asked, asked.contains(screen));
        }
    }

    /**
     * "Paramètres" of Android has no request of its own: the card names it, and since
     * Android 11 the device tells nothing of a package the manifest does not ask to see.
     * Without it a Philips television would say it has no such screen (amendment of
     * 20 November 2026). The page of the setting, which no request of the manifest names, and
     * the flavor of the settings, read of their resources, are seen through it too.
     */
    @Test public void theManifestAsksToSeeTheSettingsOfAndroidTv() throws Exception {
        List<String> packages = new ArrayList<>();
        NodeList asked = parse("src/github/AndroidManifest.xml").getElementsByTagName("package");
        for (int i = 0; i < asked.getLength(); i++) {
            Element each = (Element) asked.item(i);
            if ("queries".equals(each.getParentNode().getNodeName())) {
                packages.add(each.getAttributeNS(ANDROID, "name"));
            }
        }
        assertEquals(List.of(RemoteScreens.TV_SETTINGS), packages);
        assertTrue(RemoteScreens.ANDROID_SETTINGS_CLASS.startsWith(RemoteScreens.TV_SETTINGS + "."));
    }

    /**
     * Each screen SettingScreens finds is the one it is named for, in the order it tries
     * them, and the manifest asks to see each of them: "Date et heure" that looked for the
     * screen of the network would open it, and no other test would see it.
     */
    @Test public void eachSettingScreenLooksForTheScreenItIsNamedFor() throws Exception {
        String screens = code("SettingScreens.java");
        List<String> network = settingsActions(body(screens, "static Intent network("));
        assertEquals(List.of(Settings.ACTION_WIFI_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS),
                network);
        List<String> date = settingsActions(body(screens, "static Intent date("));
        assertEquals(List.of(Settings.ACTION_DATE_SETTINGS), date);
        assertEquals(List.of(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION),
                settingsActions(body(screens, "static Intent overlay(")));
        // The screen of the remote of the card: the page of the setting, Accessibility, the
        // link of the televisions, the general settings, in the order RemoteScreens tries
        // them; the page and the
        // link have no constant of Android.
        List<String> remote = remoteActions(body(screens, "static RemoteScreens.Choice remote("));
        assertEquals(List.of(RemoteScreens.SERVICE_PAGE, Settings.ACTION_ACCESSIBILITY_SETTINGS,
                RemoteScreens.OEM_LINK, Settings.ACTION_SETTINGS), remote);
        List<String> asked = askedByTheManifest();
        List<String> looked = new ArrayList<>(network);
        looked.addAll(date);
        looked.addAll(remote);
        // The page is taken from the settings of Android TV alone (RemoteScreens.makesThePage),
        // whose package the manifest asks to see: every screen of theirs answers then.
        looked.remove(RemoteScreens.SERVICE_PAGE);
        assertTrue(RemoteScreens.SERVICE_PAGE_CLASS.startsWith(RemoteScreens.TV_SETTINGS + "."));
        for (String action : looked) {
            assertTrue(action + " is not asked for: " + asked, asked.contains(action));
        }
    }

    /** Back takes the card away and closes the screen, as "Fermer" does. */
    @Test public void backClosesTheCard() throws Exception {
        String home = code("MainActivity.java");
        assertTrue(body(home, "public void onBackPressed(").contains("leave();"));
        assertTrue(body(home, "void leave(").contains("this::finish"));
    }

    /** What the card no longer says of the receiver goes to the log, once each time it changes. */
    @Test public void whatTheCardNoLongerSaysGoesToTheLog() throws Exception {
        String render = body(code("MainActivity.java"), "void render(");
        assertTrue(render, render.contains("HomeCard.diagnosis(readiness)"));
        assertTrue(render, render.contains("new LogcatLog().info(diagnosis)"));
    }

    /**
     * The app knows from its start which screens of sessions are in front; the home screen
     * hears of them for as long as it lives, and asks as it is built, the system building it
     * again under one of them, and as it comes in front again.
     */
    @Test public void theScreenHearsOfTheScreensOfSessions() throws Exception {
        String app = body(code("ReceiverApp.java"), "void onCreate(");
        assertTrue(app, app.contains("new SessionScreenWatch(sessionScreens, MainActivity.class)"));
        String home = code("MainActivity.java");
        String created = body(home, "void onCreate(");
        assertTrue(created, created.contains("sessionScreens.watch(covered);"));
        assertTrue(created, created.contains("if (sessionScreens.inFront()) onCovered();"));
        // The ground first: a screen built again under a session, the permission given
        // meanwhile, closes rather than hides.
        int laid = created.indexOf("lay(OverlayAccess.read(this));");
        assertTrue(created, laid >= 0
                && laid < created.indexOf("if (sessionScreens.inFront()) onCovered();"));
        assertTrue(body(home, "void onDestroy(").contains("sessionScreens.stopWatching(covered);"));
        assertTrue(home.contains("private final Runnable covered = this::onCovered;"));
        assertTrue(body(home, "void onResume(")
                .contains("apply(cover.homeInFront(sessionScreens.inFront()));"));
        assertTrue(body(home, "void onCovered(").contains("apply(step);"));
    }

    /**
     * Each time the card may come, go or come back, the screen asks HomeCover, and does what
     * it says: the ground it lies on, a session in front, the screen in front again, a new
     * card; hidden, it waits; closed, the screen goes.
     */
    @Test public void theScreenDoesWhatHomeCoverSaysOfTheCard() throws Exception {
        String home = code("MainActivity.java");
        assertTrue(body(home, "void lay(").contains("cover.lay(ground);"));
        assertTrue(body(home, "void onCovered(").contains("cover.sessionInFront()"));
        assertTrue(body(home, "void onResume(").contains("apply(cover.homeInFront("));
        String render = body(home, "void render(");
        assertTrue(render, render.contains("cover.leaving()) return;"));
        assertTrue(render, render.contains("apply(cover.drawn(first || otherMessage));"));
        assertFalse(render, render.contains("views.enter()"));
        assertTrue(body(home, "void leave(").contains("if (!cover.leave()) return;"));
        String apply = body(home, "void apply(");
        assertTrue(apply, apply.contains("case SHOW:\n                views.enter();\n"));
        assertTrue(apply, apply.contains("case HIDE:\n                views.hide();\n"));
        assertTrue(apply, apply.contains("case CLOSE:\n                views.hide();\n"
                + "                main.removeCallbacks(render);\n                finish();\n"));
    }

    /**
     * The home screen opened while the music plays gives way to its screen as to any screen
     * of a session: the card hides or closes as HomeCover says, before it is drawn, and the
     * screen stays open under the music on the scene. Left, the screen waits for the service
     * before a hidden card comes back.
     */
    @Test public void theScreenGivesWayToTheMusicAsHomeCoverSays() throws Exception {
        String home = code("MainActivity.java");
        String connected = body(home, "void onServiceConnected(");
        assertTrue(connected, connected.contains(
                "boolean musicComes = service.music().onAppOpened(musicOpening.take());\n"
                + "        if (musicComes) {\n"
                + "            apply(cover.musicInFront());\n"
                + "            if (cover.leaving()) return;\n        }"));
        assertFalse(connected, connected.contains("finish();"));
        int read = connected.indexOf("lookAgain();");
        int music = connected.indexOf("onAppOpened(");
        int heard = connected.indexOf("service.observe(this);");
        int shown = connected.indexOf(
                "apply(cover.heard(musicComes, sessionScreens.inFront()));");
        assertTrue(connected, music >= 0 && read > music && heard > read && shown > heard);
        assertTrue(body(home, "void onStop(").contains("cover.stopped();"));
    }

    /**
     * In front with no screen of the app over it, the home screen ends the words of a
     * failure, whose card it lay over: before it gives way to the
     * music, and before it is drawn.
     */
    @Test public void theScreenInFrontEndsTheWordsOfAFailure() throws Exception {
        String connected = body(code("MainActivity.java"), "void onServiceConnected(");
        int ends = connected.indexOf(
                "if (cover.endsAFailure(sessionScreens.inFront())) service.failures().over();");
        assertTrue(connected, ends >= 0 && ends < connected.indexOf("onAppOpened("));
    }

    /** "Réessayer" reaches the service, which tries again what HomeCard.retry says. */
    @Test public void retryReachesTheService() throws Exception {
        assertTrue(body(code("MainActivity.java"), "void tryAgain(")
                .contains("service.tryAgainNow()"));
        String service = body(code("ReceiverService.java"), "void tryAgainNow(");
        assertTrue(service, service.contains("HomeCard.retry(readiness().phase"));
        assertTrue(service, service.contains("core.startAgainNow();"));
        assertTrue(service, service.contains("announcer.announce(current);"));
        String core = body(code("CoreControl.java"), "void startAgainNow(");
        assertTrue(core, core.contains("retryStart();"));
    }

    /**
     * The dialog of Android comes after the card that asks first (design, state 40), on
     * "Continuer" only: never as the screen opens, never on "Plus tard".
     */
    @Test public void theDialogOfNotificationsComesOnlyAfterItsCard() throws Exception {
        String home = code("MainActivity.java");
        assertEquals(1, home.split("requestPermissions\\(", -1).length - 1);
        String answer = body(home, "void answer(");
        assertTrue(answer, answer.contains("message == HomeMessages.Message.NOTIFICATIONS"
                + " && action == HomeCard.Action.CONTINUE"));
        assertTrue(answer, answer.contains("requestPermissions("));
        assertTrue(answer, answer.contains("answers.answer(message, unshown);"));
        assertTrue(answer, answer.contains("NOTIFICATIONS_REQUEST);\n            answers.cardOpened();"));
        assertFalse(body(home, "void onCreate(").contains("requestPermissions("));
    }

    /**
     * "Continuer" on the card of a screen not shown reaches the watch of the service, which
     * forgets it: the next home screen does not say it again (ScreenWatchTest).
     */
    @Test public void theAnswerToAScreenNotShownReachesTheService() throws Exception {
        String answer = body(code("MainActivity.java"), "void answer(");
        assertTrue(answer, answer.contains("if (message == HomeMessages.Message.UNSHOWN"
                + " && service != null) {\n            service.unshownAnswered(unshown);"));
        assertTrue(body(code("ReceiverService.java"), "void unshownAnswered(")
                .contains("alerts.answered(said);"));
        assertTrue(body(code("ScreenAlerts.java"), "void answered(")
                .contains("watch.answered(said);"));
    }

    /** "Autoriser" opens the setting; the buttons of the card each reach what they say. */
    @Test public void eachButtonOfTheCardDoesWhatItSays() throws Exception {
        String press = body(code("MainActivity.java"), "void press(");
        assertTrue(press, press.contains("case ALLOW:\n                openOverlaySetting();"));
        assertTrue(press, press.contains(
                "case OPEN_SETTINGS:\n                openRemoteSetting();"));
        assertTrue(press, press.contains("case CLOSE:\n                leave();"));
        assertTrue(press, press.contains("case CONNECTION:\n                openConnectionSetting();"));
        assertTrue(press, press.contains("case RETRY:\n                tryAgain();"));
        assertTrue(press, press.contains("default:\n                answer(action);"));
    }

    /**
     * What the viewer answered is kept while the system builds the screen again (a telephone
     * turned), and nowhere else: no preference, the next opening asks again.
     */
    @Test public void theAnswersLastAsLongAsTheScreen() throws Exception {
        String home = code("MainActivity.java");
        String saved = body(home, "void onSaveInstanceState(");
        assertTrue(saved, saved.contains("state.putStringArrayList(ANSWERED, answers.kept())"));
        assertTrue(saved, saved.contains("state.putBoolean(ASKS_NOTIFICATIONS, asksNotifications)"));
        assertTrue(saved, saved.contains("state.putBoolean(UNDER_CARD, answers.keptUnderCard())"));
        assertTrue(saved, saved.contains(
                "state.putBoolean(CARD_OPENED, answers.keptCardOpened())"));
        assertTrue(saved, saved.contains("remote.save(state);"));
        String created = body(home, "void onCreate(");
        assertTrue(created, created.contains("} else {\n            asksNotifications = "
                + "savedState.getBoolean(ASKS_NOTIFICATIONS);\n            answers.keep("
                + "savedState.getStringArrayList(ANSWERED));\n            answers.keepUnderCard("
                + "savedState.getBoolean(UNDER_CARD));\n            answers.keepCardOpened("
                + "savedState.getBoolean(CARD_OPENED));\n            remote.restore(savedState);"));
        assertFalse(home.contains("SharedPreferences"));
        assertFalse(home.contains("getPreferences("));
    }

    /**
     * The viewer who leaves the screen opens the app again coming back to it (HomeAnswers):
     * the screen says when it stops, built again or not, under a session or not, the device
     * asleep or not; when it is in front again; and when a setting the card opened lies
     * over it.
     */
    @Test public void theScreenTellsItsAnswersWhenItIsLeft() throws Exception {
        String home = code("MainActivity.java");
        String stop = body(home, "void onStop(");
        assertTrue(stop, stop.contains("boolean asleep = "
                + "!getSystemService(PowerManager.class).isInteractive();"));
        assertTrue(stop, stop.contains("answers.stopped(isChangingConfigurations(), "
                + "sessionScreens.inFront(), asleep)"));
        assertTrue(stop, stop.contains("remote.stopped(isChangingConfigurations(), "
                + "sessionScreens.inFront(), asleep);"));
        assertTrue(stop, stop.contains("service.music().onHomeLeft(!isChangingConfigurations()"
                + "\n                    && !sessionScreens.inFront() && !asleep);"));
        // In front again, the answers then the way back to the settings of the remote of
        // the card hear it once the screen stays in front, in the one message posted ahead
        // of the drawing (RemoteOfferTest): told as Android takes a screen built again under
        // what the card opened through being in front, the answers forgot that the card
        // opened it.
        String resume = body(home, "void onResume(");
        assertTrue(resume, resume.contains("super.onResume();\n        remote.inFront();\n"
                + "        screenAccess.inFront();"));
        assertFalse(resume, resume.contains("answers.inFront()"));
        assertTrue(home.replaceAll("\\s+", " ").contains("new RemoteSetting(this, main, "
                + "answers::inFront, this::lookAgain);"));
        assertTrue(body(home, "void onPause(").contains("remote.paused();"));
        // A request handed again tells the answers, before the receiver is started with it.
        String request = body(home, "void onNewIntent(");
        assertTrue(request, request.indexOf("if (answers.openingRequested()) {") > 0
                && request.indexOf("if (answers.openingRequested()) {")
                        < request.indexOf("startReceiver(LaunchRequest.ofScreenUp(intent));"));
        assertTrue(request, request.contains("remote.openedAgain();"));
        assertTrue(body(home, "void answer(").contains(
                "if (message == HomeMessages.Message.REMOTE_ON) remote.onSaid();"));
        // Opened again, the card waits for the service before it says anything: it would
        // otherwise briefly ask for permission before saying what could not be shown.
        String stopped = body(home, "void onStop(");
        assertTrue(stopped, stopped.contains("service = null;")
                && stopped.contains("readiness = null;"));
        assertTrue(body(home, "void render(").contains("if (readiness == null"));
        assertTrue(body(home, "void render(").contains("answers.answered(unshown)"));
        for (String opens : new String[] {"void openOverlaySetting(",
                "void openConnectionSetting("}) {
            assertTrue(opens, body(home, opens)
                    .contains("startActivity(setting);\n            answers.cardOpened();"));
        }
    }

    /**
     * The card goes on with what it says first: a new card, or new buttons, take the focus
     * on their last button; the card of a refused place is said once (onStop tells the
     * service).
     */
    @Test public void aNewCardTakesTheFocusAndTheRefusedPlaceIsSaidOnce() throws Exception {
        String render = body(code("MainActivity.java"), "void render(");
        assertTrue(render, render.contains("boolean otherActions = first || otherMessage"
                + " || !shown.actions.equals(next.actions);"));
        assertTrue(render, render.contains("if (otherActions) views.focusTheLastButton();"));
        assertTrue(render, render.contains(
                "if (message == HomeMessages.Message.FOREGROUND) foregroundTold = true;"));
        assertTrue(body(code("MainActivity.java"), "void onStop(").contains(
                "service.foreground().onTold();"));
    }

    /**
     * A card that waited hidden under a screen of a session lost its focus as it hid: it
     * comes back with the focus on its last button again. It came back on "Plus tard", and OK
     * answered that instead of opening the setting.
     */
    @Test public void aCardThatComesBackTakesTheFocusOnItsLastButton() throws Exception {
        String apply = body(code("MainActivity.java"), "void apply(");
        assertTrue(apply, apply.contains("case SHOW:\n                views.enter();\n"
                + "                // A card that waited hidden lost its focus as it hid.\n"
                + "                views.focusTheLastButton();\n                break;"));
    }

    /**
     * The screen reads of the service what could not be shown and the place it was refused
     * (cards 12 and 13) before it hears what the receiver is at, so that the first card it
     * draws is the one it has to say first.
     */
    @Test public void theScreenReadsTheServiceBeforeItHearsTheReceiver() throws Exception {
        String home = code("MainActivity.java");
        String look = body(home, "void lookAgain(");
        assertTrue(look, look.contains("if (service != null) {\n            unshown = "
                + "service.unshownScreen();\n            foregroundNote = "
                + "service.foreground().note();"));
        String connected = body(home, "void onServiceConnected(");
        int read = connected.indexOf("lookAgain();");
        int heard = connected.indexOf("service.observe(this);");
        assertTrue(connected, read >= 0 && heard > read);
    }

    /** The screens of other apps the manifest asks to see, "of the app" when for this one. */
    private static List<String> askedByTheManifest() throws Exception {
        List<String> asked = new ArrayList<>();
        for (Document manifest : List.of(manifest(), parse("src/github/AndroidManifest.xml"))) {
            NodeList intents = manifest.getElementsByTagName("intent");
            for (int i = 0; i < intents.getLength(); i++) {
                Element intent = (Element) intents.item(i);
                if (!"queries".equals(intent.getParentNode().getNodeName())) continue;
                Element action = (Element) intent.getElementsByTagName("action").item(0);
                boolean ofThisApp = intent.getElementsByTagName("data").getLength() > 0;
                asked.add(action.getAttributeNS(ANDROID, "name")
                        + (ofThisApp ? " of the app" : ""));
            }
        }
        return asked;
    }

    /** The actions of {@code Settings} a body of code names, in its order, as Android has them. */
    private static List<String> settingsActions(String code) {
        Map<String, String> known = Map.of(
                "ACTION_WIFI_SETTINGS", Settings.ACTION_WIFI_SETTINGS,
                "ACTION_WIRELESS_SETTINGS", Settings.ACTION_WIRELESS_SETTINGS,
                "ACTION_DATE_SETTINGS", Settings.ACTION_DATE_SETTINGS,
                "ACTION_MANAGE_OVERLAY_PERMISSION", Settings.ACTION_MANAGE_OVERLAY_PERMISSION);
        List<String> actions = new ArrayList<>();
        Matcher named = Pattern.compile("Settings\\.(ACTION_[A-Z_]+)").matcher(code);
        while (named.find()) {
            String action = known.get(named.group(1));
            assertTrue("a screen this test does not know: " + named.group(1), action != null);
            actions.add(action);
        }
        return actions;
    }

    /** The requests of {@code RemoteScreens} a body of code names, in its order. */
    private static List<String> remoteActions(String code) {
        Map<String, String> known = Map.of(
                "SERVICE_PAGE", "android.settings.ACCESSIBILITY_SHORTCUT_SERVICES_TV_OEM_LINK",
                "ORDINARY", Settings.ACTION_ACCESSIBILITY_SETTINGS,
                "OEM_LINK", "android.settings.ACCESSIBILITY_TV_OEM_LINK",
                "GENERAL", Settings.ACTION_SETTINGS);
        assertEquals(known.get("SERVICE_PAGE"), RemoteScreens.SERVICE_PAGE);
        assertEquals(known.get("ORDINARY"), RemoteScreens.ORDINARY);
        assertEquals(known.get("OEM_LINK"), RemoteScreens.OEM_LINK);
        assertEquals(known.get("GENERAL"), RemoteScreens.GENERAL);
        List<String> actions = new ArrayList<>();
        Matcher named = Pattern.compile("answers\\(context, RemoteScreens\\.([A-Z_]+)\\)")
                .matcher(code);
        while (named.find()) {
            String action = known.get(named.group(1));
            assertTrue("a request this test does not know: " + named.group(1), action != null);
            actions.add(action);
        }
        return actions;
    }

    private static Document manifest() throws Exception {
        return parse("src/main/AndroidManifest.xml");
    }

    private static Document parse(String file) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        return factory.newDocumentBuilder().parse(new File(file));
    }

    /**
     * The home screen says, as it stops, whether a screen of a session is in front of it: the
     * screen of a video heard alone that MoonCast opened attaches only after it stopped, and
     * the clip was left to its sound.
     */
    @Test public void theHomeScreenSaysAsItStopsWhetherAScreenOfASessionIsInFront()
            throws Exception {
        String home = code("MainActivity.java");
        assertTrue(body(home, "protected void onStop(").contains(
                "service.media().onAppHome(false, sessionScreens.inFront());"));
        assertTrue(body(home, "public void onServiceConnected(").contains(
                "service.media().onAppHome(true, false);"));
    }

    /** A source of the app under src/main/java/tv/mooncast/receiver. */
    private static String code(String file) throws Exception {
        // Unit tests run in the directory of the module.
        return new String(Files.readAllBytes(
                new File("src/main/java/tv/mooncast/receiver/" + file).toPath()),
                StandardCharsets.UTF_8);
    }

    /** The body of the method of {@code source} whose declaration holds {@code declared}. */
    private static String body(String source, String declared) {
        Matcher method = Pattern.compile(Pattern.quote(declared) + "[^{]*\\{(.*?)\\n    }\\n",
                Pattern.DOTALL).matcher(source);
        assertTrue("no method " + declared, method.find());
        return method.group(1);
    }
}
