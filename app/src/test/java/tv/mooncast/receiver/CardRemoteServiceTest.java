package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

/**
 * The service of accessibility the viewer may turn on so that Down at the bottom of the
 * launcher gives the card of the music the remote, read
 * from the sources: what it asks Android for, and what it reads of what Android gives it. It
 * asks for no content of the screens; it filters the keys only while a card of the music is
 * laid; it reads of an event its type and its app, and of a key its code, action, repeats
 * and time. It logs key timing diagnostics and runs on a television only.
 */
public class CardRemoteServiceTest {
    private static String file(String path) throws Exception {
        return new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.UTF_8);
    }

    private static String service() throws Exception {
        return file("src/github/java/tv/mooncast/receiver/CardRemoteService.java")
                .replaceAll("\\s+", " ");
    }

    private static String hearing() throws Exception {
        return file("src/main/java/tv/mooncast/receiver/CardRemoteHearing.java")
                .replaceAll("\\s+", " ");
    }

    /** What the service declares: the window changes at rest, the right to ask for the keys. */
    @Test public void theServiceAsksForNoContentOfTheScreens() throws Exception {
        String declared = file("src/github/res/xml/card_remote_service.xml");
        assertTrue(declared.contains("android:accessibilityEventTypes=\"typeWindowStateChanged\""));
        assertTrue(declared.contains("android:canRequestFilterKeyEvents=\"true\""));
        assertTrue(declared.contains("android:description=\"@string/card_remote_description\""));
        for (String asked : new String[] {"canRetrieveWindowContent", "accessibilityFlags",
                "flagRequestFilterKeyEvents", "canPerformGestures", "canTakeScreenshot",
                "canRequestTouchExploration", "typeAllMask", "typeViewFocused",
                "isAccessibilityTool"}) {
            assertFalse(asked, declared.contains(asked));
        }
    }

    /** Android is asked for keys and focus moves only while a card is laid. */
    @Test public void keyFilteringIsRequestedOnlyWhileACardIsLaid() throws Exception {
        String service = service();
        int laid = service.indexOf("@Override public void cardLaid(boolean laid) {");
        assertTrue(laid > 0);
        String told = service.substring(laid, service.indexOf("setServiceInfo(info);", laid));
        assertTrue(told.contains("if (laid) { info.flags |= "
                + "AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS; info.eventTypes |= "
                + "AccessibilityEvent.TYPE_VIEW_FOCUSED;"));
        assertTrue(told.contains("} else { info.flags &= "
                + "~AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS; info.eventTypes &= "
                + "~AccessibilityEvent.TYPE_VIEW_FOCUSED;"));
        // Asked for there, given up there, and nowhere else.
        assertEquals(2, count(service, "FLAG_REQUEST_FILTER_KEY_EVENTS;"));
        assertEquals(1, count(service, "setServiceInfo("));
        // Already delivered keys obey CardRemoteHearingTest and CardOpeningKeysTest:
        // ordinary keys pass without a card, while a duplicate opening OK stays kept.
    }

    /**
     * The service hands all it reads to {@link CardRemoteHearing}, where the tests hold what
     * is done with it: the keys, the events, the card laid and lifted, and the packages whose
     * windows leave the app in front as it was.
     */
    @Test public void theServiceHandsWhatItHearsOn() throws Exception {
        String service = service();
        assertTrue(service.contains("hearing = new CardRemoteHearing(getPackageName(), "
                + "main::postDelayed, link);"));
        assertTrue(service.contains("@Override protected boolean onKeyEvent(KeyEvent key) { "
                + "if (hearing == null) return false; "
                + "KeyDelay.card(key.getEventTime(), SystemClock.uptimeMillis(), new LogcatLog()); "
                + "return hearing.key(key.getKeyCode(), "
                + "key.getAction() == KeyEvent.ACTION_DOWN, key.getRepeatCount(), "
                + "key.getEventTime()); }"));
        assertTrue(service.contains("@Override public void onAccessibilityEvent("
                + "AccessibilityEvent event) { if (hearing == null) return; CharSequence of = "
                + "event.getPackageName(); if (event.getEventType() == "
                + "AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) { ((ReceiverApp) getApplication())"
                + ".bubblePlacement() .windowSeen(of == null ? null : of.toString()); } "
                + "hearing.event(event.getEventType(), of == null ? "
                + "null : of.toString(), SystemClock.uptimeMillis()); }"));
        assertTrue(service.contains("TYPE_VIEW_FOCUSED; hearing.laid(homeAnswers()); } else {"));
        assertTrue(service.contains("TYPE_VIEW_FOCUSED; hearing.lifted(); }"));
        assertTrue(hearing().contains("aside = Set.of(ownPackage, SYSTEM_UI);"));
        assertTrue(hearing().contains("new CardReach(aside, later,"));
        assertTrue(hearing().contains("static final String SYSTEM_UI = \"com.android.systemui\";"));
    }

    /**
     * The service asks for every app that answers MAIN/HOME, with its priority, and for no
     * default one: without a launcher chosen Android answers its own chooser, which the card
     * took for the launcher, and never took the remote on a Philips television.
     */
    @Test public void theServiceAsksForEveryLauncherAndNoDefault() throws Exception {
        String service = service();
        assertTrue(service.contains("getPackageManager().queryIntentActivities( new Intent("
                + "Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)"));
        assertTrue(service.contains("new Launchers.Candidate(home.activityInfo.packageName, "
                + "home.priority)"));
        assertFalse(service.contains("MATCH_DEFAULT_ONLY"));
        assertFalse(service.contains("resolveActivity"));
        assertTrue(hearing().contains("reach.onCardLaid(Launchers.of(answers, aside));"));
    }

    /** All the service reads of an event, and of a key: nothing of what the screen shows. */
    @Test public void theServiceReadsTheTypeAndTheAppOfAnEventAndTheCodeOfAKey()
            throws Exception {
        String service = service() + " " + hearing();
        assertEquals(new TreeSet<>(Set.of("getEventType", "getPackageName")),
                calls(service, "event"));
        assertEquals(new TreeSet<>(Set.of("getAction", "getEventTime", "getKeyCode",
                "getRepeatCount")), calls(service, "key"));
        for (String reading : new String[] {"getRootInActiveWindow", "getWindows", "getSource",
                "getText", "getClassName", "getContentDescription", "findFocus",
                "getCharacters", "getUnicodeChar", "getDisplayLabel", "getRecord"}) {
            assertFalse(reading, service.contains(reading));
        }
    }

    @Test public void theServiceDocumentsItsKeyTimingDiagnostics() throws Exception {
        String serviceContract = service().split("\\*/", 2)[0];
        assertTrue(serviceContract.contains("{@code Key late late_ms=N}"));
        assertTrue(serviceContract.contains("{@code Key duplicate_ok interval_ms=N}"));
        String hearingContract = hearing().split("\\*/", 2)[0];
        assertTrue(hearingContract.contains("{@code Key duplicate_ok interval_ms=N}"));
    }

    /** The delegated messages are covered by CardOpeningKeysTest and CardKeyDelayTest. */
    @Test public void theServiceLogsOnlyFixedMessagesAndKeyTiming() throws Exception {
        String delay = "KeyDelay.card(key.getEventTime(), SystemClock.uptimeMillis(), "
                + "new LogcatLog());";
        String duplicate = "OkPress.afterCardOpen(code, down, repeats, atMs, false, new LogcatLog());";
        String serviceSource = service();
        String hearingSource = hearing();
        assertEquals(1, count(serviceSource, delay));
        assertEquals(1, count(hearingSource, duplicate));
        String service = serviceSource.replace(delay, "") + " " + hearingSource.replace(duplicate, "");
        // A logger can otherwise be used only for direct, fixed service messages.
        String withoutFixedLogs = service
                .replace("LogcatLog log = new LogcatLog();", "")
                .replaceAll("new LogcatLog\\(\\)\\.info\\(\"[^\"]*\"\\);", "")
                .replaceAll("\\blog\\.info\\(\"[^\"]*\"\\);", "");
        assertFalse(withoutFixedLogs.contains("LogcatLog"));
        assertFalse(Pattern.compile("\\blog\\b").matcher(
                withoutFixedLogs.replaceAll("/\\*.*?\\*/", "")).find());
        assertFalse(service.contains("RemoteOffer."));
        Matcher said = Pattern.compile("\\.info\\(([^;]*)\\);").matcher(service);
        int lines = 0;
        while (said.find()) {
            lines++;
            assertTrue(said.group(1), said.group(1).matches("\"[^\"]*\""));
        }
        assertTrue(lines > 0);
        for (String written : new String[] {"warn(", "Log.", "FileOutputStream",
                "getSharedPreferences", "openFileOutput", "getFilesDir", "System.out"}) {
            assertFalse(written, service.contains(written));
        }
    }

    /** On a telephone or a tablet the service turns itself off, and gives no card the remote. */
    @Test public void theServiceRunsOnATelevisionOnly() throws Exception {
        String service = service();
        int connected = service.indexOf("@Override protected void onServiceConnected() {");
        int notTv = service.indexOf("if (ThisDevice.kind(this) != DeviceKind.TELEVISION) {",
                connected);
        int off = service.indexOf("disableSelf(); return; }", notTv);
        int linked = service.indexOf("link.connected(this);", connected);
        assertTrue(connected > 0 && notTv > connected && off > notTv && linked > off);
    }

    /** Stopped or dead, the service leaves the remote to the app in front. */
    @Test public void theServiceStoppedGivesTheRemoteBack() throws Exception {
        String service = service();
        assertTrue(service.contains("@Override public boolean onUnbind(Intent intent) "
                + "{ disconnect(); return super.onUnbind(intent); }"));
        assertTrue(service.contains("@Override public void onDestroy() { disconnect();"));
        assertTrue(service.contains("link.disconnected(this);"));
    }

    /**
     * The manifest declares the service as Android asks, bound by the system alone, and asks
     * to see which app is the launcher: without it, the app took the settings of Android for
     * the launcher.
     */
    @Test public void theManifestDeclaresTheServiceAndAsksForTheLauncher() throws Exception {
        String manifest = file("src/github/AndroidManifest.xml").replaceAll("\\s+", " ");
        assertTrue(manifest.contains("<service android:name=\".CardRemoteService\" "
                + "android:exported=\"true\" android:label=\"@string/card_remote_name\" "
                + "android:permission=\"android.permission.BIND_ACCESSIBILITY_SERVICE\">"));
        assertTrue(manifest.contains("<action android:name="
                + "\"android.accessibilityservice.AccessibilityService\" />"));
        assertTrue(manifest.contains("<meta-data android:name=\"android.accessibilityservice\" "
                + "android:resource=\"@xml/card_remote_service\" />"));
        String common = file("src/main/AndroidManifest.xml").replaceAll("\\s+", " ");
        assertTrue(common.contains("<intent> <action android:name="
                + "\"android.intent.action.MAIN\" /> <category android:name="
                + "\"android.intent.category.HOME\" /> </intent>"));
    }

    /**
     * The name and the words of the service in the settings, in both languages of the app:
     * what it hears of the keys, and that at rest it learns which app comes to the front, the
     * one thing it hears then (card_remote_service.xml).
     */
    @Test public void theSettingsSayWhatTheServiceDoesAndDoesNot() throws Exception {
        for (String language : new String[] {"values", "values-fr"}) {
            String texts = file("src/main/res/" + language + "/strings.xml");
            assertTrue(language, texts.contains("<string name=\"card_remote_name\">"));
            assertTrue(language, texts.contains("<string name=\"card_remote_description\">"));
        }
        String english = file("src/main/res/values/strings.xml");
        assertTrue(english.contains("MoonCast knows which button on the remote you press, but"
                + " only while the box is shown."));
        assertTrue(english.contains("The rest of the time, it knows which app has just opened,"
                + " only to know when the home screen is shown."));
        assertTrue(english.contains("It cannot read what is written on the screen, and it does"
                + " not keep anything."));
        String french = file("src/main/res/values-fr/strings.xml");
        assertTrue(french.contains("MoonCast sait sur quelle touche de la télécommande vous"
                + " appuyez, mais seulement pendant que l’encadré est affiché."));
        assertTrue(french.contains("Le reste du temps, il sait quelle appli vient de s’ouvrir,"
                + " uniquement pour savoir quand l’écran d’accueil est affiché."));
        assertTrue(french.contains("Il ne peut pas lire ce qui est écrit à l’écran, et il ne"
                + " retient rien."));
    }

    private static int count(String text, String part) {
        int found = 0;
        for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + 1)) found++;
        return found;
    }

    /** The methods called on {@code name}, as {@code name.method(}. */
    private static Set<String> calls(String text, String name) {
        Set<String> called = new TreeSet<>();
        Matcher call = Pattern.compile("\\b" + name + "\\.([a-zA-Z]+)\\(").matcher(text);
        while (call.find()) called.add(call.group(1));
        return called;
    }
}
