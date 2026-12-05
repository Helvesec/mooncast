package tv.mooncast.receiver.playback;

/**
 * What this device adds between the instant a sender stamps on a picture or a sound and the
 * instant it is presented here. Video and audio read the same instance, so whatever its value
 * they stay together.
 *
 * <p>A sender already stamps its media ahead of sending them: measured with a Mac, a picture
 * arrives 85 to 110 ms before the instant it is stamped with, and a sound 150 ms or more.
 * That margin is the sender's playback delay, and presenting each medium on its stamp keeps
 * picture and sound together. So nothing is added at first. The delay is raised only when
 * a medium is measured not to make it: the audio output needs longer than the sound's
 * margin, the decoder keeps giving pictures after their deadline, or the pictures keep
 * coming too late to be shown on time. An iPhone that mirrors over Wi-Fi is such a sender:
 * its pictures reach this device after the instant they are stamped with.
 *
 * <p>The delay goes no further than {@link #MAXIMUM_NS}, and a medium that comes later than
 * that after its sender time is out of its reach: pictures a second late on a network that
 * is choked for a moment are shown late whatever the delay, so it is not raised for them.
 * Raised to its maximum it would put no picture of that moment on time, and would then hold
 * both media back for the minutes it takes to be given back. A medium that comes within
 * the maximum, and needs more only for the time its output takes, still gets the maximum:
 * that much closer to the other medium for as long as the stream lasts.
 *
 * <p>Every raise places the sound afresh and holds the pictures, so one raise must do for
 * all that is known when it is made. Each medium tells what it usually needs as soon as it
 * knows, before that has lasted long enough for it to ask for a raise itself; a raise asked
 * for by one rule goes to the greatest of these needs, and no second move follows a second
 * or two later for the other medium, or for the other thing that makes the same one late.
 *
 * <p>What was raised for a moment that is over is taken back, slowly: one step at a time,
 * seconds apart, and only while every medium of the session has had more time than it needs
 * for long. Sound cut for being late has not, however early it was handed over. A step
 * is small enough for the sound to follow by its speed, unheard, and for the pictures to
 * follow unseen; taken back faster, the delay would make both media jump for a gain nobody
 * asked for, and jump again at the next moment like the first.
 *
 * <p>The delay also tells whether the session opened pictures: sound without any is kept on
 * time by rules of its own ({@link AudioSyncPolicy}). Once opened, pictures count for the rest
 * of the session.
 *
 * <p>A delay that had to be raised again after steps were taken back was taken back too
 * soon: what made the media late comes and goes. Each such raise places the sound afresh,
 * a silence that is heard, and holds the pictures. So the room must then last twice as long
 * as it had to before any more is taken back, each time it happens: a network that is busy
 * every minute moves the delay a few times, not for as long as the session lasts.
 */
public final class PlaybackDelay {
    public static final long INITIAL_NS = 0L;
    public static final long MAXIMUM_NS = 400_000_000L;
    /** Room left for arrival jitter on top of what the audio path is measured to need. */
    static final long HEADROOM_NS = 40_000_000L;
    /** Room left on top of the time pictures were measured to leave the decoder late by. */
    static final long DECODE_HEADROOM_NS = 20_000_000L;
    /** Room left on top of the time pictures are usually ready to be shown at. */
    static final long PICTURE_HEADROOM_NS = 20_000_000L;
    /** Raises move in whole steps so that a wavering measurement does not nudge both media. */
    static final long STEP_NS = 10_000_000L;
    /**
     * Room a medium must be left, on top of what it needs, by the delay a step is taken
     * back to: a delay lowered to the edge of the need would be raised again at once.
     */
    static final long SPARE_NS = 20_000_000L;
    /**
     * Between two steps taken back. The sound makes up a step in two seconds at the half
     * percent of {@link AudioSyncPolicy}, and is looked at once a second.
     */
    static final long LOWER_INTERVAL_NS = 4_000_000_000L;

    /**
     * How many times over the room must last, at the most: so long that the delay is not
     * taken back any more in a session.
     */
    static final int MAXIMUM_PATIENCE = 1024;

    /** The media that are presented on this delay. */
    public enum Medium { PICTURES, SOUND }

    /** A medium that is not there, or has not told yet: it holds nothing back. */
    private static final long SAID_NOTHING = Long.MIN_VALUE;
    /** A medium that has no room to give back. */
    private static final long KEEPS = Long.MAX_VALUE;

