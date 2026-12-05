package tv.mooncast.receiver;

import android.util.Log;
import tv.mooncast.receiver.airplay.ReceiverLog;

/** Sends what the receiver reports to logcat, under one tag for the whole app. */
public final class LogcatLog implements ReceiverLog {
    public static final String TAG = "MoonCast";

    @Override public void info(String message) {
        Log.i(TAG, message);
    }

    @Override public void warn(String message, Throwable cause) {
        Log.w(TAG, message, cause);
    }
}
