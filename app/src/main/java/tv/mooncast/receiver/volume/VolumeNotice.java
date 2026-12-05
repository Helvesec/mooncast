package tv.mooncast.receiver.volume;

import tv.mooncast.receiver.playback.VolumeGain;

/**
 * When the volume a sender sets is shown on screen, and for how long. A level is shown when
 * the sender changes it and the change is heard here: through the sound of the session, or
 * through the video of that same sender, which follows the volume of its session. It is shown
 * for {@link #SHOWN_MS} after the last change, and each change shows it anew.
 *
 * <p>Nothing is shown for what a sender sets as its session opens, which is the volume it
 * plays at and not a key its viewer pressed; nor for a value said again, which is how the
 * core starts each video at the volume of its session; nor under the card of a pairing code
 * or of a failure, which is what the viewer has to read then.
 *
 * <p>Not safe between threads: used from the main thread only, which gives it the time.
 */
public final class VolumeNotice {
    /** What a sender sets this soon after its session opens is not shown. */
    public static final long OPENING_MS = 2_000;
    /** How long a level stays after the last change. */
    public static final long SHOWN_MS = 2_000;

    private boolean open;
    private long openedAtMs;
    /** The level its sender said last in this session, see {@link #level}; null before any. */
    private Double said;
    /** The video a change that the sound of the session does not let hear waits for; 0 for none. */
    private int awaited;
    /** The card of a pairing code or of a failure is up. */
    private boolean otherCard;
    private VolumeShown shown;
    private long untilMs;

    /** A session opens, or takes over from another: it is full until its sender says otherwise. */
    public void opened(long nowMs) {
        open = true;
        openedAtMs = nowMs;
        said = null;
        awaited = 0;
        shown = null;
    }

    /** The session ended: what is shown goes, and its level is forgotten. */
    public void closed() {
        open = false;
        said = null;
        awaited = 0;
        shown = null;
    }

    /**
     * The sender set the volume of its session.
     *
     * @param heard the sound of the session is heard on this device
     * @param video the number of the video that plays now, 0 for none
     * @return true when a level is shown from now, or shown for its time anew
     */
    public boolean session(double decibels, boolean heard, int video, long nowMs) {
        if (!open) return false;
        double now = level(decibels);
        // Before any value the session plays full: what the receiver answers when asked.
        double before = said == null ? 0 : said;
        said = now;
        awaited = 0;
        if (now == before) return false;
        if (nowMs - openedAtMs < OPENING_MS) return false;
        if (heard) return show(nowMs);
        awaited = video;
        return false;
    }

    /**
     * The video numbered {@code video} follows the volume its sender just set on its
     * session, or the one it set before, said again as that video starts.
     *
     * @return true when a level is shown from now, or shown for its time anew
     */
    public boolean video(int video, long nowMs) {
        boolean waited = awaited != 0 && awaited == video;
        awaited = 0;
        return waited && show(nowMs);
    }

    /** The card of a pairing code or of a failure is up, or no longer: nothing shows under it. */
    public void otherCard(boolean up) {
        otherCard = up;
        if (up) shown = null;
    }

    /** What is shown now; null for nothing. */
    public VolumeShown at(long nowMs) {
        if (shown != null && nowMs >= untilMs) shown = null;
        return shown;
    }

    /** When what is shown goes; meaningful while {@link #at} gives a level. */
    public long endsAtMs() {
        return untilMs;
    }

    private boolean show(long nowMs) {
        if (otherCard) return false;
        shown = VolumeShown.of(said);
        untilMs = nowMs + SHOWN_MS;
        return true;
    }

    /** Full above 0 dB, silence from the bottom of the range down: as the sound plays it. */
    private static double level(double decibels) {
        if (VolumeGain.silent(decibels)) return VolumeGain.MUTED_DB;
        return Math.min(decibels, 0);
    }
}
