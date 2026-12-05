package tv.mooncast.receiver.playback;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * The output of one audio stream as {@link AudioPlayback} places its sound on it: what has
 * been written to it, when the next sample written will be heard, its speed and its gain, and
 * a new output when it takes nothing any more. Frames are counted as {@link PcmOutput} counts
 * them: a new start of the output starts the count again, sets the speed back to normal and
 * makes {@link AudioSteering} place the sound afresh.
 *
 * <p>Every sample written goes through {@link JoinRamp}, which bends the joins: sound that
 * {@link AudioPlayback} says does not go on from what was written, silence written here and
 * the sound after it, and whatever is written after the output played silence of its own,
 * emptied, replaced or run dry, as its underruns tell.
 *
 * <p>Used from one thread, the one of {@link AudioPlayer}.
 */
final class AudioOutputFeed {
    private static final int SILENCE_CHUNK_MS = 10;
    /** Silence played before the first sound so that the output can report its latency. */
    private static final long PRIMING_MS = 500;
    /** Enough ahead that a burst of the mixer does not empty the buffer between two looks. */
    private static final long PRIMING_LOW_WATER_MS = 40;
    /**
     * An output that takes nothing for this long has stopped playing: what it holds is a
     * tenth of that. It is then replaced, as one whose device went away.
     */
    static final long OUTPUT_STUCK_NS = 1_000_000_000L;

    private final PcmOutput output;
    private final AudioPosition position;
    private final AudioOutputTimeline timeline;
    private final AudioSteering steering;
    private final AudioIncidents incidents;
    private final ReceiverLog log;
    private final LongSupplier nanoTime;
    private final BooleanSupplier interrupted;
    private final int channels;
    private final int sampleRate;

    private final PcmOutput.Presentation presentation = new PcmOutput.Presentation();
    private final short[] silence;
    private final JoinRamp joins;
    private final SoundTrail trail;
    private final boolean holdsMusic;
    private int largestPacketSamples;
    private MusicJoinLog joinLog;
    private short[] corrected;
    private MusicJoinPreparation preparation;
    private long preparationOffset;
    private SeekOutputGain.Output seekGain;
    private boolean sourceHeld;
    private long sourceJoinPosition = AudioPosition.NO_POSITION;
    private boolean writingSilence;
    /** What was written last is silence written here. */
    private boolean silenceLast;
    /** The underruns the output had counted at the last write. */
    private int underrunsAtWrite;
    private float appliedGain = Float.NaN;
    private double speed = AudioSyncPolicy.NORMAL_SPEED;
    private boolean speedAdjustable = true;
    private long writtenFrames;
    private long primedFrames;
    /** The longest a write waited for room in the output since it was last asked. */
    private long longestWriteWaitNs;
    /** What the write under way waited for room so far. */
    private long writeWaitNs;
    /** The output in use was lost during the last {@link #writeOut}. */
    private boolean outputLost;
    private boolean presentationKnown;
    /** A reused platform timestamp must belong to this output generation. */
    private long generationStartedNs = Long.MIN_VALUE;

    /**
     * @param timeline when what is written will be heard; also read by {@link SoundLateness}
     * @param steering the placement of the sound, told when the output starts again
     * @param nanoTime the clock of {@link AudioPlayback}, {@link System#nanoTime()}
     * @param interrupted true when writing should stop at once
     * @param rampFrames how many frames {@link JoinRamp} bends a join over
     */
    AudioOutputFeed(PcmOutput output, AudioOutputTimeline timeline, AudioSteering steering,
            AudioIncidents incidents, ReceiverLog log, LongSupplier nanoTime,
            BooleanSupplier interrupted, int channels, int sampleRate, int rampFrames) {
        this(output, timeline, steering, incidents, log, nanoTime, interrupted,
                channels, sampleRate, rampFrames, false, 1);
    }

    AudioOutputFeed(PcmOutput output, AudioOutputTimeline timeline, AudioSteering steering,
            AudioIncidents incidents, ReceiverLog log, LongSupplier nanoTime,
            BooleanSupplier interrupted, int channels, int sampleRate, int rampFrames,
            boolean holdsMusic, int packetFrames) {
        this.output = output;
        position = new AudioPosition(sampleRate);
        this.timeline = timeline;
        this.steering = steering;
        this.incidents = incidents;
        this.log = log;
        this.nanoTime = nanoTime;
        this.interrupted = interrupted;
        this.channels = channels;
        this.sampleRate = sampleRate;
        this.holdsMusic = holdsMusic;
        largestPacketSamples = Math.max(1, packetFrames) * channels;
        silence = new short[sampleRate * SILENCE_CHUNK_MS / 1000 * channels];
        joins = new JoinRamp(channels, rampFrames);
        trail = new SoundTrail(channels, sampleRate);
    }

