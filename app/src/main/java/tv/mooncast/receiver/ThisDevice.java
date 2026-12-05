package tv.mooncast.receiver;

import android.app.UiModeManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Configuration;

/**
 * Reads the kind of the device the app runs on; see {@link DeviceKind}. A bench may impose
 * one, for as long as the process of the app lives; see {@link BenchRun}.
 */
public final class ThisDevice {
    private ThisDevice() {}

    static DeviceKind kind(Context context) {
        DeviceKind imposed = BenchRun.options().deviceKind;
        if (imposed != null) return imposed;
        UiModeManager mode = context.getSystemService(UiModeManager.class);
        return DeviceKind.of(
                mode != null && mode.getCurrentModeType() == Configuration.UI_MODE_TYPE_TELEVISION,
                context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_LEANBACK));
    }

    /** True for a television or a box, as {@link #kind} reads it, a bench's kind included. */
    public static boolean isTelevision(Context context) {
        return kind(context) == DeviceKind.TELEVISION;
    }
}