    private volatile long currentNs = INITIAL_NS;
    private volatile boolean pictures;
    /** By medium: the delay it lastingly needs no more than, or one of the two marks. */
    private final long[] needsNoMoreThanNs = {SAID_NOTHING, SAID_NOTHING};
    /** By medium: the delay it usually needs as it comes now, or that it has not told. */
    private final long[] usuallyNeedsNs = {SAID_NOTHING, SAID_NOTHING};
    private boolean lowered;
    private long loweredAtNs;
    /** A step was taken back since the delay was last raised. */
    private boolean takenBackSinceRaised;
    private int patience = 1;

    public long currentNs() { return currentNs; }

    /** Back to the initial delay, for a new session. */
    public synchronized void reset() {
        currentNs = INITIAL_NS;
        pictures = false;
        java.util.Arrays.fill(needsNoMoreThanNs, SAID_NOTHING);
        java.util.Arrays.fill(usuallyNeedsNs, SAID_NOTHING);
        lowered = false;
        takenBackSinceRaised = false;
        patience = 1;
    }

    /** The session opened a stream of pictures. */
    public void picturesOpened() {
        pictures = true;
    }

    /** Whether the session opened a stream of pictures since it began. */
    public boolean hasPictures() {
        return pictures;
    }

    /**
     * How many times as long as at first a medium must have had room before a step is taken
     * back: one, and twice as many each time the delay was raised after a step taken back.
     */
    public synchronized int patience() { return patience; }

    /**
     * Tells what the audio path needs between a sound's sender time and its presentation.
     *
     * @param availabilityLagNs how long after its sender time a sound is typically handed to
     *        the output; negative for a sender that stamps its sound ahead of sending it
     * @param outputLatencyNs how long the audio output takes to present a sample written to it
     * @return true when the delay was raised
     */
    public synchronized boolean requireForAudio(long availabilityLagNs, long outputLatencyNs) {
        return raise(Medium.SOUND, availabilityLagNs,
                forAudio(availabilityLagNs, outputLatencyNs));
    }

    /**
     * Whether {@link #requireForAudio} would raise the delay for these figures. Asked first
     * by a caller that wants to see the need last before it lets both media move.
     */
    public synchronized boolean shortForAudio(long availabilityLagNs, long outputLatencyNs) {
        return raisedFor(availabilityLagNs, forAudio(availabilityLagNs, outputLatencyNs))
                != currentNs;
    }

    /** The delay a sound handed over and presented in these times needs, room included. */
    static long forAudio(long availabilityLagNs, long outputLatencyNs) {
        return availabilityLagNs + Math.max(0, outputLatencyNs) + HEADROOM_NS;
    }

    /**
     * Tells that pictures keep leaving the decoder after their deadline.
     *
     * @param lateNs how long after its deadline a picture typically leaves the decoder, the
     *        deadline being counted with the delay in force
     * @return true when the delay was raised
     */
    public synchronized boolean requireForVideo(long lateNs) {
        if (lateNs <= 0) return false;
        return raise(Medium.PICTURES, currentNs + lateNs,
                currentNs + lateNs + DECODE_HEADROOM_NS);
    }

    /**
     * Tells when the pictures are ready to be shown, whatever makes them late: the way they
     * come from the sender and the time the decoder takes.
     *
     * @param readyLagNs how long after its sender time a picture usually leaves the decoder;
     *        negative for a sender that stamps its pictures ahead of sending them
     * @param displayLeadNs how long before its deadline the display wants a picture
     * @return true when the delay was raised
     */
    public synchronized boolean requireForLatePictures(long readyLagNs, long displayLeadNs) {
        return raise(Medium.PICTURES, readyLagNs, forPictures(readyLagNs, displayLeadNs));
    }

    /** The delay pictures ready and shown in these times need, room included. */
    static long forPictures(long readyLagNs, long displayLeadNs) {
        return readyLagNs + Math.max(0, displayLeadNs) + PICTURE_HEADROOM_NS;
    }

    /**
     * The sound tells what it usually needs as it comes now, with the figures of
     * {@link #requireForAudio}. Nothing moves; a raise made for any reason covers it.
     */
    public synchronized void soundUsuallyNeeds(long availabilityLagNs, long outputLatencyNs) {
        usuallyNeeds(Medium.SOUND, availabilityLagNs,
                forAudio(availabilityLagNs, outputLatencyNs));
    }

