package tv.mooncast.receiver;

import android.content.Context;
import android.content.Intent;
import android.os.PowerManager;

/** An explicit opening may wake the device; an automatic return only uses an awake device. */
final class MusicDisplay {
    static final String WAKE = "tv.mooncast.receiver.music.WAKE";
    static final String REQUEST = "tv.mooncast.receiver.music.REQUEST";

    private MusicDisplay() {}

    /** Uses the same sleep boundary as DisplayPower, including an interactive screensaver. */
    static boolean lit(Context context) {
        PowerManager power = context.getSystemService(PowerManager.class);
        return power != null && power.isInteractive();
    }

    /** Missing intent or intention is an automatic return, with no permission to wake. */
    static boolean requested(Intent intent) {
        return intent != null && intent.getBooleanExtra(WAKE, false);
    }

    /** A window keeps the identity of its own request through binding and reconstruction. */
    static long requestId(Intent intent) {
        return intent == null ? 0 : intent.getLongExtra(REQUEST, 0);
    }
}
