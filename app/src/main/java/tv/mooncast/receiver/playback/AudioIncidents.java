package tv.mooncast.receiver.playback;

import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * What cut or bent the sound of one audio stream, as {@link AudioPlayback} meets it. Each
 * incident is counted in {@link PlaybackStats}, whose periodic line is all that tells, on a
 * device nobody watches, whether the sound was heard as it was sent.
 *
 * <p>Incidents that may come by the hundred are told in the log in full the first few times
 * only, then each time their count reaches a power of two, with that count: a stream that
 * keeps failing says so in a few lines, and does not fall silent after the first.
 *
 * <p>A realignment is a placement of sound that had been placed already: on its deadline
 * again after it went off it, or afresh after a jump of the stream, after sound left out
 * for being late, after the playback delay moved, or on an output opened anew. What it left
 * out of the sound and the silence it wrote are counted with it. The first placement of a
 * stream, and the first after the sender discarded what it had sent, is the start of the
 * sound and not a realignment, whatever silence it writes; the sound it leaves out, of a
 * stream late from its first frame, is cut all the same and counted. Sound left out for being late
 * does the work of the realignment it comes with, and the placements that follow it are that
 * same realignment still, until sound is played whole on its deadline again: the frames a
 * decoder still held, given after the late ones were left out, are placed first, then what
 * follows them. The sound of the frames left out for being late is counted with what
 * realignments cut: the line says in one figure how much sound was taken out to keep the rest
 * on time.
 *
 * <p>Used from the thread of {@link AudioPlayer}. Nothing here allocates unless it writes to
 * the log.
 */
final class AudioIncidents {
    /** Refusals of the decoder and jumps told each one, before only powers of two are. */
    private static final int TOLD_EACH_TIME = 5;
    /** Frames left out for being late are told this long after the first, in one line. */
    private static final long LEFT_OUT_LOG_INTERVAL_NS = 1_000_000_000L;

    private final PlaybackStats stats;
    private final ReceiverLog log;
    private final int sampleRate;
    private final int samplesPerFrame;
    private long refusals;
    private long lastSoundRefusals;
    private long jumps;
    private long withoutSenderTime;
    private long dueTooFarAhead;
    private boolean clockWaitTold;
    /** Frames the decoder took and gave nothing for. */
    private long unanswered;
    /** Frames left out for being late and not told yet, and when the first of them was. */
    private long leftOutUntold;
    private long leftOutSinceNs;
    private long worstLateNs;
    /** The underruns of the output in use that the stats were given. */
    private int underrunsCounted;
    /** Sound was placed on its deadlines since the stream started or was discarded. */
    private boolean placedBefore;
    /** A placement is under way: the sound is not on its deadline yet. */
    private boolean placing;
    /** The last placement was a realignment: the silence it writes is counted. */
    private boolean realigning;
    /** A realignment was counted, and no sound was played whole on its deadline since. */
    private boolean realignmentGoesOn;
    /**
     * Sound was left out for being late since sound was last played whole on its deadline.
     * Kept over the placements that follow: a decoder that held frames gives them after
     * the late ones were left out, and they are placed before what follows them is.
     */
    private boolean leftOutSinceOnTime;

    AudioIncidents(PlaybackStats stats, ReceiverLog log, int sampleRate, int samplesPerFrame) {
        this.stats = stats;
        this.log = log;
        this.sampleRate = sampleRate;
        this.samplesPerFrame = samplesPerFrame;
    }

    /** The decoder refused a frame: it is played as silence in its place. */
    void frameRefused(AudioDecoderException cause) {
        stats.audioUndecodable();
        if (worthTelling(++refusals, TOLD_EACH_TIME)) {
            log.warn("An audio frame could not be decoded" + soFar(refusals, TOLD_EACH_TIME),
                    cause);
        }
    }

    /**
     * The decoder, told that the stream stopped, refused to give the sound it still held:
     * no frame of it was refused, but that sound is not heard.
     */
    void lastSoundRefused(AudioDecoderException cause) {
        stats.audioUnfinished();
        if (worthTelling(++lastSoundRefusals, TOLD_EACH_TIME)) {
            log.warn("The audio decoder could not give its last sound"
                    + soFar(lastSoundRefusals, TOLD_EACH_TIME), cause);
        }
    }

    /**
     * A frame the decoder took is given up without a sample of it: it is not played, and
     * nothing else would say so. A decoder that takes a stream it cannot decode gives no
     * failure, only nothing. Told for the first such frame, then each time their count
     * has doubled, so that a stream of which nothing plays says it in a few lines.
     */
    void unanswered() {
        stats.audioUnanswered();
        if (Long.bitCount(++unanswered) != 1) return;
        log.info("The audio decoder gave no sound for frames it took, " + unanswered
                + " so far: they are not played");
    }

    /** The stream does not go on where it was: the sender went elsewhere in its sound. */
    void jumped(long bySamples) {
        stats.audioJumped();
        if (worthTelling(++jumps, TOLD_EACH_TIME)) {
            log.info("Audio jumped by " + bySamples + " samples: what follows is placed afresh"
                    + soFar(jumps, TOLD_EACH_TIME));
        }
    }