    /** Called while music is first held, before any resumed sample can be written. */
    void reserveHeldDiagnostic(List<SoundPiece> pieces) {
        if (!holdsMusic || joinLog != null) return;
        for (SoundPiece piece : pieces) {
            largestPacketSamples = Math.max(largestPacketSamples, piece.frames * channels);
        }
        joinLog = new MusicJoinLog(log, channels, sampleRate, output::underruns);
        corrected = new short[largestPacketSamples];
    }

    /**
     * Before the first sound, keeps a little silence playing so that the output starts and
     * reports its latency; the first sound is then placed with a measurement, not a guess.
     */
    void keepGoing() throws AudioOutputException {
        if (joinLog != null && joinLog.observes(false)) joinLog.poll(nanoTime.getAsLong());
        if (steering.aligned() || timeline.latencyMeasured()
                || primedFrames >= PRIMING_MS * sampleRate / 1000) {
            return;
        }
        readReport(nanoTime.getAsLong());
        // Filled up to the mark each time: one chunk per look would be played by the next
        // look, and an output that keeps running dry tells nothing about its latency.
        while (writtenFrames - consumedFrames() < PRIMING_LOW_WATER_MS * sampleRate / 1000
                && !interrupted.getAsBoolean()) {
            writeSilenceChunk(silence.length / channels);
            primedFrames += silence.length / channels;
        }
    }

    /** What the output holds is dropped, and its frames are counted afresh. */
    void discard() { discard(false); }

    void discard(boolean retainingPrepared) {
        if (preparation != null) {
            if (retainingPrepared) preparation.stopPreview();
            else preparation.cancel();
            if (joinLog != null) joinLog.correction(preparation);
        } else if (joinLog != null) joinLog.correction(null);
        preparation = null;
        if (joinLog != null && joinLog.observes(false)) joinLog.discard(nanoTime.getAsLong());
        sourceHeld = false;
        sourceJoinPosition = AudioPosition.NO_POSITION;
        output.discard();
        joins.fromSilence();
        restart();
    }

    /** The sound given to the output that it has not taken yet, oldest first. */
    List<SoundPiece> unheard() {
        long consumed = consumedFrames();
        long notKept = trail.notKept(consumed);
        if (notKept > 0) {
            log.info("The audio output held " + notKept * 1000 / sampleRate + " ms more than"
                    + " was kept of it: that much is not played again");
        }
        return trail.beyond(consumed);
    }

    void seekGain(SeekOutputGain gain) { seekGain = gain.output(sampleRate, channels); }

    void setGain(float wanted) {
        if (wanted != appliedGain) {
            output.setGain(wanted);
            appliedGain = wanted;
        }
    }

    /** Frames the output has taken out of its buffer so far. */
    long consumed() {
        return consumedFrames();
    }

    /**
     * Frames written that the output has not taken yet.
     *
     * @param consumed what {@link #consumed} told
     */
    long buffered(long consumed) {
        return Math.max(0, writtenFrames - consumed);
    }

    /** The speed the output was last set to play at. */
    double speed() {
        return speed;
    }

    /** The longest a write waited for room in the output since the last call; then none. */
    long takeLongestWriteWaitNs() {
        long longest = longestWriteWaitNs;
        longestWriteWaitNs = 0;
        return longest;
    }

    /** Whether the output has played all that was written to it. */
    boolean ranDry() {
        return writtenFrames <= consumedFrames();
    }

    /**
     * When the next sample written will be heard.
     *
     * @param consumed what {@link #consumed} told
     */
    long presentationNs(long consumed, long now) {
        return timeline.presentationNs(writtenFrames, consumed, now);
    }

    /**
     * Whether {@link #presentationNs} stands on a report of the output, not on a guess.
     *
     * @param consumed what {@link #consumed} told
     */
    boolean toldByReport(long consumed, long now) {
        return timeline.toldByReport(writtenFrames, consumed, now);
    }

    boolean latencyMeasured() {
        return timeline.latencyMeasured();
    }

    long measuredLatencyNs() {
        return timeline.latencyMeasured() ? timeline.latencyNs() : 0;
    }

    void rememberLatency(long latencyNs) { timeline.rememberLatency(latencyNs); }

    long latencyNs() {
        return timeline.latencyNs();
    }

    int underruns() {
        return output.underruns();
    }

    /** False once the output turned down a change of speed: it plays at one speed only. */
    boolean speedAdjustable() {
        return speedAdjustable;
    }

