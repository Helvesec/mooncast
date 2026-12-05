package tv.mooncast.receiver;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Which screen "Ouvrir les réglages" of the card that offers the remote of the card opens, from
 * what the device answers to three requests and of one screen it names, and from the flavor of its settings. The first answer of each that is a real screen
 * ({@link #opens}), made explicit, so that neither a screen of the stubs of the system nor
 * a chooser is ever shown:
 * <ol>
 *   <li>the page of the setting itself ({@link #SERVICE_PAGE}), where all of it holds: the
 *       screen of the settings of Android TV that makes it ({@link #SERVICE_PAGE_CLASS})
 *       answers, their flavor is X or Vendor, the info of the service is found to hand it,
 *       and the page was neither noted closed nor tried once at this opening ({@link
 *       Kind#oneChance}); never on the Philips of Android 11 ({@link #knownToClose}). Seen on
 *       the image Google TV of the SDK, Vendor: one step, "Activer" then "OK";
 *   <li>the screen of Accessibility ({@link #ORDINARY}): the emulator of the bench;
 *   <li>the link of the makers of televisions to it ({@link #OEM_LINK}), but not on a Philips
 *       of Android 11, where it closes itself in 250 ms ({@link #knownToClose}), a floor
 *       until the flavor is seen read there;
 *   <li>the screen "Paramètres" of Android ({@link #ANDROID_SETTINGS_CLASS}), where the
 *       general settings are those of the maker ({@link #GENERAL} held by another package):
 *       on a Philips television it is exported, two screens before Accessibility;
 *   <li>the general settings ({@link #GENERAL}): the menu "Réglages" of a Philips;
 *   <li>nothing.
 * </ol>
 * Of the first two, the list of the settings of Android TV ({@link #LIST_CLASS}), which
 * answers both from Android 12, is tried only where it opens: on X and Vendor, or from
 * Android 13 ({@link #listOpens}).
 * On the Philips 55OLED807, on 20 November 2026 at 11:24:32, the first request answered with
 * the screen of the stubs alone, which showed a toast and closed in 296 ms: the card opened
 * it, and it led nowhere. A screen passed over at this opening of the app ({@code passedOver}:
 * noted closed, or the page tried once already) is left, and the next one is offered.
 *
 * <p>Nothing of Android here: what the device answers is read by {@link SettingScreens}.
 */
final class RemoteScreens {
    /**
     * What kind of screen "Ouvrir les réglages" opens, which says what the card tells to do
     * there.
     */
    enum Kind {
        /**
         * The page of the setting of the service itself, its name for title: "Activer", then
         * the "OK" of the warning of Android.
         */
        SERVICE_PAGE,
        /** The screen of Accessibility, where the service is listed. */
        ACCESSIBILITY,
        /** "Paramètres" of Android, where the device preferences lead to Accessibility. */
        ANDROID_SETTINGS,
        /** The general settings of the device, from where the viewer finds Accessibility. */
        SETTINGS,
        /** None: the card tells the way through the settings the viewer opens. */
        NONE;

        /**
         * Whether a screen of this kind has one chance at each opening of the app: tried once
         * without the service turned on, it is passed over until the next opening
         * ({@link RemoteTrip}). The page of the setting alone: on a screen it does not expect it
         * may open empty and stay, and coming back from it by Back, the viewer would be offered
         * it again without end.
         */
        boolean oneChance() {
            return this == SERVICE_PAGE;
        }
    }

    /**
     * The page of the setting of one service of accessibility, on the settings of Android TV
     * from Android 12: no constant of Android names it.
     */
    static final String SERVICE_PAGE =
            "android.settings.ACCESSIBILITY_SHORTCUT_SERVICES_TV_OEM_LINK";
    /** The screen of the settings of Android TV that makes the page of the setting. */
    static final String SERVICE_PAGE_CLASS =
            "com.android.tv.settings.oemlink.AccessibilityServiceActivity";
    static final String ORDINARY = "android.settings.ACCESSIBILITY_SETTINGS";
    /** No constant of Android names it. */
    static final String OEM_LINK = "android.settings.ACCESSIBILITY_TV_OEM_LINK";
    static final String GENERAL = "android.settings.SETTINGS";
    /** The settings of Android TV, which hold Accessibility. */
    static final String TV_SETTINGS = "com.android.tv.settings";
    /** "Paramètres" of Android TV, which has no request of its own: it is named. */
    static final String ANDROID_SETTINGS_CLASS = "com.android.tv.settings.MainSettings";
    /**
     * The list of Accessibility of the settings of Android TV, which answers {@link #OEM_LINK}
     * and, from Android 12, {@link #ORDINARY}.
     */
    static final String LIST_CLASS =
            "com.android.tv.settings.oemlink.AccessibilitySettingsActivity";
    /** The general settings of a Philips: its menu "Réglages". */
    static final String PHILIPS_SETTINGS = "org.droidtv.settings";
    /** The packages of the stubs of the system, which answer with a toast. */
    private static final String STUBS = ".frameworkpackagestubs";
    /** The Android where the link of a Philips closes itself (sdk of Android 11). */
    private static final int PHILIPS_CLOSING_SDK = 30;
    /** The first Android whose settings open their list on every flavor (sdk of Android 13). */
    private static final int LIST_ON_EVERY_FLAVOR_SDK = 33;

    private RemoteScreens() {}

    /** What the device answers to each request of the choice, and what it is. */
    static final class Device {
        /** The answers to {@link #SERVICE_PAGE}, in the order of the device. */
        final List<Answer> page;
        /**
         * Whether the info of the service of the card's remote is in the list of the services
         * of accessibility installed: the page of the setting is made of it, never of one made
         * by the app.
         */
        final boolean serviceFound;
        /** The answers to {@link #ORDINARY}, in the order of the device. */
        final List<Answer> ordinary;
        /** The answers to {@link #OEM_LINK}. */
        final List<Answer> oemLink;
        /** What the device says of {@link #ANDROID_SETTINGS_CLASS}; null when it has none. */
        final Answer androidSettings;
        /** The answers to {@link #GENERAL}. */
        final List<Answer> general;
        /** The version of Android. */
        final int sdk;
        /** The flavor of the settings of Android TV, read once for the process. */
        final SettingsFlavor flavor;

        Device(List<Answer> page, boolean serviceFound, List<Answer> ordinary,
                List<Answer> oemLink, Answer androidSettings, List<Answer> general, int sdk,
                SettingsFlavor flavor) {
            this.page = page;
            this.serviceFound = serviceFound;
            this.ordinary = ordinary;
            this.oemLink = oemLink;
            this.androidSettings = androidSettings;
            this.general = general;
            this.sdk = sdk;
            this.flavor = flavor;
        }
    }

    /** One answer of the device to a request, as its package manager tells it. */
    static final class Answer {
        final String packageName;
        final String className;
        /** The screen and its app are enabled. */
        final boolean enabled;
        final boolean exported;
        /** It asks no permission, or one MoonCast holds. */
        final boolean permitted;

        Answer(String packageName, String className, boolean enabled, boolean exported,
                boolean permitted) {
            this.packageName = packageName;
            this.className = className;
            this.enabled = enabled;
            this.exported = exported;
            this.permitted = permitted;
        }

        /** "package/class", as a screen closed is noted. */
        String component() {
            return packageName + "/" + className;
        }
    }

    /**
     * What a bench imposes of the choice, to see on its emulator the cards of a television
     * it is not ({@link BenchOptions#EXTRA_REMOTE_SCREEN}): the kind the choice starts from,
     * that kind taken where the device has its screen whatever the rules say, the kinds
     * after it as on the device; and the package of the general settings.
     */
    static final class Imposed {
        /** Null for the choice of the device from its start. */
        final Kind kind;
        /** Null for the package the device answers. */
        final String settingsPackage;

        Imposed(Kind kind, String settingsPackage) {
            this.kind = kind;
            this.settingsPackage = settingsPackage;
        }

        @Override public boolean equals(Object other) {
            return other instanceof Imposed && kind == ((Imposed) other).kind
                    && Objects.equals(settingsPackage, ((Imposed) other).settingsPackage);
        }

        @Override public int hashCode() {
            return Objects.hash(kind, settingsPackage);
        }

        @Override public String toString() {
            return (kind == null ? "the screen of the device" : kind.toString())
                    + (settingsPackage == null ? "" : ", the settings of " + settingsPackage);
        }
    }

    /** The screen chosen. */
    static final class Choice {
        final Kind kind;
        /** The request it opens by, null for one named alone or for none. */
        final String action;
        /** The screen, null for none. */
        final String packageName;
        final String className;
        /**
         * The package of the general settings, whatever opens: that of the first answer to
         * {@link #GENERAL} that is not a stub, closed or not; null when none answers. The words
         * depend on it: a Philips stays a Philips when nothing opens.
         */
        final String settingsPackage;

        Choice(Kind kind, String action, String packageName, String className,
                String settingsPackage) {
            this.kind = kind;
            this.action = action;
            this.packageName = packageName;
            this.className = className;
            this.settingsPackage = settingsPackage;
        }

        /** "package/class", null for none. */
        String component() {
            return packageName == null ? null : packageName + "/" + className;
        }

        /** Whether the general settings are the menu of a Philips. */
        boolean philips() {
            return PHILIPS_SETTINGS.equals(settingsPackage);
        }

        @Override public boolean equals(Object other) {
            if (!(other instanceof Choice)) return false;
            Choice that = (Choice) other;
            return kind == that.kind && Objects.equals(action, that.action)
                    && Objects.equals(packageName, that.packageName)
                    && Objects.equals(className, that.className)
                    && Objects.equals(settingsPackage, that.settingsPackage);
        }

        @Override public int hashCode() {
            return Objects.hash(kind, action, packageName, className, settingsPackage);
        }

        @Override public String toString() {
            return kind + (packageName == null ? "" : " " + component())
                    + (settingsPackage == null ? "" : ", settings of " + settingsPackage);
        }
    }

    /** Whether {@code packageName} is a package of the stubs of the system. */
    static boolean stub(String packageName) {
        return packageName != null && packageName.endsWith(STUBS);
    }

    /** Whether {@code answer} is a screen that opens: no stub, exported, permitted, enabled. */
    static boolean opens(Answer answer) {
        return answer != null && !stub(answer.packageName) && answer.exported
                && answer.permitted && answer.enabled;
    }

    /**
     * Whether the link to Accessibility, held by {@code linkPackage}, is known to close
     * itself: on a Philips of Android 11 (sdk 30, the general settings of
     * {@code org.droidtv.settings}), "Activity is not supported in current flavor", 250 ms
     * after it was opened (the Philips 55OLED807, 20 November 2026). It is not tried there:
     * the viewer would see a flicker, then another card. To take away the day a Philips of
     * sdk 30 opens it.
     */
    static boolean knownToClose(int sdk, String linkPackage, String settingsPackage) {
        return sdk == PHILIPS_CLOSING_SDK && TV_SETTINGS.equals(linkPackage)
                && PHILIPS_SETTINGS.equals(settingsPackage);
    }

    /**
     * Whether {@code screen}, an answer to the screen of Accessibility or to the link to it,
     * opens on {@code device}: any screen but the list of the settings of Android TV
     * ({@link #LIST_CLASS}), and that one on X and Vendor, or from Android 13. Before, on
     * another flavor, it closes as it is made: on
     * the Philips 55OLED807, Android 11 and Classic, by the link; on an Android 12 of Classic,
     * by the screen of Accessibility itself, which would open and close before the detour.
     */
    static boolean listOpens(Answer screen, Device device) {
        boolean list = TV_SETTINGS.equals(screen.packageName)
                && LIST_CLASS.equals(screen.className);
        return !list || device.flavor.opensTheLinks() || device.sdk >= LIST_ON_EVERY_FLAVOR_SDK;
    }

    /** Whether {@code screen} is the screen of the settings of Android TV that makes the page. */
    static boolean makesThePage(Answer screen) {
        return TV_SETTINGS.equals(screen.packageName)
                && SERVICE_PAGE_CLASS.equals(screen.className);
    }

    /**
     * The screen "Ouvrir les réglages" opens on {@code device}; see the class.
     *
     * @param passedOver the screens passed over at this opening of the app, "package/class":
     *        noted closed, or of one chance and tried once ({@link RemoteTrip#passedOver})
     * @param imposed what a bench imposes; null, the ordinary case
     */
    static Choice choose(Device device, Set<String> passedOver, Imposed imposed) {
        String settingsPackage = imposed != null && imposed.settingsPackage != null
                ? imposed.settingsPackage : settingsPackage(device.general);
        Kind from = imposed == null || imposed.kind == null ? Kind.SERVICE_PAGE : imposed.kind;
        if (from == Kind.SERVICE_PAGE && device.serviceFound) {
            boolean ruled = ruled(Kind.SERVICE_PAGE, imposed);
            Answer page = first(device.page, passedOver, RemoteScreens::makesThePage);
            if (page != null && !(ruled && (!device.flavor.opensTheLinks()
                    || knownToClose(device.sdk, page.packageName, settingsPackage)))) {
                return chosen(Kind.SERVICE_PAGE, SERVICE_PAGE, page, settingsPackage);
            }
        }
        if (from.compareTo(Kind.ACCESSIBILITY) <= 0) {
            boolean ruled = ruled(Kind.ACCESSIBILITY, imposed);
            Predicate<Answer> tried = answer -> !ruled || listOpens(answer, device);
            Answer screen = first(device.ordinary, passedOver, tried);
            if (screen != null) {
                return chosen(Kind.ACCESSIBILITY, ORDINARY, screen, settingsPackage);
            }
            Answer link = first(device.oemLink, passedOver, tried);
            if (link != null && !(ruled
                    && knownToClose(device.sdk, link.packageName, settingsPackage))) {
                return chosen(Kind.ACCESSIBILITY, OEM_LINK, link, settingsPackage);
            }
        }
        // Only where the general settings are those of a maker: elsewhere they are this very
        // screen, which the next step finds by its request.
        boolean ofAMaker = settingsPackage != null && !TV_SETTINGS.equals(settingsPackage);
        Answer androidSettings = device.androidSettings;
        if ((from.compareTo(Kind.ACCESSIBILITY) <= 0 && ofAMaker || from == Kind.ANDROID_SETTINGS)
                && opens(androidSettings) && !passedOver.contains(androidSettings.component())) {
            return chosen(Kind.ANDROID_SETTINGS, null, androidSettings, settingsPackage);
        }
        if (from != Kind.NONE) {
            Answer settings = first(device.general, passedOver, answer -> true);
            if (settings != null) {
                return chosen(Kind.SETTINGS, GENERAL, settings, settingsPackage);
            }
        }
        return new Choice(Kind.NONE, null, null, null, settingsPackage);
    }

    /**
     * Whether the rules of the device hold for {@code kind}: unless a bench imposes that very
     * kind, which is then taken where the device has its screen whatever they say.
     */
    private static boolean ruled(Kind kind, Imposed imposed) {
        return imposed == null || imposed.kind != kind;
    }

    /** The kind a bench names by its word, or null for a word that is none. */
    static Kind named(String word) {
        switch (word) {
            case "service-page": return Kind.SERVICE_PAGE;
            case "accessibility": return Kind.ACCESSIBILITY;
            case "android-settings": return Kind.ANDROID_SETTINGS;
            case "settings": return Kind.SETTINGS;
            case "none": return Kind.NONE;
            default: return null;
        }
    }

    /** The package of the first answer to the general settings that is not a stub. */
    private static String settingsPackage(List<Answer> general) {
        for (Answer answer : general) {
            if (answer != null && answer.packageName != null && !stub(answer.packageName)) {
                return answer.packageName;
            }
        }
        return null;
    }

    /**
     * The first of {@code answers} that opens, is not noted closed and is {@code tried}, or
     * null.
     */
    private static Answer first(List<Answer> answers, Set<String> closed,
            Predicate<Answer> tried) {
        for (Answer answer : answers) {
            if (opens(answer) && !closed.contains(answer.component()) && tried.test(answer)) {
                return answer;
            }
        }
        return null;
    }

    private static Choice chosen(Kind kind, String action, Answer screen,
            String settingsPackage) {
        return new Choice(kind, action, screen.packageName, screen.className, settingsPackage);
    }
}