    /**
     * A frame came too late to be played, by {@code lateNs} beyond what can be made up, and
     * was left out before it was decoded: that much sound is cut.
     */
    void leftOutLate(long lateNs, long nowNs) {
        stats.audioLeftOut();
        stats.audioCut(framesToNs(samplesPerFrame));
        leftOutSinceOnTime = true;
        if (leftOutUntold++ == 0) leftOutSinceNs = nowNs;
        worstLateNs = Math.max(worstLateNs, lateNs);
    }

    /** Says how much sound was left out for being late, a second after the first of it. */
    void tellLeftOutLate(long nowNs) {
        if (leftOutUntold == 0 || nowNs - leftOutSinceNs < LEFT_OUT_LOG_INTERVAL_NS) return;
        log.info(leftOutUntold + " audio frames came to be played too late, by up to "
                + worstLateNs / 1_000_000L + " ms beyond what can be made up, and were "
                + "left out undecoded");
        leftOutUntold = 0;
        worstLateNs = 0;
    }

    /**
     * The output in use has had nothing to play {@code count} times since it was opened.
     * One that counts fewer than before started again.
     */
    void underruns(int count) {
        if (count < underrunsCounted) underrunsCounted = 0;
        if (count > underrunsCounted) {
            stats.audioUnderruns(count - underrunsCounted);
            underrunsCounted = count;
        }
    }

    /**
     * A frame came without a sender time and is not played: nothing tells when it is due.
     * Told for the first such frame, then each time their count has doubled.
     */
    void withoutSenderTime() {
        stats.audioUntimed();
        if (Long.bitCount(++withoutSenderTime) != 1) return;
        log.info("Audio frames came without a sender time, " + withoutSenderTime
                + " so far: they are not played");
    }

    /** A frame came before the sender's clock was known and is not played. Told once. */
    void beforeTheSenderClock() {
        stats.audioUntimed();
        if (clockWaitTold) return;
        clockWaitTold = true;
        log.info("Audio waits for the sender's clock to be known");
    }

    /**
     * A frame due {@code aheadNs} from now, further ahead than sound is ever held for, is
     * not played. Told for the first, then for one in 512.
     */
    void dueTooFarAhead(long aheadNs) {
        stats.audioUntimed();
        if (dueTooFarAhead++ % 512 != 0) return;
        log.info("Audio due " + aheadNs / 1_000_000L
                + " ms ahead is not played: no sound is held that long");
    }

    /** The output was set to play at another speed. */
    void speedChanged() {
        stats.audioSpeedChanged();
    }

    /** The output was lost, or took nothing, and was replaced by a new one. */
    void outputReopened() {
        stats.audioOutputReopened();
        underrunsCounted = 0;
    }

    /**
     * The sound was measured against its deadline and {@link AudioSteering} decided.
     *
     * @param wasAligned the sound was on its deadlines before this measurement
     * @param placedAgain the measurement placed again a sound that was on its deadlines
     * @param alignedNow the sound is on its deadline once {@code silenceFrames} are written
     *        and what the steering owes is left out
     * @param silenceFrames silence written before the next sample
     */
    void measured(boolean wasAligned, boolean placedAgain, boolean alignedNow,
            long silenceFrames) {
        if (wasAligned && !placedAgain) {
            realignmentGoesOn = false;
            leftOutSinceOnTime = false;
            return;
        }
        // A placement too far from its deadline for one stretch goes on over the next
        // measurements: it is one placement still.
        if (placedAgain || !placing) {
            placing = true;
            realigning = placedBefore;
            // Sound left out for being late, since sound was last played on time, did the
            // work of the realignment under way: what follows is placed afresh, the frames
            // a decoder still held first, but it is the same incident. A measurement that
            // finds the sound off again is a new one.
            boolean sameIncident = !placedAgain && leftOutSinceOnTime && realignmentGoesOn;
            if (realigning && !sameIncident) {
                stats.audioRealigned();
                realignmentGoesOn = true;
            }
        }
        if (realigning && silenceFrames > 0) stats.audioSilenceAdded(framesToNs(silenceFrames));
        if (alignedNow) {
            placing = false;
            placedBefore = true;
        }
    }

    /**
     * A frame is played whole on its deadline: the realignment before it is over, and sound
     * cut after it is another incident, however soon.
     */
    void playedOnTime() {
        realignmentGoesOn = false;
        leftOutSinceOnTime = false;
    }

    /**
     * The steering left out {@code frames} of sound that a placement said to leave out. Sound
     * is sound, whichever placement cut it: the first one of a stream included.
     */
    void leftOutByPlacement(int frames) {
        if (frames > 0) stats.audioCut(framesToNs(frames));
    }

    /** The sender discarded what it had sent: what comes next is a start. */
    void discarded() {
        placedBefore = false;
        placing = false;
        realigning = false;
        // A realignment under way ends here: what the new sound loses is its own, and so is
        // what it leaves out for being late.
        realignmentGoesOn = false;
        leftOutSinceOnTime = false;
    }

    /** Whether the incident that brought its count to {@code count} is told in the log. */
    static boolean worthTelling(long count, int toldEachTime) {
        return count <= toldEachTime || Long.bitCount(count) == 1;
    }

    /** What a line of the log says of the count, once it no longer tells each incident. */
    static String soFar(long count, int toldEachTime) {
        return count <= toldEachTime ? "" : " (" + count + " so far)";
    }

    private long framesToNs(long frames) {
        return frames * 1_000_000_000L / sampleRate;
    }
}