    void readReport(long now) {
        if (output.presentation(presentation) && presentation.nanoTime >= generationStartedNs
                && presentation.frame > 0
                && presentation.frame <= writtenFrames) {
            timeline.onReport(presentation.frame, presentation.nanoTime,
                    consumedFrames(), writtenFrames, now);
        }
    }

    AudioPosition position() { return position; }

    /** Observes playback for the card without feeding its clock back into audio scheduling. */
    void observePosition() {
        long now = nanoTime.getAsLong();
        if (output.presentation(presentation)) {
            presentationKnown = true;
            if (presentation.nanoTime <= now && presentation.frame <= writtenFrames) {
                position.presented(presentation.frame, presentation.nanoTime);
            }
        } else if (!presentationKnown) {
            // The playback head still measures consumption on outputs without timestamps.
            position.presented(Math.min(writtenFrames, consumedFrames()), now);
        }
    }

    void sourceHeld(boolean held, long joinPosition) {
        sourceHeld = held;
        sourceJoinPosition = joinPosition;
    }

    void closeDiagnostic() {
        if (preparation != null) {
            preparation.cancel();
            if (joinLog != null) joinLog.correction(preparation);
        } else if (joinLog != null) joinLog.correction(null);
        if (joinLog != null && joinLog.observes(false)) joinLog.close(nanoTime.getAsLong());
    }

    void observeJoin(MusicJoinPreparation value) { if (joinLog != null) joinLog.observe(value); }

    void prepareJoin(MusicJoinPreparation value) {
        observeJoin(value);
        prepareJoin(value, 0);
    }

    void prepareJoin(MusicJoinPreparation value, long offset) {
        if (value == null) {
            if (preparation != null) preparation.cancel();
            if (joinLog != null) joinLog.correction(preparation);
        }
        preparation = value;
        preparationOffset = offset;
    }

    void writeSilence(long frames) throws AudioOutputException {
        long left = frames;
        while (left > 0 && !interrupted.getAsBoolean()) {
            int count = (int) Math.min(left, silence.length / channels);
            writeSilenceChunk(count);
            left -= count;
        }
    }

    /**
     * Writes sound.
     *
     * @param count interleaved samples, whole frames
     * @param goesOn the sound goes on from the sound written last, without a sample missing
     *        in between; silence written here since breaks it all the same
     */
    void writeSound(short[] samples, int offset, int count, boolean goesOn)
            throws AudioOutputException {
        writeSound(samples, offset, count, goesOn, AudioPosition.NO_POSITION);
    }

    void writeSound(short[] samples, int offset, int count, boolean goesOn, long sourcePosition)
            throws AudioOutputException {
        writingSilence = false;
        largestPacketSamples = Math.max(largestPacketSamples, count);
        int taken = write(samples, offset, count, goesOn && !silenceLast, sourcePosition);
        if (preparation != null) preparation.written(sourcePosition + preparationOffset, taken / channels);
        trail.add(samples, offset, count, sourcePosition, writtenFrames - taken / channels,
                isResumeJoin(sourcePosition), preparation, sourcePosition + preparationOffset);
        if (preparation != null && preparation.past(sourcePosition + preparationOffset
                + taken / channels)) {
            preparation = null;
            if (joinLog != null) joinLog.correction(null);
        }
        silenceLast = false;
    }

    private void writeSilenceChunk(int frames) throws AudioOutputException {
        writingSilence = true;
        write(silence, 0, frames * channels, silenceLast, AudioPosition.NO_POSITION);
        silenceLast = true;
    }

    /**
     * Writes through the bend of the joins: see {@link JoinRamp}. An output that is lost on
     * the way is replaced, once in a write: what is left of it goes to the new one, which
     * played nothing before it, bent from zero.
     *
     * @return how many samples were taken, by an output lost on the way included
     */
    private int write(short[] samples, int offset, int count, boolean goesOn, long sourcePosition)
            throws AudioOutputException {
        int underruns = output.underruns();
        if (underruns != underrunsAtWrite) {
            // The output had nothing to play since the last write: it played silence.
            underrunsAtWrite = underruns;
            joins.fromSilence();
        } else if (!goesOn) {
            joins.join();
        }
        writeWaitNs = 0;
        boolean reopened = false;
        int done = 0;
        while (done < count) {
            int left = count - done;
            short[] source = samples;
            int from = offset + done;
            if (!writingSilence && preparation != null && corrected != null) {
                // PCM packets may grow after the pause. Reuse the reserved packet buffer
                // in slices, retaining one output write/reopen operation and its dates.
                left = Math.min(left, corrected.length);
                short[] replacement = preparation.copy(samples, from, left,
                        advanced(sourcePosition, done) + preparationOffset, corrected);
                if (replacement != null) { source = replacement; from = 0; }
            }
            int bent = joins.bend(source, from, left);
            // The bent samples come from an array of their own: the one of the silence is
            // shared.
            outputLost = false;
            int taken = bent > 0 ? writeOut(joins.bent(), 0, bent, advanced(sourcePosition, done)) : 0;
            if (!outputLost && taken == bent && bent < left) {
                taken += writeOut(source, from + bent, left - bent,
                        advanced(sourcePosition, done + bent));
            }
            done += taken;
            if (!outputLost) {
                if (taken < left) break;
                continue;
            }
            if (reopened) {
                throw new AudioOutputException("The audio output was lost twice in a row", null);
            }
            reopened = true;
            reopen();
        }
        longestWriteWaitNs = Math.max(longestWriteWaitNs, writeWaitNs);
        return done;
    }

