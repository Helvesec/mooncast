package tv.mooncast.receiver;

import android.app.ActivityManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.provider.Settings;

/**
 * The one place the app asks Android whether the viewer allowed it to display over other
 * apps, read again each time: the viewer may give the permission or take it back at any time.
 */
final class OverlayAccess {
    private OverlayAccess() {}

    /** Whether a card can be laid over the other apps now, and a session open its screen. */
    static boolean allowed(Context context) {
        return Settings.canDrawOverlays(context);
    }

    /**
     * How a session can get its screen while another app is in front; see
     * {@link MirrorScreenAccess}.
     */
    static MirrorScreenAccess read(Context context) {
        return MirrorScreenAccess.of(allowed(context),
                context.getSystemService(ActivityManager.class).isLowRamDevice(),
                context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_LEANBACK));
    }
}
