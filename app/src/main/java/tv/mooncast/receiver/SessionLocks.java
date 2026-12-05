package tv.mooncast.receiver;

import java.util.ArrayList;
import java.util.List;
import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * Holds the locks of the system a sender needs the device to keep while it is served: the
 * Wi-Fi radio out of its power saving, which delays what arrives, and the processor awake,
 * which a device whose display is off is otherwise free to stop. They are taken when a sender
 * starts being served and given back when none is served any more, however that came about;
 * a receiver that waits for a sender holds none, and lets the device sleep by its own rules.
 *
 * <p>A sender is served in two ways, which may overlap: by a session, which mirrors a screen
 * or plays sound, and by what it handed over to be shown, a video by its address or a photo.
 * The locks are held while either lasts, and taken once for all that overlaps: a sender that
 * takes over from another without the end of the first being told keeps the locks the first
 * one had, and the one end that follows gives them back.
 *
 * <p>Used from the main thread only.
 */
final class SessionLocks {
    /**
     * A lock of the system, held or not, with no count to keep: given back once, it is not
     * held, however many times it was taken.
     */
    interface Lock {
        /** What the lock keeps, for the log. */
        String name();

        /** May throw when the system refuses; the lock is then not held. */
        void take();

        void giveBack();
    }

    private final List<Lock> locks;
    private final ReceiverLog log;
    /** Those of {@link #locks} the system gave, to give back. */
    private final List<Lock> taken = new ArrayList<>();
    private boolean session;
    private boolean media;
    private boolean held;
    private boolean closed;

    SessionLocks(List<Lock> locks, ReceiverLog log) {
        this.locks = new ArrayList<>(locks);
        this.log = log;
    }

    /**
     * A session opened or ended. A session that opens while another is held to be open took
     * its place; an end is that of the session opened last, whoever opened before it.
     */
    void onSession(boolean open) {
        session = open;
        settle();
    }

    /** A video or a photo a sender handed over is on screen or on its way there, or none is. */
    void onMedia(boolean showing) {
        media = showing;
        settle();
    }

    /**
     * The service goes away: the locks are given back now, whatever was being served, and
     * nothing that is told later takes them again.
     */
    void close() {
        closed = true;
        settle();
    }

    /** Whether the locks are held right now. */
    boolean held() {
        return held;
    }

    private void settle() {
        boolean wanted = !closed && (session || media);
        if (wanted == held) return;
        held = wanted;
        if (wanted) {
            take();
        } else {
            giveBack();
        }
    }

    private void take() {
        for (Lock lock : locks) {
            try {
                lock.take();
                taken.add(lock);
            } catch (RuntimeException refused) {
                log.warn("The system refused the lock \"" + lock.name() + "\": a sender is"
                        + " served without it", refused);
            }
        }
        if (!taken.isEmpty()) log.info("Session locks taken: " + names(taken));
    }

    private void giveBack() {
        if (taken.isEmpty()) return;
        log.info("Session locks given back: " + names(taken));
        for (Lock lock : taken) {
            try {
                lock.giveBack();
            } catch (RuntimeException alreadyGone) {
                // Nothing is held any more, which is what was wanted.
            }
        }
        taken.clear();
    }

    private static String names(List<Lock> some) {
        StringBuilder names = new StringBuilder();
        for (Lock lock : some) {
            if (names.length() > 0) names.append(", ");
            names.append(lock.name());
        }
        return names.toString();
    }
}
