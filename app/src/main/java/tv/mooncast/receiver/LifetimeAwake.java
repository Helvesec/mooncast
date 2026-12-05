package tv.mooncast.receiver;

import android.content.Context;
import android.os.PowerManager;
import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * Keeps the processor awake for {@link LifetimeWatch}, wherever nothing else does: through
 * the last minute of a receiver nobody uses, and from one look to the next for a sender
 * that is only connected. A partial lock of the system, which keeps the processor running
 * and nothing else, taken for a time after which the system gives it back by itself. It
 * needs the permission {@code WAKE_LOCK}, as the locks of a session do.
 */
final class LifetimeAwake implements LifetimeWatch.Awake {
    /** The name the lock is listed under by the system, as "dumpsys power" shows it. */
    static final String TAG = LogcatLog.TAG + ":lifetime";
    /** What the log says when the system will not take the lock. */
    static final String REFUSED = "The system refused to keep the processor awake up to"
            + " the next look at the lifetime of the receiver: a device that sleeps takes"
            + " that look only when it next wakes";

    private final PowerManager.WakeLock lock;
    private final ReceiverLog log;

    LifetimeAwake(Context context, ReceiverLog log) {
        this.log = log;
        PowerManager power = context.getSystemService(PowerManager.class);
        lock = power == null ? null : power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, TAG);
        // Held or not, with no count to keep: release() is then safe whatever happened.
        if (lock != null) lock.setReferenceCounted(false);
    }

    @Override public void hold(long forMs) {
        if (lock == null) return;
        try {
            lock.acquire(forMs);
        } catch (RuntimeException refused) {
            log.warn(REFUSED, refused);
        }
    }

    @Override public void letGo() {
        if (lock == null) return;
        try {
            lock.release();
        } catch (RuntimeException alreadyGone) {
            // Nothing is held any more, which is what was wanted.
        }
    }
}
