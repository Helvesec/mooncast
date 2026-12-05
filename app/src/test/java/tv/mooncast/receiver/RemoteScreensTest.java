package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static tv.mooncast.receiver.SettingsFlavor.CLASSIC;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.Test;
import tv.mooncast.receiver.RemoteScreens.Answer;
import tv.mooncast.receiver.RemoteScreens.Choice;
import tv.mooncast.receiver.RemoteScreens.Device;
import tv.mooncast.receiver.RemoteScreens.Imposed;
import tv.mooncast.receiver.RemoteScreens.Kind;

/**
 * Which screen "Ouvrir les réglages" of the card that offers the remote of the card opens, one
 * device a line. On
 * the Philips 55OLED807 the card opened the screen of the stubs, which showed a toast and closed
 * in 296 ms (20 November 2026, 11:24:32): the first answer to the screen of Accessibility was
 * taken, whoever gave it.
 */
public class RemoteScreensTest {
    private static final String TV = RemoteScreens.TV_SETTINGS;
    private static final Answer OEMLINK = real(TV, RemoteScreens.LIST_CLASS);
    private static final Answer MAIN = real(TV, RemoteScreens.ANDROID_SETTINGS_CLASS);
    private static final Answer GOOGLE_STUB = real("com.google.android.tv.frameworkpackagestubs",
            "com.google.android.tv.frameworkpackagestubs.Stubs$SettingsStub");
    private static final Answer AOSP_STUB = real("com.android.tv.frameworkpackagestubs",
            "com.android.tv.frameworkpackagestubs.Stubs$SettingsStub");
    private static final Answer SETUP_MENU = real(RemoteScreens.PHILIPS_SETTINGS,
            "org.droidtv.settings.setupmenu.SetupMenuActivity");
    private static final Answer OTHER_SETTINGS = real("com.example.tv.settings",
            "com.example.tv.settings.Home");
    private static final Answer ACCESSIBILITY = real("com.example.tv.settings",
            "com.example.tv.settings.Accessibility");
    private static final Set<String> NONE_CLOSED = Collections.emptySet();
    /** The emulator of the bench: android-36, its settings Classic. */
    private static final Device EMULATOR = device(of(OEMLINK), of(OEMLINK), MAIN, of(MAIN), 36,
            CLASSIC);
    /** The Philips 55OLED807: Android 11, the stub, the link, its menu "Réglages", Classic. */
    private static final Device PHILIPS = philips(MAIN, CLASSIC);

    private static Answer real(String packageName, String className) {
        return new Answer(packageName, className, true, true, true);
    }

    private static List<Answer> of(Answer... answers) {
        return Arrays.asList(answers);
    }

    /** A device without the page of a setting. */
    private static Device device(List<Answer> ordinary, List<Answer> oemLink, Answer main,
            List<Answer> general, int sdk, SettingsFlavor flavor) {
        return new Device(of(), true, ordinary, oemLink, main, general, sdk, flavor);
    }

    /** A Philips of Android 11, its "Paramètres" {@code main}, its settings of {@code flavor}. */
    private static Device philips(Answer main, SettingsFlavor flavor) {
        return device(of(GOOGLE_STUB), of(OEMLINK), main, of(SETUP_MENU), 30, flavor);
    }

    private static Set<String> closed(Answer... answers) {
        Set<String> closed = new HashSet<>();
        for (Answer answer : answers) closed.add(answer.component());
        return closed;
    }

    private static Choice choose(Device device, Set<String> closed) {
        return RemoteScreens.choose(device, closed, null);
    }

    private static void assertChoice(Kind kind, String action, Answer screen,
            String settingsPackage, Choice choice) {
        assertEquals(choice.toString(), kind, choice.kind);
        assertEquals(choice.toString(), action, choice.action);
        assertEquals(choice.toString(), screen == null ? null : screen.packageName,
                choice.packageName);
        assertEquals(choice.toString(), screen == null ? null : screen.className,
                choice.className);
        assertEquals(choice.toString(), settingsPackage, choice.settingsPackage);
    }

    /** The emulator of the bench (android-36): the screen of Accessibility, by its request. */
    @Test public void theEmulatorOpensAccessibilityByItsRequest() {
        assertChoice(Kind.ACCESSIBILITY, RemoteScreens.ORDINARY, OEMLINK, TV,
                choose(EMULATOR, NONE_CLOSED));
        // "Paramètres" of Android is never offered where the general settings are it.
        assertChoice(Kind.SETTINGS, RemoteScreens.GENERAL, MAIN, TV,
                choose(EMULATOR, closed(OEMLINK)));
    }

