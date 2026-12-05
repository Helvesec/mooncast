package tv.mooncast.receiver.media;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.music.NowPlaying;

/**
 * The screen of a video its sender took back, or that ended by itself, kept up for what that
 * sender hands over next: an app that plays one video after another, as X does when its
 * viewer swipes, takes each back 145 to 504 ms before it asks for the next (18 passages of
 * the trial of 20 November 2026). The screen closed at each, Android showed the launcher 0.55
 * to 1.30 s, the card of the music came and went over it, and a new screen opened for the
 * next video.
 *
 * <p>Kept, the screen stays black ({@link Overlay#keptDark}), with the loading ring if the
 * video was taken back before its first picture. The next video takes it, its surface and
 * all, and shows the ring of MoonCast from its request ({@link #onIt}). Nothing that follows the end of a video happens meanwhile: the screen is
 * not given back to the session under it, and the card of the music is not laid. Nothing
 * followed within {@link #KEPT_MS}, the screen is given back as it would have been at once.
 *
 * <p>Not thread-safe: on the main thread, where its time runs.
 */
public final class KeptScreen {
    /** What the session the screen covers asks of what shows the media, and tells it. */
    public interface Holder extends NowPlaying.Holder {
        /**
         * The screen kept for what the sender of a video hands over next is to be given back
         * now, for {@code why}: its session ended, another opened, its sound is back.
         */
        default void giveKeptScreenBack(String why) {}

        /** Where it is read whether the mirror screen of the session waits under the media. */
        default void picturesUnder(BooleanSupplier waits) {}

        /** Whether the existing music session supplies the clip's card. */
        default void musicUnder(BooleanSupplier waits) {}

        /** Whether a live session under the video still waits for its song stream. */
        default void sessionUnder(BooleanSupplier alive) {}

        /** A connected music session, including while its sound stream is already open. */
        default void sessionConnected(BooleanSupplier alive) {}

        /** Whether a screen is kept for what the sender hands over next. */
        default boolean keepsScreen() { return false; }
    }

    /** How a video came to its end, as far as its screen is concerned. */
    enum End {
        /** Its sender took it back: removed it from its list, stopped it, closed its channel. */
        TAKEN_BACK,
        /** It ended by itself, and failed in nothing. */
        OVER,
        /** Anything else: it failed, the viewer or another session ended it. */
        OTHER
    }

    /**
     * How long the screen is kept. Three times the longest wait of a morning for the next
     * video (504 ms), on the Wi-Fi of a house: a video that comes later finds the screen
     * closed, which a line of the journal says ({@link #follows}).
     */
    static final long KEPT_MS = 1_500;
    /** A live session may need longer to restore its song after withdrawing a video. */
    static final long SESSION_KEPT_MS = 10_000;
    /** A video that comes so long after the kept screen was given back counts as one too late. */
    static final long LATE_WITHIN_MS = 10_000;
    /**
     * How long the screen is kept again for a video that followed on it and failed before its
     * first picture: its sender sent another 0.74 to 2.1 s after each such failure, three times
     * in a thread of fourteen videos (the decoder of the television refused them).
     */
    static final long FAILED_KEPT_MS = 3_000;

    private final MainThread main;
    private final ReceiverLog log;
    private final MediaScreens<MediaPresenter.Screen> screens;
    /** What says why a video failed, on a card over what its screen covered. */
    private final Consumer<FailureCause> sayFailure;
    /** Why the video that followed on the screen kept failed, while it is kept for another. */
    private FailureCause failure;
    private final Runnable expire = this::expire;
    /** A screen is kept. */
    private boolean kept;
    /** Since when, on the clock of the main thread. */
    private long sinceMs;
    private long durationMs;
    /** When the last kept screen was given back for want of a video; less than 0 if not. */
    private long givenUpAtMs = -1;

    /**
     * @param screens the screens of the presenter, of which the one kept is given back
     * @param sayFailure says why a video failed, once its screen is given back
     */
    KeptScreen(MainThread main, ReceiverLog log, MediaScreens<MediaPresenter.Screen> screens,
            Consumer<FailureCause> sayFailure) {
        this.main = main;
        this.log = log;
        this.screens = screens;
        this.sayFailure = sayFailure;
    }

    /**
     * Whether the screen of a video that came to its {@code end} is kept: one its sender took
     * back or that ended by itself, up on its screen and showing pictures, with no mirror screen
     * of the session waiting under it, which comes back 0.16 s after the video as it did.
     *
     * @param screenUp the screen of the video is up and shows it: neither a sound in its card,
     *        nor a clip heard alone, nor a screen the device took or that has not come
     * @param pictures what played had pictures: not a sound on the scene of MoonCast
     * @param mirrorUnder the mirror screen of the session waits under the video
     */
    static boolean keeps(End end, boolean screenUp, boolean pictures, boolean mirrorUnder) {
        return end != End.OTHER && screenUp && pictures && !mirrorUnder;
    }

    /** Keeps the screen from now, for {@link #KEPT_MS}. */
    void begin() { begin(false); }

