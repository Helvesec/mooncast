package tv.mooncast.receiver;

import android.content.Context;
import android.provider.Settings;

/**
 * Whether the home card offers the service that gives the card of the music the remote,
 * after the messages of today
 * ({@link HomeMessages.Message#REMOTE}): on a television, the permission to display over
 * other apps given (without it no card is laid), the service off. The app cannot turn the
 * service on: the viewer does, in the settings, where Android warns them; the card says the
 * steps ({@link RemoteWords}). The app has no settings of its own (the product design): the home
 * card is the one place where this offer can come back.
 *
 * <p>So it is made at each opening of the app while the service is off, and nothing of it is
 * kept: an answer, "Plus tard" or "Ouvrir les réglages", holds until the next opening, as for the
 * other messages of the card ({@link HomeAnswers}). It was made once, an empty file among the files
 * of the app keeping the answer, and once more when the service had run since, a second file:
 * on an emulator, where the service had run under a version before that second file
 * and a forced stop had turned it off, the card never offered it again, and only some twenty
 * presses in the settings of Android were left (20 November 2026). Those two files, left on a
 * device by a version before, are no longer read.
 *
 * <p>An opening of the app, for this offer as for every message of the card:
 * <ul>
 *   <li>a new home screen: the app opened while its screen is closed (Back, "Fermer", a screen
 *       of a session that closed the card laid over other apps, or a new process);
 *   <li>the home screen in front again after the viewer left it otherwise than below: Home or
 *       another app; on a television without the permission Home does not close it, and
 *       coming back to it is opening the app again, whether from the launcher, the
 *       notification of the service ({@link ServiceNotice}), the alert of a screen not shown
 *       ({@link ScreenAlerts}) or a click on the card of the music ({@link CardTouch}).
 * </ul>
 * Not an opening: the screen the system builds again (a telephone turned); a screen of a
 * session that lay over it and gives it back; the device asleep and woken; coming back from
 * the setting or the dialog the card opened, the screen of Accessibility "Ouvrir les réglages"
 * opened among them. A request handed again to the home screen ({@code onNewIntent}, "singleTop")
 * changes nothing by itself: it is an opening when the screen had been left, not while it is
 * in front. The screen of Accessibility left by Home, and MoonCast opened again (the launcher,
 * the notification, the alert, the card of the music), is an opening: the request comes to
 * the home screen that stopped under that screen, which Back does not bring
 * ({@link HomeAnswers#openingRequested}). Brought back from the recent apps, which hand it no
 * request, the home screen goes on as it was left.
 */
final class RemoteOffer {
    static final String SERVICE_CLASS = "tv.mooncast.receiver.CardRemoteService";

    private RemoteOffer() {}

    /**
     * Whether the card offers the service now, until it is answered at this opening. Where
     * no screen of the settings can be opened the card still says the way, with "Continuer"
     * alone (the settings-flow rule, 20 November 2026: "leave nothing to chance").
     *
     * @param television the device is a television
     * @param overlayAllowed the app may display over other apps
     * @param serviceOn the viewer turned the service on
     */
    static boolean due(boolean television, boolean overlayAllowed, boolean serviceOn) {
        return television && overlayAllowed && !serviceOn;
    }

    /**
     * What the log says of the screen of the settings the card opens: the one chosen while
     * the card offers the service ({@code offered}), else that none is asked for. A screen
     * never read since the home screen was built said "null", which reads as NONE.
     */
    static String screenSaid(boolean offered, RemoteScreens.Choice screen) {
        return offered ? "the remote of the card opens " + screen
                : "the screen for the remote of the card is not asked for: the card does not"
                        + " offer the service";
    }

    /** Whether the card offers the service now, on this device: see {@link #due}. */
    static boolean dueOn(Context context) {
        return BuildConfig.CARD_REMOTE_AVAILABLE && due(
                ThisDevice.kind(context) == DeviceKind.TELEVISION,
                OverlayAccess.allowed(context), serviceOn(context));
    }

    /** Whether the viewer turned the service on, as the settings of Android say. */
    static boolean serviceOn(Context context) {
        return BuildConfig.CARD_REMOTE_AVAILABLE
                && lists(Settings.Secure.getString(context.getContentResolver(),
                        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), context.getPackageName(),
                        SERVICE_CLASS);
    }

    /**
     * Whether {@code enabled}, the services of accessibility turned on as the settings of
     * Android list them ("package/Class" each, ":" between them, null for none), holds the
     * class {@code className} of the package {@code packageName}: in full, or in the short
     * form "package/.Class" where the class lies in the package.
     */
    static boolean lists(String enabled, String packageName, String className) {
        if (enabled == null) return false;
        for (String each : enabled.split(":")) {
            int slash = each.indexOf('/');
            if (slash < 0) continue;
            String listedPackage = each.substring(0, slash);
            String listedClass = each.substring(slash + 1);
            if (listedClass.startsWith(".")) listedClass = listedPackage + listedClass;
            if (listedPackage.equals(packageName) && listedClass.equals(className)) return true;
        }
        return false;
    }
}