    /**
     * A Philips television (Android 11): the stub for Accessibility, the link closing
     * itself, "Paramètres" exported, the menu "Réglages" for the general settings: the card
     * opens "Paramètres", two screens before Accessibility (amendment of 20 November 2026,
     * 12 h 25: that Philips does let one go down into the menus below).
     */
    @Test public void aPhilipsOfAndroid11OpensTheSettingsOfAndroid() {
        Choice philips = choose(PHILIPS, NONE_CLOSED);
        assertChoice(Kind.ANDROID_SETTINGS, null, MAIN, RemoteScreens.PHILIPS_SETTINGS, philips);
        assertTrue(philips.philips());
        assertEquals(TV + "/" + RemoteScreens.ANDROID_SETTINGS_CLASS, philips.component());
    }

    /**
     * The same Philips, "Paramètres" closed, not exported, disabled, under a permission
     * MoonCast does not hold, or absent: the menu "Réglages"; that closed too, nothing, the
     * card still knows it is a Philips.
     */
    @Test public void aPhilipsWithoutTheSettingsOfAndroidOpensItsMenu() {
        Answer[] notAScreen = {new Answer(TV, RemoteScreens.ANDROID_SETTINGS_CLASS, true, false,
                true), new Answer(TV, RemoteScreens.ANDROID_SETTINGS_CLASS, false, true, true),
            new Answer(TV, RemoteScreens.ANDROID_SETTINGS_CLASS, true, true, false), null};
        for (Answer main : notAScreen) {
            assertChoice(Kind.SETTINGS, RemoteScreens.GENERAL, SETUP_MENU,
                    RemoteScreens.PHILIPS_SETTINGS, choose(philips(main, CLASSIC), NONE_CLOSED));
        }
        assertChoice(Kind.SETTINGS, RemoteScreens.GENERAL, SETUP_MENU,
                RemoteScreens.PHILIPS_SETTINGS, choose(PHILIPS, closed(MAIN)));
        Choice none = choose(PHILIPS, closed(MAIN, SETUP_MENU));
        assertChoice(Kind.NONE, null, null, RemoteScreens.PHILIPS_SETTINGS, none);
        assertTrue(none.philips());
        assertNull(none.component());
    }

    /**
     * The list of the settings of Android TV, which answers the screen of Accessibility and
     * the link to it from Android 12, opens on X and Vendor only before Android 13: on any
     * other flavor it closes as it is made. On
     * Android 11, 12 and 12L it is tried on X and Vendor alone, by either request; an
     * unknown flavor is Classic. From Android 13 it opens everywhere.
     */
    @Test public void theListIsTriedOnlyWhereItOpens() {
        for (int sdk : new int[] {30, 31, 32}) {
            for (SettingsFlavor flavor : SettingsFlavor.values()) {
                boolean opens = flavor == SettingsFlavor.X || flavor == SettingsFlavor.VENDOR;
                String said = sdk + " " + flavor;
                // By the screen of Accessibility, from Android 12; its general settings
                // "Paramètres" of Android itself.
                Choice byRequest = choose(device(of(OEMLINK), of(OEMLINK), MAIN, of(MAIN), sdk,
                        flavor), NONE_CLOSED);
                assertEquals(said, opens ? Kind.ACCESSIBILITY : Kind.SETTINGS, byRequest.kind);
                assertEquals(said, opens ? RemoteScreens.ORDINARY : RemoteScreens.GENERAL,
                        byRequest.action);
                // By the link alone, the general settings those of a maker.
                Choice byLink = choose(device(of(GOOGLE_STUB), of(OEMLINK), MAIN,
                        of(OTHER_SETTINGS), sdk, flavor), NONE_CLOSED);
                assertEquals(said, opens ? Kind.ACCESSIBILITY : Kind.ANDROID_SETTINGS,
                        byLink.kind);
                assertEquals(said, opens ? RemoteScreens.OEM_LINK : null, byLink.action);
            }
        }
        // Android 13 and after, Classic: the list, by either request.
        for (int sdk : new int[] {33, 34, 36}) {
            assertChoice(Kind.ACCESSIBILITY, RemoteScreens.ORDINARY, OEMLINK, TV,
                    choose(device(of(OEMLINK), of(OEMLINK), MAIN, of(MAIN), sdk, CLASSIC),
                            NONE_CLOSED));
            assertChoice(Kind.ACCESSIBILITY, RemoteScreens.OEM_LINK, OEMLINK,
                    OTHER_SETTINGS.packageName, choose(device(of(GOOGLE_STUB), of(OEMLINK), MAIN,
                            of(OTHER_SETTINGS), sdk, CLASSIC), NONE_CLOSED));
        }
        // Another screen of Accessibility is not the list: tried whatever the flavor.
        assertChoice(Kind.ACCESSIBILITY, RemoteScreens.ORDINARY, ACCESSIBILITY,
                OTHER_SETTINGS.packageName, choose(device(of(ACCESSIBILITY), of(OEMLINK), null,
                        of(OTHER_SETTINGS), 31, CLASSIC), NONE_CLOSED));
        // Of the answers to one request, the first that is tried is taken.
        assertChoice(Kind.ACCESSIBILITY, RemoteScreens.ORDINARY, ACCESSIBILITY, TV,
                choose(device(of(OEMLINK, ACCESSIBILITY), of(), MAIN, of(MAIN), 31, CLASSIC),
                        NONE_CLOSED));
        assertTrue(RemoteScreens.listOpens(ACCESSIBILITY, PHILIPS));
        assertFalse(RemoteScreens.listOpens(OEMLINK, PHILIPS));
        assertTrue(RemoteScreens.listOpens(OEMLINK, philips(MAIN, SettingsFlavor.VENDOR)));
        assertTrue(RemoteScreens.listOpens(real("com.example", RemoteScreens.LIST_CLASS),
                PHILIPS));
    }

