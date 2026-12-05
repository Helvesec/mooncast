package tv.mooncast.receiver;

import android.annotation.SuppressLint;
import android.content.Context;
import android.net.wifi.WifiManager;
import android.os.PowerManager;
import java.util.ArrayList;
import java.util.List;
import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * The two locks of the system a sender is served under; see {@link SessionLocks} for when
 * they are held. Both are kept by the system in the name of the app, need the permission
 * {@code WAKE_LOCK}, and are given back by the system itself should the process die.
 *
 * <p>The Wi-Fi lock asks for low latency: the radio stays out of the power saving in which
 * it sleeps between beacons and takes what arrived meanwhile in bursts, which a picture or a
 * sound that has its time to be shown at pays for in delay. The system honours it while the
 * display is on and the app is in front, which is where the screens of a session are.
 *
 * <p>The lock of the processor is a partial one: it keeps the processor running and nothing
 * else, neither the display nor the radio. A session that only plays sound goes on from the
 * service when its viewer has left its screen and the display has gone off; without the lock
 * the device may then stop the threads that receive and play it.
 */
final class RadioLocks {
    /** The name both locks are listed under by the system, as "dumpsys" shows them. */
    static final String TAG = LogcatLog.TAG + ":session";

    private RadioLocks() {}

    /** The locks of this device, none of them taken. */
    static SessionLocks of(Context context, ReceiverLog log) {
        List<SessionLocks.Lock> locks = new ArrayList<>();
        WifiManager wifi = context.getSystemService(WifiManager.class);
        // Null on a device without Wi-Fi, where there is no radio to keep out of its sleep.
        if (wifi != null) locks.add(lowLatency(wifi));
        PowerManager power = context.getSystemService(PowerManager.class);
        if (power != null) locks.add(awake(power));
        return new SessionLocks(locks, log);
    }

    private static SessionLocks.Lock lowLatency(WifiManager wifi) {
        WifiManager.WifiLock lock =
                wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, TAG);
        // Held or not, with no count to keep: release() is then safe whatever happened.
        lock.setReferenceCounted(false);
        return new SessionLocks.Lock() {
            @Override public String name() { return "Wi-Fi low latency"; }

            @Override public void take() { lock.acquire(); }

            @Override public void giveBack() { lock.release(); }
        };
    }

    private static SessionLocks.Lock awake(PowerManager power) {
        PowerManager.WakeLock lock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, TAG);
        lock.setReferenceCounted(false);
        return new SessionLocks.Lock() {
            @Override public String name() { return "processor awake"; }

            // Without a time limit: a session lasts as long as its sender wants, and every
            // way it ends gives the lock back.
            @SuppressLint("WakelockTimeout")
            @Override public void take() { lock.acquire(); }

            @Override public void giveBack() { lock.release(); }
        };
    }
}