    /**
     * Writes to the output in use until all is taken, writing stops or the output is lost,
     * which {@link #outputLost} then tells. Adds what it waited for room to
     * {@link #writeWaitNs}.
     *
     * @return how many samples the output took
     */
    private int writeOut(short[] samples, int offset, int count, long sourcePosition)
            throws AudioOutputException {
        int done = 0;
        long refusedSinceNs = Long.MIN_VALUE;
        while (done < count && !interrupted.getAsBoolean()) {
            boolean observe = joinLog != null && joinLog.observes(sourceHeld);
            long beginsNs = 0;
            if (observe) {
                long nowBeforeWrite = nanoTime.getAsLong();
                joinLog.poll(nowBeforeWrite);
                beginsNs = timeline.presentationNs(writtenFrames + done / channels,
                        consumedFrames(), nowBeforeWrite);
            }
            long seekAtNs = seekGain != null
                    ? timeline.presentationNs(writtenFrames + done / channels, consumedFrames(),
                            nanoTime.getAsLong()) : 0;
            int result = seekGain == null ? output.write(samples, offset + done, count - done)
                    : seekGain.write(output, samples, offset + done, count - done,
                            advanced(sourcePosition, done), seekAtNs, sourceHeld);
            writeWaitNs += output.writeWaitNs();
            if (result == 0) {
                long now = nanoTime.getAsLong();
                if (refusedSinceNs == Long.MIN_VALUE) refusedSinceNs = now;
                if (now - refusedSinceNs < OUTPUT_STUCK_NS) continue;
                log.info("The audio output took nothing for "
                        + OUTPUT_STUCK_NS / 1_000_000L + " ms: it is opened anew");
                result = PcmOutput.LOST;
            }
            refusedSinceNs = Long.MIN_VALUE;
            if (result == PcmOutput.LOST) {
                outputLost = true;
                break;
            }
            if (observe) {
                joinLog.written(samples, offset + done, result, sourceHeld, writingSilence,
                        beginsNs, done == 0 && isResumeJoin(sourcePosition), preparation);
                if (joinLog.observes(false)) joinLog.poll(nanoTime.getAsLong());
            }
            done += result;
        }
        position.written(writtenFrames, done / channels, sourcePosition);
        writtenFrames += done / channels;
        return done;
    }

    /** Replaces an output that was lost: what was written to it is not in the new one. */
    private void reopen() throws AudioOutputException {
        if (joinLog != null && joinLog.observes(false)) joinLog.discard(nanoTime.getAsLong());
        incidents.underruns(output.underruns());
        output.reopen();
        incidents.outputReopened();
        underrunsAtWrite = 0;
        joins.fromSilence();
        speed = AudioSyncPolicy.NORMAL_SPEED;
        timeline.setSpeed(speed);
        restart();
    }

    void setSpeed(double wanted) {
        if (wanted == speed || !speedAdjustable) return;
        if (output.setSpeed(wanted)) {
            speed = wanted;
            timeline.setSpeed(wanted);
            incidents.speedChanged();
        } else {
            speedAdjustable = false;
        }
    }

    private boolean isResumeJoin(long sourcePosition) {
        return sourceJoinPosition != AudioPosition.NO_POSITION
                && sourcePosition == sourceJoinPosition;
    }

    private long advanced(long sourcePosition, int samples) {
        return sourcePosition == AudioPosition.NO_POSITION ? sourcePosition
                : sourcePosition + samples / channels;
    }

    /** Frames the output took so far; the trail lets go of them. */
    private long consumedFrames() {
        long consumed = output.consumedFrames();
        trail.taken(consumed);
        return consumed;
    }

    private void restart() {
        generationStartedNs = nanoTime.getAsLong();
        position.reset();
        trail.clear();
        presentationKnown = false;
        writtenFrames = 0;
        primedFrames = 0;
        steering.restart();
        timeline.onFlush();
        setSpeed(steering.speed());
    }
}
