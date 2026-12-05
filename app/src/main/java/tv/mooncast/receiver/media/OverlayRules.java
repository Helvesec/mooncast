package tv.mooncast.receiver.media;

import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.media.Overlay.Hud;

/**
 * When each thing laid over a video played from its address shows, and when it goes by
 * itself. The HUD keeps the times of the reference layout's ({@code PlayerSession.showControls} and
 * {@code PlaybackPresentation.INTRO_MILLIS}); an order of the sender counts as the same
 * order given with the remote, which the reference layout, that has no sender, does not know of.
 *
 * <ul>
 * <li>Once a first picture has been drawn, a wait shows its sign after
 * {@link #WAIT_SHOWN_AFTER_MS} without a break. Before that picture, the screen keeps
 * its initial loading sign unless a pause or an explicit control needs its HUD.</li>
 * <li>A video that starts shows the minimal HUD for {@link #MINIMAL_MS} from the moment
 * it first plays.</li>
 * <li>A pause shows the full HUD, which stays for as long as the pause lasts, and a video
 * that goes on after it shows it for {@link #FULL_LINGERS_MS}. The pause of the viewer shows
 * it at once; one the viewer did not ask for, once it lasted {@link #WAIT_SHOWN_AFTER_MS}.
 * An iPhone pauses the video of X 8 to 20 ms before it takes it back for the next, and the
 * full HUD rose each time, its button 43 px above that of the minimal HUD of the next video
 * (trial of 20 November 2026).</li>
 * <li>A move, whoever asked for it, shows the minimal HUD for {@link #MINIMAL_MS} with
 * the place moved to, paused or not; with the full HUD up, it keeps the full HUD up for
 * {@link #FULL_LINGERS_MS} more.</li>
 * <li>The viewer raises the full HUD ({@link ViewerCommand#SHOW_HUD}), and each key
 * pressed while it is up keeps it {@link #FULL_LINGERS_MS} more; the viewer hides it
 * ({@link ViewerCommand#HIDE_HUD}), even over a pause. Until the video first plays or is
 * paused, a key of the viewer raises nothing: the screen keeps the sign that it loads, as
 * the reference layout shows no band while it loads, and a jump is not taken then either.</li>
 * <li>A HUD that is up never goes while the video waits for data, and its time stands
 * still meanwhile: once the video plays again it has what it had left when the wait
 * began, or all of it when it was shown during the wait. A player that waits a few
 * seconds every few seconds lets it go all the same; the reference layout, which counts it anew after
 * a wait, keeps it up longer there. A move to what is not loaded is such a wait, and is
 * not known as one when it is asked for: the player says that it waits half a second
 * later ({@link PlayerCourse#MOVE_IN_SILENCE_MS}), and the video reads as playing until
 * then.</li>
 * <li>The words that the video waits for its network show from the moment its player
 * gave it up for want of one and for as long as the network is waited for
 * ({@link NetworkWait}), paused or not: the viewer who sees a still picture reads why,
 * and that it may go on by itself.</li>
 * <li>Nothing is over a video that plays and was neither started, paused, moved nor
 * asked for its HUD lately.</li>
 * <li>A sound without pictures hides nothing by saying how far it is: its HUD is full
 * for as long as it lasts, and its times are those its bar had before the HUD.</li>
 * </ul>
 *
 * <p>With what is laid over the video the screen is told whether it keeps the device
 * awake, which is the rule of {@link Wakefulness}.
 *
 * <p>It knows nothing of the player nor of the screen, and is given the time, so the
 * rules are tested without either. Not thread-safe: called on the one thread the player
 * reports on.
 */
public final class OverlayRules {
    /** How long a video may load, or wait for data, before its screen says so. */
    public static final long WAIT_SHOWN_AFTER_MS = 500;
    /** How long the full HUD stays after the last key, once the video plays: the reference layout's. */
    public static final long FULL_LINGERS_MS = 6_500;
    /** How long the minimal HUD stays once the video plays: the reference layout's. */
    public static final long MINIMAL_MS = 2_000;

    /** Since when the video loads or waits without a break; less than 0 when it does not. */
    private long waitingSinceMs = -1;
    private Hud hud = Hud.HIDDEN;
    /** An explicit move or control raised this HUD, rather than the automatic introduction. */
    private boolean requestedHud;
    /**
     * The full HUD is up over a pause, or a HUD over a wait: it stays, and its time stands
     * still.
     */
    private boolean held;
    /** Until when the HUD stays while the video plays and it is not {@link #held}. */
    private long untilMs;
    /**
     * Since when the time of a HUD held over a wait stands still: when the wait began, or
     * when the HUD was shown since. What is left of its time is counted from there.
     */
    private long stillSinceMs;
    /** The video has played or been paused: it started. */
    private boolean started;
    /** The last the video was of playing and paused was paused: a wait leaves it as it was. */
    private boolean pausedLast;
    /** Since when the video is paused, while {@link #pausedLast}. */
    private long pausedSinceMs;
    /**
     * The full HUD was shown for the pause in progress, or hidden by the viewer since: it is
     * shown for it no more.
     */
    private boolean pauseShown;
    /** The network of the video is lost and waited for. */
    private boolean awaited;
    /** Whether the screen keeps the device awake meanwhile. */
    private final Wakefulness awake;
    /** The tracks the video plays, as its player last told them. */
    private HudTracks tracks = HudTracks.UNKNOWN;

    public OverlayRules() {
        this(Wakefulness.BY_RULE);
    }