    void begin(boolean waitingForSession) {
        keep(waitingForSession ? SESSION_KEPT_MS : KEPT_MS, null);
        log.info("The screen of the video is kept for what its sender hands over next");
    }

    /**
     * Keeps the screen again, for {@link #FAILED_KEPT_MS}, after the video that followed on it
     * failed for {@code cause} before its first picture: its sender was told, and may send it
     * again. The card that says why comes only once the screen is given back; a video that
     * follows takes the screen, and nothing is said.
     */
    void beginAfterFailure(FailureCause cause) {
        keep(FAILED_KEPT_MS, cause);
        log.info("The video that followed on the kept screen failed before its first picture:"
                + " the screen is kept " + FAILED_KEPT_MS + " ms more for what its sender sends"
                + " again");
    }

    private void keep(long forMs, FailureCause cause) {
        kept = true;
        failure = cause;
        sinceMs = main.nowMs();
        durationMs = forMs;
        givenUpAtMs = -1;
        main.removeCallbacks(expire);
        main.postDelayed(expire, forMs);
    }

    /** The time the screen is kept now, for the journal. */
    private long keptMs() { return durationMs; }

    /** Whether a screen is kept. */
    boolean on() { return kept; }

    /**
     * A video comes: true when it follows on the screen kept, which is kept no longer. One
     * that comes a moment after a kept screen was given back for want of it is said: the
     * screen kept was not kept long enough for its sender.
     */
    boolean follows() {
        long now = main.nowMs();
        if (!kept) {
            if (givenUpAtMs >= 0 && now - givenUpAtMs < LATE_WITHIN_MS) {
                log.info("A video came " + (now - givenUpAtMs)
                        + " ms after the kept screen was given back");
            }
            givenUpAtMs = -1;
            return false;
        }
        kept = false;
        failure = null;
        main.removeCallbacks(expire);
        log.info("The video follows on the screen kept for it, " + (now - sinceMs)
                + " ms after");
        return true;
    }

    /**
     * Ends the keeping for {@code why}, said in the journal, the screen kept taken by what
     * comes: a photo, after which no failure is said. True when a screen was kept.
     */
    boolean end(String why) {
        if (!kept) return false;
        kept = false;
        main.removeCallbacks(expire);
        log.info("The screen kept is given back: " + why);
        return true;
    }

    /** The screen kept closes: the failure of the video that followed on it is said now. */
    private void close() {
        FailureCause failed = failure;
        failure = null;
        screens.clear();
        if (failed != null) sayFailure.accept(failed);
    }

    /**
     * Gives the screen kept back now, for {@code why}, as it would have been at the end of
     * the video: closed, the session under it given its screen again, the card of the music
     * laid. Nothing is kept for its sender any more: its session ended, another opened, its
     * sound is back, it queued a video, or nothing followed in time.
     */
    void giveBack(String why) {
        if (end(why)) close();
    }

    /**
     * The screen kept is left without retaining sound: given back at once, as when nothing follows,
     * without a word to the core, which has nothing to end. Under a screen so kept the session
     * is lent and no longer covered, which a departure through the session ends, its music
     * with it ({@link tv.mooncast.receiver.ScreenLoan}): only the device that took the screen
     * leaves the session so, as under a video that plays.
     *
     * @param closing Android says the screen closes
     * @param leaveTheSessionUnder leaves the session under the screen
     */
    void leave(MediaPresenter.Screen gone, ScreenStop why, boolean closing,
            BooleanSupplier leaveTheSessionUnder) {
        leave(gone, why, closing, leaveTheSessionUnder, false);
    }

    /**
     * Leaves the kept screen. A recognized session clip may keep SOUND and its screen loan
     * for the remaining handover window; {@link KeptClip} owns that deadline. A device
     * departure still ends the session under the screen before detaching it.
     */
    void leave(MediaPresenter.Screen gone, ScreenStop why, boolean closing,
            BooleanSupplier leaveTheSessionUnder, boolean keepSound) {
        if (!end(why.said(closing))) return;
        if (why == ScreenStop.DEVICE_TOOK_IT) leaveTheSessionUnder.getAsBoolean();
        screens.detach(gone, false);
        if (keepSound) screens.show(MediaScreens.Content.SOUND); else close();
    }

    /** The service is going away: nothing is kept, and the time runs no more. */
    void shutdown() {
        kept = false;
        failure = null;
        main.removeCallbacks(expire);
    }

    private void expire() {
        if (!end("nothing followed within " + keptMs() + " ms")) return;
        givenUpAtMs = main.nowMs();
        close();
    }

    /**
     * What is laid over a video that followed on the screen kept for it, from what its rules
     * say: the ring of MoonCast from its request, not after half a second, its loading being the
     * whole wait between two videos (0.88 to 1.22 s to its first picture); and black over the
     * last picture of the video before until its own first picture is drawn. The initial
     * picture overlay preserves explicit controls and covers any earlier image; a sound
     * follows its own rules.
     *
     * @param drawn the first picture of the video is drawn
     */
    static Overlay onIt(Overlay now, boolean drawn) {
        if (now.started || now.sound) return now;
        return now.keptOver(!drawn);
    }
}
