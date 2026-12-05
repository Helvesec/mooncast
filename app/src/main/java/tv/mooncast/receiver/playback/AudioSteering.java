package tv.mooncast.receiver.playback;

/**
 * Keeps one audio stream on time. It is told, at each measurement, how far the next sample is
 * from its deadline, and answers with what to do before writing that sample: silence to write,
 * sound to leave out, a speed to play at. The rules are those of {@link AudioSyncPolicy}; this
 * class holds what they need to remember from one frame to the next.
 */
public final class AudioSteering {
    static final long MEASURE_INTERVAL_NS = 1_000_000_000L;
    /** Until the output has reported its latency once, the error is looked at more often. */
    static final long EARLY_MEASURE_INTERVAL_NS = 250_000_000L;
    /** An output that ran dry is looked at sooner, but not on every frame. */
    static final long DRY_MEASURE_INTERVAL_NS = 100_000_000L;
    /**
     * Silence written in one go before early sound, and sound left out in one go when it is
     * late. A longer correction is cut in stretches of this length, with a new measurement
     * after each: the deadline may move in the meantime, as it does when the sender says
     * anew when its samples are due, and what a stale measurement asked for must not go on
     * for seconds.
     */
    static final long MAX_STRETCH_NS = 200_000_000L;
    /**
     * A sound placed on an output that reports nothing, at its start or after it ran dry,
     * stands on a guess of its latency. The first measurement made with a report shows how
     * far off the guess was; beyond this the sound is placed again there and then, once.
     * Half a percent of speed would take four seconds for 20 ms, at the start of a session,
     * when lips are being watched.
     */
    static final long PLACE_AGAIN_ABOVE_NS = 10_000_000L;
    /**
     * A small advance in music already resumed is made up without a gap. At half a percent,
     * this limit takes at most six seconds; a larger advance is still placed again at once.
     * A restarted output has reported advances up to 24 ms: 30 ms leaves 6 ms of margin.
     */
    static final long HELD_EARLY_DRIFT_NS = 30_000_000L;
    /** A short delay of a held attack is preferable to losing its unheard samples. */
    static final long HELD_START_LATE_NS = 100_000_000L;

    private final int sampleRate;
    private boolean aligned;
    /** The sound was placed without a report of the output, and not checked since. */
    private boolean guessed;
    /** A held start permits a late guess or a small advance to be made up by speed. */
    private boolean heldGuess;
    /** The last report used the extra tolerance for a small advance of held music. */
    private boolean heldAdvance;
    /** A held attack started beyond the tolerance of a fixed-speed output. */
    private boolean heldLateStart;
    /** That advance needs placement if the output cannot make it up by speed. */
    private boolean speedRefused;
    private boolean placedAgain;
    private long framesToSkip;
    private long measuredAtNs;
    private double speed = AudioSyncPolicy.NORMAL_SPEED;

    public AudioSteering(int sampleRate) {
        if (sampleRate <= 0) throw new IllegalArgumentException("Sample rate must be positive");
        this.sampleRate = sampleRate;
    }

    /** The output was emptied or replaced: the next sample is placed from scratch. */
    public void restart() {
        aligned = false;
        framesToSkip = 0;
        heldAdvance = false;
        heldLateStart = false;
        speedRefused = false;
        speed = AudioSyncPolicy.NORMAL_SPEED;
    }

    /**
     * True once a first sample has been placed on its deadline. False again while the sound
     * is further from its deadline, ahead or behind, than one stretch can make up for.
     */
    public boolean aligned() { return aligned; }

    /**
     * True when the last measurement placed again a sound that was already placed: it was
     * far off its deadline, or off the guess it had been placed on.
     */
    public boolean placedAgain() { return placedAgain; }

    /** The speed the output should play at. */
    public double speed() { return speed; }

    /** Only a held correction outside the ordinary tolerance requires speed to work. */
    boolean speedUnavailable() {
        speedRefused = heldAdvance || heldLateStart;
        return speedRefused;
    }

    /**
     * Leaves out the frames still owed to a realignment.
     *
     * @param from index of the first frame of the chunk not yet left out
     * @param frames number of frames in the chunk
     * @return the index the chunk now starts at; {@code frames} when nothing of it is played
     */
    public int skip(int from, int frames) {
        int left = (int) Math.min(framesToSkip, frames - from);
        framesToSkip -= left;
        return from + left;
    }

    /**
     * True when a sound that is placed still owes that many frames to a realignment: a
     * chunk of that length would be left out whole.
     */
    public boolean owes(int frames) { return aligned && framesToSkip >= frames; }