    /** @param pausedAwakeMs what a trial asks of {@link Wakefulness}; less than 0 as a rule */
    public OverlayRules(long pausedAwakeMs) {
        awake = new Wakefulness(pausedAwakeMs);
    }

    /** The video was told to move to another place, by its sender or by its viewer. */
    public void moved(long nowMs) {
        expire(nowMs);
        show(hud == Hud.FULL ? Hud.FULL : Hud.MINIMAL, nowMs);
        requestedHud = true;
        awake.moved();
    }

    /** The viewer raised the full HUD, or pressed a key while it was up. */
    public void raised(long nowMs) {
        show(Hud.FULL, nowMs);
        requestedHud = true;
    }

    /** The viewer hid the HUD: it stays hidden over a pause, until something shows it. */
    public void hidden() {
        hud = Hud.HIDDEN;
        requestedHud = false;
        held = false;
        pauseShown = true;
    }

    /**
     * An order of the viewer, other than a jump, which is a {@link #moved}: those of the
     * HUD ({@link ViewerCommand#hud}), and those to play or to pause, which raise the
     * full HUD whatever they change, as in the reference layout. The same orders of the sender do
     * not: what they change is seen in the video.
     */
    public void asked(ViewerCommand order, long nowMs) {
        switch (order) {
            case SHOW_HUD:
            case PLAY_PAUSE:
            case PLAY:
            case PAUSE:
                if (started) raised(nowMs);
                break;
            case HIDE_HUD:
                hidden();
                break;
            default:
                break;
        }
    }

    /**
     * The network of the video is waited for, or no longer; said before each
     * {@link #at}, which it is returned for.
     */
    public OverlayRules awaiting(boolean network) {
        awaited = network;
        return this;
    }

    /**
     * The video plays these tracks, as its player last told them; said before an {@link #at},
     * which it is returned for, and kept for the next.
     */
    public OverlayRules playing(HudTracks now) {
        tracks = now;
        return this;
    }

    boolean hasRequestedHud() { return requestedHud && hud != Hud.HIDDEN; }

    /**
     * What is laid over the video now.
     *
     * @param status what the video does, as its sender is told
     * @param durationMs the length of the video, 0 or less for what has no end
     * @param title the title the media carries, or null
     * @param soundOnly what plays is known to be a sound without pictures
     */
    public Overlay at(long nowMs, PlaybackStatus status, long positionMs, long durationMs,
            String title, boolean soundOnly) {
        boolean loading = status == PlaybackStatus.LOADING;
        if (!loading) {
            waitingSinceMs = -1;
        } else if (waitingSinceMs < 0) {
            waitingSinceMs = nowMs;
        }
        expire(nowMs);
        // A pause of the sender that lasted long enough, whatever its video does now.
        boolean pauseDue = pausedLast && !pauseShown
                && nowMs - pausedSinceMs >= WAIT_SHOWN_AFTER_MS;
        if (status == PlaybackStatus.PAUSED) {
            if (!pausedLast) {
                pausedSinceMs = nowMs;
                // The viewer's raised the full HUD as it was asked for.
                pauseShown = hud == Hud.FULL;
            }
            if (!pauseShown && nowMs - pausedSinceMs >= WAIT_SHOWN_AFTER_MS) {
                show(Hud.FULL, nowMs);
                pauseShown = true;
            }
            started = true;
            pausedLast = true;
            // The minimal HUD of a move goes after its time, paused or not.
            held = hud == Hud.FULL;
        } else if (status == PlaybackStatus.PLAYING) {
            if (pausedLast && (pauseShown || pauseDue)) {
                show(Hud.FULL, nowMs);
            } else if (!started && hud == Hud.HIDDEN) {
                show(Hud.MINIMAL, nowMs);
            } else if (held) {
                untilMs = nowMs + Math.max(0, untilMs - stillSinceMs);
            }
            started = true;
            pausedLast = false;
            held = false;
        } else if (loading) {
            if (pauseDue) {
                show(Hud.FULL, nowMs);
                pauseShown = true;
            }
            if (hud == Hud.HIDDEN) {
                held = false;
            } else if (!held) {
                held = true;
                stillSinceMs = nowMs;
            }
        }
        return new Overlay(loading && nowMs - waitingSinceMs >= WAIT_SHOWN_AFTER_MS, started,
                awaited,
                soundOnly ? Hud.FULL : hud, status == PlaybackStatus.PAUSED, soundOnly,
                soundOnly ? ScreenTimes.soundPlayed(positionMs, durationMs)
                        : ScreenTimes.played(positionMs, durationMs),
                durationMs <= 0 ? null : soundOnly ? ScreenTimes.soundLength(durationMs)
                        : ScreenTimes.length(durationMs),
                ScreenTimes.thousandths(positionMs, durationMs),
                title == null || title.trim().isEmpty() ? null : title.trim(),
                awake.at(nowMs, status), tracks);
    }

    /** Shows the HUD for its time from now, or from when the video plays again. */
    private void show(Hud shown, long nowMs) {
        hud = shown;
        untilMs = nowMs + (shown == Hud.FULL ? FULL_LINGERS_MS : MINIMAL_MS);
        stillSinceMs = nowMs;
    }

    /** Takes away a HUD whose time is over, and that nothing holds. */
    private void expire(long nowMs) {
        if (hud != Hud.HIDDEN && !held && nowMs >= untilMs) {
            hud = Hud.HIDDEN;
            requestedHud = false;
        }
    }
}
