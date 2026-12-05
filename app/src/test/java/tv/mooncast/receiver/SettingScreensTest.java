package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

/**
 * The screens of the system a card opens open in a task of their own. Opened in the task of
 * MoonCast, the screen of Accessibility that "Ouvrir les réglages" opened, left by Home, stayed in
 * it: it came in front of the launcher at the end of each screen of a session, and behind the
 * home card when MoonCast was opened again.
 * Read from the sources: an Intent of Android cannot be built without it.
 */
public class SettingScreensTest {
    private static String source(String name) throws Exception {
        return new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/" + name + ".java").toPath()),
                StandardCharsets.UTF_8).replaceAll("\\s+", " ");
    }

    private static int count(String text, String part) {
        Matcher found = Pattern.compile(Pattern.quote(part)).matcher(text);
        int count = 0;
        while (found.find()) count++;
        return count;
    }

    /** Each screen is built in one place, and there it is given a task of its own. */
    @Test public void eachScreenOpensInATaskOfItsOwn() throws Exception {
        String screens = source("SettingScreens");
        assertEquals(1, count(screens, "new Intent("));
        // Emptied first: a task of the settings this screen opened before came back as it
        // was left, the general panel in front if the viewer had opened it over the screen
        // asked for.
        assertTrue(screens.contains("private static Intent inItsOwnTask(String action) { "
                + "return new Intent(action).addFlags( "
                + "Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK); }"));
        assertEquals(1, count(screens, "FLAG_ACTIVITY_CLEAR_TASK"));
        // The network and the date (first), and both screens of the overlay.
        assertTrue(screens.contains("Intent setting = inItsOwnTask(action);"));
        assertTrue(screens.contains("Intent ofThisApp = "
                + "inItsOwnTask(Settings.ACTION_MANAGE_OVERLAY_PERMISSION) .setData("));
        assertTrue(screens.contains("Intent ofAllApps = "
                + "inItsOwnTask(Settings.ACTION_MANAGE_OVERLAY_PERMISSION);"));
        // The screen of the remote of the card, and what is asked of the device to choose it.
        assertTrue(screens.contains("Intent screen = inItsOwnTask(choice.action).setClassName("
                + "choice.packageName, choice.className);"));
        assertTrue(screens.contains("queryIntentActivities( inItsOwnTask(action), 0)"));
        assertEquals(6, count(screens, "inItsOwnTask("));
        assertFalse(screens.contains("setFlags("));
    }

    /**
     * What the device answers is read of its package manager, each value of each answer:
     * none of them is written in. Nothing else of the choice is out of reach of
     * RemoteScreensTest.
     */
    @Test public void theScreenOfTheRemoteIsChosenFromWhatTheDeviceAnswers() throws Exception {
        String screens = source("SettingScreens");
        assertTrue(screens.contains("RemoteScreens.Device device = new RemoteScreens.Device( "
                + "answers(context, RemoteScreens.SERVICE_PAGE), serviceInfo(context) != null, "
                + "answers(context, RemoteScreens.ORDINARY), "
                + "answers(context, RemoteScreens.OEM_LINK), androidSettings(context), "
                + "answers(context, RemoteScreens.GENERAL), Build.VERSION.SDK_INT, "
                + "flavor(context)); return RemoteScreens.choose(device, passedOver, "
                + "BenchRun.options().remoteScreen);"));
        assertTrue(screens.contains("getActivityInfo( new ComponentName(RemoteScreens.TV_SETTINGS,"
                + " RemoteScreens.ANDROID_SETTINGS_CLASS), 0)"));
        assertTrue(screens.contains("boolean appEnabled = screen.applicationInfo == null || "
                + "screen.applicationInfo.enabled; return new RemoteScreens.Answer("
                + "screen.packageName, screen.name, screen.enabled && appEnabled, "
                + "screen.exported, screen.permission == null || "
                + "context.checkSelfPermission(screen.permission) == "
                + "PackageManager.PERMISSION_GRANTED);"));
        assertEquals(1, count(screens, "new RemoteScreens.Answer("));
        assertFalse(screens.contains("RemoteScreens.Answer(true"));
        assertFalse(Pattern.compile("Answer\\([^;]*\\b(true|false)\\b").matcher(screens).find());
        assertTrue(screens.contains("if (choice.kind == RemoteScreens.Kind.NONE) return null;"));
    }

    /**
     * The flavor of the settings is read of their resources, by the name they give it,
     * without opening any screen; once for the process, and written to the log with what was
     * read and how long it took, when the accessibility settings are offered by the build.
     */
    @Test public void theFlavorIsReadOfTheResourcesOfTheSettingsOnce() throws Exception {
        String screens = source("SettingScreens");
        int start = screens.indexOf("static SettingsFlavor flavor(Context context) {");
        assertTrue(start > 0);
        String flavor = screens.substring(start, screens.indexOf("return flavor; }", start));
        assertTrue(screens.contains("private static final String FLAVOR_TEXT = "
                + "\"config_tvSettingsFlavor\";"));
        assertTrue(screens.contains("@SuppressLint(\"DiscouragedApi\")"));
        assertTrue(flavor, flavor.startsWith("static SettingsFlavor flavor(Context context) { "
                + "if (!BuildConfig.CARD_REMOTE_AVAILABLE) return SettingsFlavor.UNKNOWN; "
                + "if (flavor != null) return flavor;"));
        assertTrue(flavor, flavor.contains("context.getPackageManager().getResourcesForApplication("
                + " RemoteScreens.TV_SETTINGS);"));
        assertTrue(flavor, flavor.contains("theirs.getIdentifier(FLAVOR_TEXT, \"string\", "
                + "RemoteScreens.TV_SETTINGS);"));
        assertTrue(flavor, flavor.contains("flavor = SettingsFlavor.of(text);"));
        assertTrue(flavor, flavor.contains("new LogcatLog().info("));
        assertFalse(flavor, flavor.contains("startActivity"));
        assertFalse(flavor, flavor.contains("Intent"));
        assertEquals(1, count(screens, "flavor = "));
        assertEquals(1, count(screens, "getResourcesForApplication("));
    }

    /**
     * The flavor is read, and its line written to the log, on every television, whether the
     * card offers the service or not. Read only with the screens the card opens, it was never
     * read where the service is on already, as on a Philips television after an update, whose
     * line the plan waits for before its floor goes.
     */
    @Test public void theFlavorIsReadOnEveryTelevisionTheServiceOnOrNot() throws Exception {
        String home = source("MainActivity");
        int looked = home.indexOf("private void lookAgain() {");
        assertTrue(looked > 0);
        String look = home.substring(looked, home.indexOf("private void ", looked + 10));
        int read = look.indexOf("if (ThisDevice.kind(this) == DeviceKind.TELEVISION) "
                + "SettingScreens.flavor(this);");
        int offered = look.indexOf("offersRemote = RemoteOffer.dueOn(this); "
                + "if (offersRemote) remote.read();");
        assertTrue(look, read > 0 && offered > read);
        assertEquals(1, count(home, "SettingScreens.flavor("));
        assertFalse(look, look.contains("if (offersRemote) {"));
        // Asked every second this screen is in front, it is read once for the process.
        assertTrue(source("SettingScreens").contains("if (flavor != null) return flavor;"));
    }

    /**
     * The page of the setting is handed the info of the service of the card's remote taken as
     * it is from the list of the services installed, under the name the page reads it by;
     * never one the app makes, and never opened without it. No other screen is handed anything.
     */
    @Test public void thePageIsHandedTheInfoOfTheServiceAsTheSystemListsIt() throws Exception {
        String screens = source("SettingScreens");
        assertTrue(screens.contains("private static final String SERVICE_INFO = "
                + "\"accessibilityServiceInfo\";"));
        assertTrue(screens.contains("if (choice.kind != RemoteScreens.Kind.SERVICE_PAGE) "
                + "return screen; AccessibilityServiceInfo info = serviceInfo(context); "
                + "return info == null ? null : screen.putExtra(SERVICE_INFO, info);"));
        assertEquals(1, count(screens, "putExtra("));
        assertTrue(screens.contains("for (AccessibilityServiceInfo each : "
                + "manager.getInstalledAccessibilityServiceList()) {"));
        assertTrue(screens.contains("if (service != null && "
                + "context.getPackageName().equals(service.packageName) && "
                + "RemoteOffer.SERVICE_CLASS.equals(service.name)) { return each; }"));
        assertEquals(1, count(screens, "return each;"));
        assertFalse(screens.contains("new AccessibilityServiceInfo("));
        assertFalse(screens.contains("setResolveInfo("));
        // The kind of the screen says whether the way gives it one chance, before it is made:
        // a page that cannot be made is noted closed, not the screen of the departure before.
        String remote = source("RemoteSetting");
        int made = remote.indexOf("Intent setting = SettingScreens.of(home, screen);");
        int left = remote.indexOf("trip.left(screen.component(), screen.kind.oneChance(), "
                + "SystemClock.uptimeMillis());");
        int refused = remote.indexOf("if (setting == null) throw");
        assertTrue(made > 0 && left > made && refused > left);
        assertTrue(remote.contains("screen = SettingScreens.remote(home, trip.passedOver());"));
    }

    /** What opens them starts them as they are given, its own task left to them. */
    @Test public void theCardsOpenThemAsTheyAreGiven() throws Exception {
        for (String opener : new String[] {"MainActivity", "FailureCardActivity",
            "RemoteSetting"}) {
            String source = source(opener);
            assertFalse(opener, source.contains("setting.setFlags("));
            assertFalse(opener, source.contains("settings.setFlags("));
            assertFalse(opener, source.contains("startActivityForResult("));
        }
        String home = source("MainActivity");
        for (String screen : new String[] {"network(this)", "overlay(this)"}) {
            int got = home.indexOf("Intent setting = SettingScreens." + screen + ";");
            assertTrue(screen, got > 0);
            assertTrue(screen, home.indexOf("startActivity(setting);", got) > got);
        }
        String remote = source("RemoteSetting");
        int got = remote.indexOf("Intent setting = SettingScreens.of(home, screen);");
        assertTrue(got > 0 && remote.indexOf("home.startActivity(setting);", got) > got);
        String failure = source("FailureCardActivity");
        assertTrue(failure.contains("case NETWORK: return SettingScreens.network(this);"));
        assertTrue(failure.contains("case DATE: return SettingScreens.date(this);"));
        assertTrue(failure.contains("private void open(Intent settings) { try { "
                + "startActivity(settings);"));
    }
}