    /**
     * Whether the error must be measured before the next sample is written.
     *
     * @param outputRanDry the output has nothing left to play, so the sample will be heard as
     *        soon as it is written, whatever its deadline
     * @param latencyMeasured the output has reported its latency at least once
     */
    public boolean measureDue(long nowNs, boolean outputRanDry, boolean latencyMeasured) {
        if (!aligned) return true;
        long sinceNs = nowNs - measuredAtNs;
        if (outputRanDry && sinceNs >= DRY_MEASURE_INTERVAL_NS) return true;
        return sinceNs >= (latencyMeasured ? MEASURE_INTERVAL_NS : EARLY_MEASURE_INTERVAL_NS);
    }

    /**
     * Takes a measurement and decides the correction.
     *
     * @param errorNs when the next sample will be heard minus when it is due
     * @param byReport the error is told from what the output reports it presents, not from
     *        a latency assumed or remembered
     * @return frames of silence to write before the sample; sound to leave out is remembered
     *         and taken by {@link #skip}, and the speed is read from {@link #speed()}. When
     *         the sound is still not {@link #aligned()} after that silence, or once that much
     *         sound was left out, the error must be measured again.
     */
    public long onMeasure(long errorNs, long nowNs, boolean byReport) {
        return onMeasure(errorNs, nowNs, byReport, AudioSyncPolicy.RESYNC_ABOVE_NS);
    }

    /**
     * As {@link #onMeasure(long, long, boolean)}, sound that was placed being placed again
     * beyond {@code resyncAboveNs} only; within it, the speed makes the error up.
     */
    public long onMeasure(long errorNs, long nowNs, boolean byReport, long resyncAboveNs) {
        return onMeasure(errorNs, nowNs, byReport, resyncAboveNs, false);
    }

    /**
     * As {@link #onMeasure(long, long, boolean, long)}.
     *
     * @param heldStart held music alone starts now: while it remains alone, the first report
     *        leaves lateness and an advance of at most {@link #HELD_EARLY_DRIFT_NS} to the
     *        speed, keeping the music continuous; a larger advance is placed again
     */
    public long onMeasure(long errorNs, long nowNs, boolean byReport, long resyncAboveNs,
            boolean heldStart) {
        measuredAtNs = nowNs;
        heldLateStart = !aligned && heldStart
                && resyncAboveNs == AudioSyncPolicy.SOUND_ALONE_RESYNC_ABOVE_NS
                && errorNs > AudioSyncPolicy.RESYNC_ABOVE_NS
                && errorNs <= HELD_START_LATE_NS;
        if (!aligned && heldStart
                && resyncAboveNs == AudioSyncPolicy.SOUND_ALONE_RESYNC_ABOVE_NS
                && errorNs > 0 && errorNs <= HELD_START_LATE_NS) {
            // A just-emptied output may need longer than the held start leaves it. Keep
            // the attack and recover this small delay by speed, without moving deadlines.
            aligned = true;
            guessed = !byReport;
            heldGuess = true;
            heldAdvance = false;
            placedAgain = false;
            framesToSkip = 0;
            speed = AudioSyncPolicy.speedFor(errorNs, AudioSyncPolicy.NORMAL_SPEED);
            return 0;
        }
        boolean firstLookAtAGuess = aligned && guessed && byReport;
        if (firstLookAtAGuess) guessed = false;
        boolean heldSoundAlone = heldGuess
                && resyncAboveNs == AudioSyncPolicy.SOUND_ALONE_RESYNC_ABOVE_NS;
        heldAdvance = firstLookAtAGuess && heldSoundAlone
                && errorNs < -PLACE_AGAIN_ABOVE_NS && errorNs >= -HELD_EARLY_DRIFT_NS;
        long earlyLimitNs = heldSoundAlone ? HELD_EARLY_DRIFT_NS : PLACE_AGAIN_ABOVE_NS;
        boolean offTheGuess = firstLookAtAGuess && (errorNs < -earlyLimitNs
                || !heldGuess && errorNs > PLACE_AGAIN_ABOVE_NS);
        placedAgain = aligned && (speedRefused || offTheGuess
                || Math.abs(errorNs) > resyncAboveNs);
        speedRefused = false;
        if (aligned && !placedAgain) {
            speed = AudioSyncPolicy.speedFor(errorNs, speed);
            return 0;
        }
        aligned = true;
        guessed = !byReport;
        heldGuess = heldStart;
        speed = AudioSyncPolicy.NORMAL_SPEED;
        long realign = AudioSyncPolicy.framesToRealign(errorNs, sampleRate);
        long most = MAX_STRETCH_NS * sampleRate / 1_000_000_000L;
        if (Math.abs(realign) > most) aligned = false;
        if (realign <= 0) {
            framesToSkip = Math.min(-realign, most);
            return 0;
        }
        return Math.min(realign, most);
    }
}
