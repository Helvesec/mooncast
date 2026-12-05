package tv.mooncast.receiver;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.PowerManager;
import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * Tells when the display of the device goes off and when it comes back on, which is how an
 * app learns that the device went to sleep and woke up. The system says both only to those
 * who ask while they run, which the service does for as long as it lives; what happened
 * before it asked is not said again, and is read by {@link #on}.
 */
final class DisplayPower extends BroadcastReceiver {
    private final Context context;
    private final ReceiverLog log;
    private Runnable wentOff;
    private Runnable cameOn;

    DisplayPower(Context context, ReceiverLog log) {
        this.context = context;
        this.log = log;
    }

    /** Starts running {@code off} and {@code on}, on the thread of {@code main}. */
    void watch(Handler main, Runnable off, Runnable on) {
        IntentFilter both = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        both.addAction(Intent.ACTION_SCREEN_ON);
        try {
            // Both are sent by the system alone, to whoever asked for them.
            context.registerReceiver(this, both, null, main);
            wentOff = off;
            cameOn = on;
        } catch (RuntimeException refused) {
            // Nothing will tell when the device wakes: it stays announced as it was.
            log.warn("The display cannot be watched", refused);
        }
    }

    /**
     * Whether the display is on right now, as the system counts it for what it says here:
     * on while the device is awake or shows its screensaver, off while it sleeps.
     */
    boolean on() {
        return context.getSystemService(PowerManager.class).isInteractive();
    }

    void close() {
        if (cameOn == null) return;
        wentOff = null;
        cameOn = null;
        context.unregisterReceiver(this);
    }

    @Override public void onReceive(Context from, Intent said) {
        if (cameOn == null) return;
        if (Intent.ACTION_SCREEN_OFF.equals(said.getAction())) {
            wentOff.run();
        } else if (Intent.ACTION_SCREEN_ON.equals(said.getAction())) {
            cameOn.run();
        }
    }
}