    /**
     * The floor of the Philips of Android 11: its link is never tried, whatever flavor is
     * read there, until the reading is seen to say Classic on that television. Elsewhere, on
     * Android 11 of X or Vendor, the link is offered; noted closed, "Paramètres" of Android
     * where the settings are those of a maker, else the general settings.
     */
    @Test public void theLinkOfAPhilipsOfAndroid11StaysUntried() {
        for (SettingsFlavor flavor : SettingsFlavor.values()) {
            assertChoice(Kind.ANDROID_SETTINGS, null, MAIN, RemoteScreens.PHILIPS_SETTINGS,
                    choose(philips(MAIN, flavor), NONE_CLOSED));
        }
        Device other = device(of(GOOGLE_STUB), of(OEMLINK), MAIN, of(OTHER_SETTINGS), 30,
                SettingsFlavor.X);
        assertChoice(Kind.ACCESSIBILITY, RemoteScreens.OEM_LINK, OEMLINK,
                OTHER_SETTINGS.packageName, choose(other, NONE_CLOSED));
        assertChoice(Kind.ACCESSIBILITY, RemoteScreens.OEM_LINK, OEMLINK,
                RemoteScreens.PHILIPS_SETTINGS, choose(device(of(GOOGLE_STUB), of(OEMLINK), MAIN,
                        of(SETUP_MENU), 31, SettingsFlavor.VENDOR), NONE_CLOSED));
        assertChoice(Kind.ANDROID_SETTINGS, null, MAIN, OTHER_SETTINGS.packageName,
                choose(other, closed(OEMLINK)));
        assertChoice(Kind.SETTINGS, RemoteScreens.GENERAL, OTHER_SETTINGS,
                OTHER_SETTINGS.packageName, choose(device(of(GOOGLE_STUB), of(OEMLINK), null,
                        of(OTHER_SETTINGS), 30, SettingsFlavor.X), closed(OEMLINK)));
        assertTrue(RemoteScreens.knownToClose(30, TV, RemoteScreens.PHILIPS_SETTINGS));
        assertFalse(RemoteScreens.knownToClose(31, TV, RemoteScreens.PHILIPS_SETTINGS));
        assertFalse(RemoteScreens.knownToClose(30, "com.example", RemoteScreens.PHILIPS_SETTINGS));
        assertFalse(RemoteScreens.knownToClose(30, TV, OTHER_SETTINGS.packageName));
    }

