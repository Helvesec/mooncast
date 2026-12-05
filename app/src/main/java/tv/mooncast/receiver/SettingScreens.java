package tv.mooncast.receiver;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.annotation.SuppressLint;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.content.res.Resources;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.view.accessibility.AccessibilityManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The screens of the system a card opens: each is null on a device that has none, and the
 * card then does not offer it. The home card and the card of a failure find them here, and
 * the manifest asks to see each of them.
 *
 * <p>Each opens in a task of its own, emptied first ({@link #inItsOwnTask}): opened in the
 * task of MoonCast, the screen of Accessibility the viewer left by Home stayed in it, came in
 * front of the launcher again at the end of each screen of a session, and was seen behind the
 * home card when MoonCast was opened again.
 */
final class SettingScreens {
    /** The text of the settings of Android TV that names their flavor. */
    private static final String FLAVOR_TEXT = "config_tvSettingsFlavor";
    /**
     * The extra the page of the setting reads the info of its service from: no constant of
     * Android names it.
     */
    private static final String SERVICE_INFO = "accessibilityServiceInfo";
    /** The flavor of their settings, read once for the process ({@link #flavor}); null before. */
    private static SettingsFlavor flavor;

    private SettingScreens() {}

    /**
     * The screen of the network: the one of Wi-Fi, which on a television holds the wired
     * network too, else the list of the networks.
     */
    static Intent network(Context context) {
        return first(context, Settings.ACTION_WIFI_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS);
    }

    /** The screen of the date and the time, for a clock that seems wrong. */
    static Intent date(Context context) {
        return first(context, Settings.ACTION_DATE_SETTINGS);
    }

    /**
     * The screen that holds "Display over other apps": the one of this app where the system
     * has it, else the list of all apps.
     */
    static Intent overlay(Context context) {
        Intent ofThisApp = inItsOwnTask(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
                .setData(Uri.parse("package:" + context.getPackageName()));
        if (ofThisApp.resolveActivity(context.getPackageManager()) != null) return ofThisApp;
        Intent ofAllApps = inItsOwnTask(Settings.ACTION_MANAGE_OVERLAY_PERMISSION);
        return ofAllApps.resolveActivity(context.getPackageManager()) != null ? ofAllApps : null;
    }

    /**
     * The screen "Ouvrir les réglages" of the card that offers the remote of the card opens, where
     * the viewer finds the service that gives it ({@code CardRemoteService}): chosen by
     * {@link RemoteScreens} from what this device answers and is, the screens
     * {@code passedOver} left.
     */
    static RemoteScreens.Choice remote(Context context, Set<String> passedOver) {
        RemoteScreens.Device device = new RemoteScreens.Device(
                answers(context, RemoteScreens.SERVICE_PAGE), serviceInfo(context) != null,
                answers(context, RemoteScreens.ORDINARY),
                answers(context, RemoteScreens.OEM_LINK), androidSettings(context),
                answers(context, RemoteScreens.GENERAL), Build.VERSION.SDK_INT, flavor(context));
        return RemoteScreens.choose(device, passedOver, BenchRun.options().remoteScreen);
    }

    /**
     * The flavor of the settings of Android TV, read of their resources without opening any
     * of their screens, once for the process: what is read,
     * and how long it took, goes to the log, for the next install on a television to say it.
     * Unread, it is {@link SettingsFlavor#UNKNOWN}, taken for Classic. Used from the main
     * thread only.
     */
    @SuppressLint("DiscouragedApi") // The identifier belongs to another app's resources.
    static SettingsFlavor flavor(Context context) {
        if (!BuildConfig.CARD_REMOTE_AVAILABLE) return SettingsFlavor.UNKNOWN;
        if (flavor != null) return flavor;
        long start = System.nanoTime();
        String text = null;
        String read;
        try {
            Resources theirs = context.getPackageManager().getResourcesForApplication(
                    RemoteScreens.TV_SETTINGS);
            int id = theirs.getIdentifier(FLAVOR_TEXT, "string", RemoteScreens.TV_SETTINGS);
            if (id != 0) text = theirs.getString(id);
            read = id == 0 ? "no text " + FLAVOR_TEXT : "\"" + text + "\"";
        } catch (PackageManager.NameNotFoundException | RuntimeException unread) {
            read = "nothing: " + unread;
        }
        flavor = SettingsFlavor.of(text);
        new LogcatLog().info(String.format(Locale.ROOT, "The settings of %s are of the flavor"
                + " %s: read %s in %.1f ms", RemoteScreens.TV_SETTINGS, flavor, read,
                (System.nanoTime() - start) / 1e6));
        return flavor;
    }

    /**
     * The screen of {@code choice}, made explicit: its request, if it has one, goes to that
     * screen and to no other, neither a stub nor a chooser; null for none. The page of the
     * setting is handed the info of the service as the system lists it, and is none when the
     * system lists it no more: it is never opened without it, nor with one made here.
     */
    static Intent of(Context context, RemoteScreens.Choice choice) {
        if (!BuildConfig.CARD_REMOTE_AVAILABLE) return null;
        if (choice.kind == RemoteScreens.Kind.NONE) return null;
        Intent screen = inItsOwnTask(choice.action).setClassName(choice.packageName,
                choice.className);
        if (choice.kind != RemoteScreens.Kind.SERVICE_PAGE) return screen;
        AccessibilityServiceInfo info = serviceInfo(context);
        return info == null ? null : screen.putExtra(SERVICE_INFO, info);
    }

    /**
     * The info of the service of the card's remote ({@code CardRemoteService}) taken as it is
     * from the list of the services of accessibility installed, where the page of the setting
     * looks for it; null when it is not there.
     */
    private static AccessibilityServiceInfo serviceInfo(Context context) {
        if (!BuildConfig.CARD_REMOTE_AVAILABLE) return null;
        AccessibilityManager manager = context.getSystemService(AccessibilityManager.class);
        if (manager == null) return null;
        for (AccessibilityServiceInfo each : manager.getInstalledAccessibilityServiceList()) {
            ResolveInfo resolved = each.getResolveInfo();
            ServiceInfo service = resolved == null ? null : resolved.serviceInfo;
            if (service != null && context.getPackageName().equals(service.packageName)
                    && RemoteOffer.SERVICE_CLASS.equals(service.name)) {
                return each;
            }
        }
        return null;
    }

    /** What the device answers to {@code action}, in its order. */
    private static List<RemoteScreens.Answer> answers(Context context, String action) {
        List<RemoteScreens.Answer> answers = new ArrayList<>();
        for (ResolveInfo each : context.getPackageManager().queryIntentActivities(
                inItsOwnTask(action), 0)) {
            if (each.activityInfo != null) answers.add(answer(context, each.activityInfo));
        }
        return answers;
    }

    /** What the device says of "Paramètres" of Android, which no request opens; null for none. */
    private static RemoteScreens.Answer androidSettings(Context context) {
        try {
            return answer(context, context.getPackageManager().getActivityInfo(
                    new ComponentName(RemoteScreens.TV_SETTINGS,
                            RemoteScreens.ANDROID_SETTINGS_CLASS), 0));
        } catch (PackageManager.NameNotFoundException absent) {
            return null;
        }
    }

    /** The answer {@code screen} is, as its package manager tells it. */
    private static RemoteScreens.Answer answer(Context context, ActivityInfo screen) {
        boolean appEnabled = screen.applicationInfo == null || screen.applicationInfo.enabled;
        return new RemoteScreens.Answer(screen.packageName, screen.name,
                screen.enabled && appEnabled, screen.exported,
                screen.permission == null || context.checkSelfPermission(screen.permission)
                        == PackageManager.PERMISSION_GRANTED);
    }

    /** The screen of the first of {@code actions} this device has, or null. */
    private static Intent first(Context context, String... actions) {
        for (String action : actions) {
            Intent setting = inItsOwnTask(action);
            if (setting.resolveActivity(context.getPackageManager()) != null) return setting;
        }
        return null;
    }

    /**
     * The screen of {@code action}, in a task of its own: Home leaves it in the settings, and
     * Back from it comes back to where the viewer was. The task is emptied first and the
     * screen asked for becomes its root: a task of the settings this screen opened before was
     * brought back as it was left, the general panel in front when the viewer had opened the
     * settings over it since, and a Back was needed to reach the screen asked for.
     */
    private static Intent inItsOwnTask(String action) {
        return new Intent(action).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
    }
}
