package tv.mooncast.receiver;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * Follows each screen the service asks the system for, and tells the viewer of one that
 * never came. While another app is in front, the system opens a screen of this app only if
 * it may display over other apps; otherwise it drops the request without a word, to the
 * service as to the viewer, who saw nothing happen on a device a sender believed it was
 * playing to.
 *
 * <p>Whether a screen came is seen, not guessed from the rules of the system: it is told
 * here when it is up, and one that is not up {@link #WAIT_MS} after it was asked for did not
 * come. A screen that another one asked after it covered as it came up was not missed: it
 * is under that one, where the viewer would not have seen it either. If the permission is
 * missing then, the viewer is told, and it is remembered for the home screen until the
 * permission is given, until the viewer answered the card that says it, or until a screen
 * of a session came in front: the home screen says what is (the restart wording), and
 * would otherwise say again, after a session that showed, that one did not. What the viewer
 * was told is taken back when the home screen opens, which says the same and offers the
 * permission, and when a screen comes in front after all.
 *
 * <p>A screen that did not come is also said to what asked for it ({@link Missed}), which may
 * then ask for it again: asking again while it was on its way would have opened it twice.
 *
 * <p>Used from one thread, the one {@link Host} runs its tasks on.
 */
final class ScreenWatch {
    /** What the watch needs from the device. */
    interface Host {
        void after(long delayMs, Runnable task);

        void cancel(Runnable task);

        /** How a screen can come in front right now. */
        MirrorScreenAccess access();

        /** Tells the viewer, wherever the viewer is looking. */
        void tell(Unshown unshown);

        /** Takes back what {@link #tell} said. */
        void takeBack();
    }

    /** What hears of a screen that did not come, whether the permission is given or not. */
    interface Missed {
        /**
         * {@code screen} was asked for and is not up {@link #WAIT_MS} after: the system
         * dropped the request, and what is to be shown on it has no screen on its way.
         */
        void onMissed(Class<?> screen);
    }

    /**
     * How long a screen is given to come up: time for a device that has to be woken first,
     * and well short of the ten seconds the pictures of a session wait for their screen.
     */
    static final long WAIT_MS = 3_000;

    /** A screen that was asked for and is not up yet. */
    private static final class Awaited {
        final String name;
        final String sender;
        final Runnable check;
        /** When it was asked for, in the order of the asks. */
        final long asked;

        Awaited(String name, String sender, Runnable check, long asked) {
            this.name = name;
            this.sender = sender;
            this.check = check;
            this.asked = asked;
        }
    }

    private final Host host;
    private final Missed missed;
    private final ReceiverLog log;
    private final Set<Class<?>> up = new HashSet<>();
    private final Map<Class<?>, Awaited> awaited = new HashMap<>();
    /** When each screen was last asked for, in the order of the asks. */
    private final Map<Class<?>, Long> lastAsked = new HashMap<>();
    /** Counts the asks. */
    private long asks;
    /** What last did not come, for the home screen; null when nothing did. */
    private Unshown unshown;
    /** The screen {@link #unshown} was about, until it is asked for again. */
    private Class<?> missing;
    /** The viewer was told, and it was not taken back. */
    private boolean told;

    ScreenWatch(Host host, Missed missed, ReceiverLog log) {
        this.host = host;
        this.missed = missed;
        this.log = log;
    }

    /**
     * The system was asked to open {@code screen}.
     *
     * @param name what the log calls that screen
     * @param sender the name the sender of the session gave, or null
     */
    void onAsked(Class<?> screen, String name, String sender) {
        long order = ++asks;
        lastAsked.put(screen, order);
        if (missing == screen) missing = null;
        if (up.contains(screen) || awaited.containsKey(screen)) return;
        Runnable check = () -> onWaited(screen);
        awaited.put(screen, new Awaited(name, sender, check, order));
        host.after(WAIT_MS, check);
    }

    /** {@code screen} is up: the system let it through. */
    void onUp(Class<?> screen) {
        up.add(screen);
        Awaited came = awaited.remove(screen);
        if (came != null) host.cancel(came.check);
        coveredBy(screen);
        if (missing == screen) {
            // It only took longer than it was given: nothing was missed after all.
            log.info("The screen that did not come is up after all");
        } else if (unshown != null) {
            // A session showed since: what did not is of the past, and the card of the
            // home screen that offers the permission is still there while it is missing.
            log.info("A screen came in front since the one that did not: it is forgotten ("
                    + unshown + ")");
        }
        missing = null;
        unshown = null;
        takeBack();
    }

    /** {@code screen} is no longer up. */
    void onDown(Class<?> screen) {
        up.remove(screen);
    }

    /** The home screen is up: it says what was missed, and the viewer is looking at it. */
    void onHomeUp() {
        takeBack();
    }

    /**
     * What the home screen has to say: what last could not be shown; null when nothing was
     * missed, or once a screen of a session came in front since ({@link #onUp}), the viewer
     * answered its card ({@link #answered}), or the permission is given.
     *
     * @param access how a screen can come in front right now
     */
    Unshown unshown(MirrorScreenAccess access) {
        if (unshown != null && access == MirrorScreenAccess.GRANTED) {
            unshown = null;
            missing = null;
            takeBack();
        }
        return unshown;
    }

    /**
     * The viewer answered the card of the home screen that said {@code said}: it is not said
     * again. A screen that did not come after it, which the card did not say, still is.
     */
    void answered(Unshown said) {
        if (said == null || said != unshown) return;
        log.info("The viewer answered what could not be shown: it is forgotten (" + said + ")");
        unshown = null;
        missing = null;
        takeBack();
    }

    /** Forgets every screen awaited; nothing is told afterwards. */
    void close() {
        for (Awaited waiting : awaited.values()) host.cancel(waiting.check);
        awaited.clear();
        takeBack();
    }

    /**
     * Stops waiting for the screens asked for before {@code shown} was: it covers them. Seen
     * on the bench: the music screen asked back in front as a video ended, and the photo
     * that took the place of the video asked for the media screen in the same moment. The
     * music screen never started under it, and was taken for one that did not come (review
     * of the piece, test f1, 17 November 2026); without the permission, the viewer would
     * have been told so.
     */
    private void coveredBy(Class<?> shown) {
        Long over = lastAsked.get(shown);
        if (over == null) return;
        awaited.values().removeIf(under -> {
            if (under.asked >= over) return false;
            host.cancel(under.check);
            return true;
        });
    }

    private void onWaited(Class<?> screen) {
        Awaited absent = awaited.remove(screen);
        if (absent == null) return;
        missed.onMissed(screen);
        MirrorScreenAccess access = host.access();
        if (access == MirrorScreenAccess.GRANTED) {
            // Not for want of the permission, and nothing the viewer could do is known.
            log.info("The " + absent.name + " screen did not come within " + WAIT_MS / 1000
                    + " s, although \"Display over other apps\" is allowed");
            return;
        }
        unshown = Unshown.of(screen == PairingCodeActivity.class, absent.sender, access);
        missing = screen;
        told = true;
        log.info("The " + absent.name + " screen did not come within " + WAIT_MS / 1000
                + " s: the viewer is told (" + unshown + ")");
        host.tell(unshown);
    }

    private void takeBack() {
        if (!told) return;
        told = false;
        host.takeBack();
    }
}