    /**
     * The first answer that is a real screen, not the first answer: a stub, a screen not
     * exported, under a permission not held, or disabled, is passed over.
     */
    @Test public void onlyARealScreenIsOpened() {
        assertChoice(Kind.SETTINGS, RemoteScreens.GENERAL, OTHER_SETTINGS,
                OTHER_SETTINGS.packageName, choose(device(of(AOSP_STUB), of(), null,
                        of(OTHER_SETTINGS), 34, CLASSIC), NONE_CLOSED));
        assertChoice(Kind.ACCESSIBILITY, RemoteScreens.ORDINARY, ACCESSIBILITY, null,
                choose(device(of(GOOGLE_STUB, ACCESSIBILITY), of(), null, of(), 33, CLASSIC),
                        NONE_CLOSED));
        for (Answer notAScreen : new Answer[] {
            new Answer(ACCESSIBILITY.packageName, ACCESSIBILITY.className, true, false, true),
            new Answer(ACCESSIBILITY.packageName, ACCESSIBILITY.className, true, true, false),
            new Answer(ACCESSIBILITY.packageName, ACCESSIBILITY.className, false, true, true)}) {
            assertFalse(RemoteScreens.opens(notAScreen));
            assertChoice(Kind.SETTINGS, RemoteScreens.GENERAL, OTHER_SETTINGS,
                    OTHER_SETTINGS.packageName, choose(device(of(notAScreen), of(), null,
                            of(OTHER_SETTINGS), 33, CLASSIC), NONE_CLOSED));
        }
        assertTrue(RemoteScreens.opens(ACCESSIBILITY));
        assertFalse(RemoteScreens.opens(GOOGLE_STUB));
        assertFalse(RemoteScreens.opens(null));
    }

    /**
     * Nothing to open: no answer, every screen closed, or the stubs alone. The package of the
     * settings is that of the first general answer that is not a stub, closed or not.
     */
    @Test public void nothingToOpen() {
        assertChoice(Kind.NONE, null, null, null,
                choose(device(of(), of(), null, of(), 30, CLASSIC), NONE_CLOSED));
        assertChoice(Kind.NONE, null, null, OTHER_SETTINGS.packageName,
                choose(device(of(ACCESSIBILITY), of(), null, of(OTHER_SETTINGS), 33, CLASSIC),
                        closed(ACCESSIBILITY, OTHER_SETTINGS)));
        assertChoice(Kind.NONE, null, null, null, choose(device(of(GOOGLE_STUB), of(), null,
                of(GOOGLE_STUB), 30, CLASSIC), NONE_CLOSED));
    }

    /**
     * What a bench imposes, to see on its emulator the cards of a television it is not: the
     * kind the choice starts from, taken where the device has its screen whatever the rules
     * say, the kinds after it as on the device; and the package of the general settings.
     */
    @Test public void aBenchImposesTheKindAndThePackageOfTheSettings() {
        Imposed philipsAndroid = new Imposed(Kind.ANDROID_SETTINGS,
                RemoteScreens.PHILIPS_SETTINGS);
        // The emulator, whose general settings are "Paramètres" of Android itself.
        assertChoice(Kind.ANDROID_SETTINGS, null, MAIN, RemoteScreens.PHILIPS_SETTINGS,
                RemoteScreens.choose(EMULATOR, NONE_CLOSED, philipsAndroid));
        // Closed there: the general settings, which are the same screen, then nothing.
        assertChoice(Kind.NONE, null, null, RemoteScreens.PHILIPS_SETTINGS,
                RemoteScreens.choose(EMULATOR, closed(MAIN), philipsAndroid));
        assertChoice(Kind.SETTINGS, RemoteScreens.GENERAL, MAIN, RemoteScreens.PHILIPS_SETTINGS,
                RemoteScreens.choose(EMULATOR, NONE_CLOSED,
                        new Imposed(Kind.SETTINGS, RemoteScreens.PHILIPS_SETTINGS)));
        assertChoice(Kind.NONE, null, null, TV, RemoteScreens.choose(EMULATOR, NONE_CLOSED,
                new Imposed(Kind.NONE, null)));
        // The link a Philips of Android 11 closes, imposed: tried all the same; so is the
        // list of an Android 12 of Classic.
        Imposed accessibility = new Imposed(Kind.ACCESSIBILITY, null);
        assertChoice(Kind.ACCESSIBILITY, RemoteScreens.OEM_LINK, OEMLINK,
                RemoteScreens.PHILIPS_SETTINGS,
                RemoteScreens.choose(PHILIPS, NONE_CLOSED, accessibility));
        assertChoice(Kind.ACCESSIBILITY, RemoteScreens.ORDINARY, OEMLINK, TV,
                RemoteScreens.choose(device(of(OEMLINK), of(OEMLINK), MAIN, of(MAIN), 31,
                        CLASSIC), NONE_CLOSED, accessibility));
        // The package alone: the choice of the device, under the rules, with that package.
        Imposed packageAlone = new Imposed(null, RemoteScreens.PHILIPS_SETTINGS);
        assertChoice(Kind.ACCESSIBILITY, RemoteScreens.ORDINARY, OEMLINK,
                RemoteScreens.PHILIPS_SETTINGS,
                RemoteScreens.choose(EMULATOR, NONE_CLOSED, packageAlone));
        assertChoice(Kind.ANDROID_SETTINGS, null, MAIN, RemoteScreens.PHILIPS_SETTINGS,
                RemoteScreens.choose(device(of(OEMLINK), of(OEMLINK), MAIN, of(MAIN), 31,
                        CLASSIC), NONE_CLOSED, packageAlone));
        assertEquals(Kind.ANDROID_SETTINGS, RemoteScreens.named("android-settings"));
        assertEquals(Kind.ACCESSIBILITY, RemoteScreens.named("accessibility"));
        assertEquals(Kind.SETTINGS, RemoteScreens.named("settings"));
        assertEquals(Kind.NONE, RemoteScreens.named("none"));
        assertNull(RemoteScreens.named("menu"));
    }