    /**
     * The pictures tell what they usually need as they come now, with the figures of
     * {@link #requireForLatePictures}. Nothing moves; a raise made for any reason covers it.
     */
    public synchronized void picturesUsuallyNeed(long readyLagNs, long displayLeadNs) {
        usuallyNeeds(Medium.PICTURES, readyLagNs, forPictures(readyLagNs, displayLeadNs));
    }

    /** What a medium told it usually needs holds no longer: it comes another way now. */
    public synchronized void needUnknown(Medium medium) {
        usuallyNeedsNs[medium.ordinal()] = SAID_NOTHING;
    }

    /** A need out of the delay's reach is no more served here than by a raise of its own. */
    private void usuallyNeeds(Medium medium, long lagNs, long neededNs) {
        usuallyNeedsNs[medium.ordinal()] = lagNs > MAXIMUM_NS ? SAID_NOTHING : neededNs;
    }

    /**
     * Whether a medium that needs {@code neededNs} would still have room to spare on a delay
     * one step lower. Asked first by a medium that wants to see the room last before it
     * offers it: see {@link SpareRoom}.
     */
    public synchronized boolean hasRoomToSpare(long neededNs) {
        return currentNs >= STEP_NS && neededNs + SPARE_NS <= currentNs - STEP_NS;
    }

    /**
     * A medium tells that it has lastingly needed no more than {@code neededNs}. One step
     * is taken back when a step lower leaves that medium room to spare, when every other
     * medium of the session last told the same of itself, and when the step before is
     * {@link #LOWER_INTERVAL_NS} old.
     *
     * @param nowNs the current {@link System#nanoTime()}
     * @return true when the delay was lowered
     */
    public synchronized boolean giveBack(Medium medium, long neededNs, long nowNs) {
        needsNoMoreThanNs[medium.ordinal()] = neededNs;
        for (long told : needsNoMoreThanNs) {
            if (told != SAID_NOTHING && (told == KEEPS || !hasRoomToSpare(told))) return false;
        }
        if (lowered && nowNs - loweredAtNs < LOWER_INTERVAL_NS) return false;
        currentNs -= STEP_NS;
        lowered = true;
        loweredAtNs = nowNs;
        takenBackSinceRaised = true;
        return true;
    }

    /** A medium tells that it has no room to give back, or not for long enough yet. */
    public synchronized void keep(Medium medium) {
        needsNoMoreThanNs[medium.ordinal()] = KEEPS;
    }

    /** The stream of a medium ended: what it told no longer holds anything back. */
    public synchronized void left(Medium medium) {
        needsNoMoreThanNs[medium.ordinal()] = SAID_NOTHING;
        usuallyNeedsNs[medium.ordinal()] = SAID_NOTHING;
    }

    /**
     * Raises the delay to cover {@code neededNs} for a medium that comes {@code lagNs} after
     * its sender time, and with it what the media told they usually need; the medium it is
     * raised for keeps it.
     */
    private boolean raise(Medium medium, long lagNs, long neededNs) {
        long raised = raisedFor(lagNs, neededNs);
        if (raised == currentNs) return false;
        for (long told : usuallyNeedsNs) {
            if (told != SAID_NOTHING) raised = Math.max(raised, inSteps(told));
        }
        currentNs = raised;
        needsNoMoreThanNs[medium.ordinal()] = KEEPS;
        if (takenBackSinceRaised) patience = Math.min(MAXIMUM_PATIENCE, 2 * patience);
        takenBackSinceRaised = false;
        return true;
    }

    /**
     * The delay that covers {@code neededNs}: the current one when it already does, and when
     * the medium comes {@code lagNs} after its sender time, later than any delay reaches.
     */
    private long raisedFor(long lagNs, long neededNs) {
        if (lagNs > MAXIMUM_NS || neededNs <= currentNs) return currentNs;
        return Math.max(currentNs, inSteps(neededNs));
    }

    /** The whole step that covers {@code neededNs}, the maximum at the most. */
    private static long inSteps(long neededNs) {
        return Math.min(MAXIMUM_NS, (neededNs + STEP_NS - 1) / STEP_NS * STEP_NS);
    }
}
