package tv.mooncast.receiver;

import android.net.wifi.WifiManager;
import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * Keeps multicast packets coming in over Wi-Fi while the receiver is announced. A Wi-Fi
 * interface normally drops the packets that are not addressed to the device itself, and the
 * questions senders ask to find a receiver are multicast: without them the receiver is
 * announced once, then never answers, and disappears from the senders' menus.
 */
final class MulticastReception {
    private final WifiManager.MulticastLock lock;
    private final ReceiverLog log;

    /** @param wifi null on a device without Wi-Fi, where there is nothing to keep open */
    MulticastReception(WifiManager wifi, ReceiverLog log) {
        this.log = log;
        WifiManager.MulticastLock created = null;
        if (wifi != null) {
            created = wifi.createMulticastLock(LogcatLog.TAG);
            // Held or not, with no count to keep: release() is then safe whatever happened.
            created.setReferenceCounted(false);
        }
        lock = created;
    }

    void open() {
        if (lock == null) return;
        try {
            lock.acquire();
        } catch (RuntimeException refused) {
            log.warn("Multicast reception over Wi-Fi could not be kept on; senders may not "
                    + "find the receiver", refused);
        }
    }

    void close() {
        if (lock == null) return;
        try {
            lock.release();
        } catch (RuntimeException alreadyReleased) {
            // Nothing is held any more, which is what was wanted.
        }
    }
}