    private static final Answer PAGE = real(TV, RemoteScreens.SERVICE_PAGE_CLASS);

    /**
     * A device of {@code sdk} whose settings are of {@code flavor}, that answers {@code page}
     * to the request of the page of a setting and finds the info of the service or not; the
     * list of Accessibility by both requests, "Paramètres" of Android its general settings.
     */
    private static Device withPage(List<Answer> page, boolean serviceFound, int sdk,
            SettingsFlavor flavor) {
        return new Device(page, serviceFound, of(OEMLINK), of(OEMLINK), MAIN, of(MAIN), sdk,
                flavor);
    }

    /**
     * The page of the setting itself comes first where all of it holds: on X and on Vendor, the image Google TV of the SDK (Android 16,
     * Vendor) among them, and on an Android 12 of those flavors too.
     */
    @Test public void thePageOfTheSettingComesFirstOnXAndVendor() {
        for (SettingsFlavor flavor : new SettingsFlavor[] {SettingsFlavor.X,
            SettingsFlavor.VENDOR}) {
            for (int sdk : new int[] {31, 33, 36}) {
                Choice page = choose(withPage(of(PAGE), true, sdk, flavor), NONE_CLOSED);
                assertChoice(Kind.SERVICE_PAGE, RemoteScreens.SERVICE_PAGE, PAGE, TV, page);
                assertEquals(TV + "/" + RemoteScreens.SERVICE_PAGE_CLASS, page.component());
            }
        }
        // The first answer that makes the page is taken, a stub passed over.
        assertChoice(Kind.SERVICE_PAGE, RemoteScreens.SERVICE_PAGE, PAGE, TV, choose(withPage(
                of(GOOGLE_STUB, PAGE), true, 36, SettingsFlavor.VENDOR), NONE_CLOSED));
        assertTrue(Kind.SERVICE_PAGE.oneChance());
        for (Kind kind : Kind.values()) {
            assertEquals(kind.toString(), kind == Kind.SERVICE_PAGE, kind.oneChance());
        }
    }

    /**
     * Never on Classic, TwoPanel or an unknown flavor (a text unread or of no flavor), where
     * the page closes as it is made; the list then, as before.
     */
    @Test public void neverThePageOnAnotherFlavor() {
        for (SettingsFlavor flavor : new SettingsFlavor[] {CLASSIC, SettingsFlavor.TWO_PANEL,
            SettingsFlavor.UNKNOWN, SettingsFlavor.of(""), SettingsFlavor.of("vendor")}) {
            assertChoice(Kind.ACCESSIBILITY, RemoteScreens.ORDINARY, OEMLINK, TV,
                    choose(withPage(of(PAGE), true, 36, flavor), NONE_CLOSED));
        }
    }

    /**
     * Never without the info of the service, which the page is made of and the app never
     * makes; never if its screen is not exported, is disabled, asks for a permission not
     * held, is a stub, or is another screen or of another package: the list.
     */
    @Test public void neverThePageWithoutTheServiceNorElsewhereThanItsScreen() {
        assertChoice(Kind.ACCESSIBILITY, RemoteScreens.ORDINARY, OEMLINK, TV,
                choose(withPage(of(PAGE), false, 36, SettingsFlavor.VENDOR), NONE_CLOSED));
        for (Answer notThePage : new Answer[] {
            new Answer(TV, RemoteScreens.SERVICE_PAGE_CLASS, true, false, true),
            new Answer(TV, RemoteScreens.SERVICE_PAGE_CLASS, false, true, true),
            new Answer(TV, RemoteScreens.SERVICE_PAGE_CLASS, true, true, false),
            real("com.example.tv.settings", RemoteScreens.SERVICE_PAGE_CLASS),
            real("com.example.tv.settings", "com.example.tv.settings.ServicePage"),
            real(TV, RemoteScreens.LIST_CLASS), GOOGLE_STUB}) {
            assertChoice(Kind.ACCESSIBILITY, RemoteScreens.ORDINARY, OEMLINK, TV,
                    choose(withPage(of(notThePage), true, 36, SettingsFlavor.VENDOR),
                            NONE_CLOSED));
        }
        assertChoice(Kind.ACCESSIBILITY, RemoteScreens.ORDINARY, OEMLINK, TV,
                choose(withPage(of(), true, 36, SettingsFlavor.VENDOR), NONE_CLOSED));
        assertTrue(RemoteScreens.makesThePage(PAGE));
        assertFalse(RemoteScreens.makesThePage(real("com.example",
                RemoteScreens.SERVICE_PAGE_CLASS)));
    }

    /**
     * Noted closed, or tried once already at this opening: the list, by its request; on a
     * Vendor of Android 12 too, where the list opens. The floor of the Philips of Android 11
     * holds for the page as for the link: a flavor misread there opens neither.
     */
    @Test public void thePagePassedOverLeadsToTheList() {
        Set<String> page = closed(PAGE);
        assertChoice(Kind.ACCESSIBILITY, RemoteScreens.ORDINARY, OEMLINK, TV,
                choose(withPage(of(PAGE), true, 36, SettingsFlavor.VENDOR), page));
        assertChoice(Kind.ACCESSIBILITY, RemoteScreens.ORDINARY, OEMLINK, TV,
                choose(withPage(of(PAGE), true, 31, SettingsFlavor.X), page));
        Device philips = new Device(of(PAGE), true, of(GOOGLE_STUB), of(OEMLINK), MAIN,
                of(SETUP_MENU), 30, SettingsFlavor.VENDOR);
        assertChoice(Kind.ANDROID_SETTINGS, null, MAIN, RemoteScreens.PHILIPS_SETTINGS,
                choose(philips, NONE_CLOSED));
    }

    /**
     * "service-page", the word of a bench, imposes the page where the device has its screen
     * and the info of the service, whatever the flavor: on the emulator of Android TV,
     * Classic, the card of one step, then its close and the list. Never without the info.
     */
    @Test public void aBenchImposesThePage() {
        Imposed page = new Imposed(Kind.SERVICE_PAGE, null);
        assertChoice(Kind.SERVICE_PAGE, RemoteScreens.SERVICE_PAGE, PAGE, TV,
                RemoteScreens.choose(withPage(of(PAGE), true, 36, CLASSIC), NONE_CLOSED, page));
        assertChoice(Kind.ACCESSIBILITY, RemoteScreens.ORDINARY, OEMLINK, TV,
                RemoteScreens.choose(withPage(of(PAGE), true, 36, CLASSIC), closed(PAGE), page));
        assertChoice(Kind.ACCESSIBILITY, RemoteScreens.ORDINARY, OEMLINK, TV,
                RemoteScreens.choose(withPage(of(PAGE), false, 36, CLASSIC), NONE_CLOSED, page));
        // After it, the kinds as on the device: the list of an Android 12 of Classic closes.
        assertChoice(Kind.SETTINGS, RemoteScreens.GENERAL, MAIN, TV, RemoteScreens.choose(
                withPage(of(PAGE), true, 31, CLASSIC), closed(PAGE), page));
        assertEquals(Kind.SERVICE_PAGE, RemoteScreens.named("service-page"));
        // Another kind imposed passes the page over.
        assertChoice(Kind.ACCESSIBILITY, RemoteScreens.ORDINARY, OEMLINK, TV,
                RemoteScreens.choose(withPage(of(PAGE), true, 36, SettingsFlavor.VENDOR),
                        NONE_CLOSED, new Imposed(Kind.ACCESSIBILITY, null)));
    }

    /** The two packages of the stubs of the system are stubs; the settings of Android TV not. */
    @Test public void theStubsAreKnownByTheirPackage() {
        assertTrue(RemoteScreens.stub("com.google.android.tv.frameworkpackagestubs"));
        assertTrue(RemoteScreens.stub("com.android.tv.frameworkpackagestubs"));
        assertFalse(RemoteScreens.stub(TV));
        assertFalse(RemoteScreens.stub(null));
    }
}
