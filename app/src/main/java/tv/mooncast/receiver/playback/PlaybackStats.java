package tv.mooncast.receiver.playback;

import java.util.Arrays;
import java.util.Locale;

/**
 * Counts what a session receives and what it presents, for the periodic log line a validation
 * run is judged on. Counters run from the start of the session; the timings of pictures are
 * kept for the interval between two reports only.
 *
 * <p>Two timings are kept for pictures, because the second cannot always be trusted. The
 * hand-over is measured here: the instant a decoded picture was given to the display, against
 * its deadline. The render time is what the decoder reports afterwards; before Android 14 it
 * may be the time that was asked for rather than the time the picture reached the screen, and
 * some pictures are not reported at all.
 */
public final class PlaybackStats {
    private static final int INTERVAL_SAMPLES = 1024;

    /** The values of one measurement between two reports. */
    private static final class Interval {
        private final long[] valuesNs = new long[INTERVAL_SAMPLES];
        private int count;

        void add(long valueNs) {
            if (count < INTERVAL_SAMPLES) valuesNs[count++] = valueNs;
        }

        void clear() { count = 0; }

        void appendTo(StringBuilder line) {
            if (count > 0) {
                long[] sorted = Arrays.copyOf(valuesNs, count);
                Arrays.sort(sorted);
                line.append("min=").append(millis(sorted[0]))
                        .append(" median=").append(millis(sorted[sorted.length / 2]))
                        .append(" max=").append(millis(sorted[sorted.length - 1]))
                        .append(' ');
            }
            line.append("n=").append(count);
        }
    }

    private final String renderTimeLabel;
    private long videoReceived;
    private long videoDecoded;
    private long videoShown;
    private long videoSkipped;
    private long videoUnseen;
    private long videoOverdue;
    private int videoQueueDepth;
    private final Interval handOver = new Interval();
    private final Interval lateness = new Interval();
    private long audioPlayed;
    private long audioLost;
    private long audioUnderruns;
    private long audioErrorNs;
    private boolean audioErrorKnown;
    private long audioUndecodable;
    private long audioUnanswered;
    private long audioLeftOut;
    private long audioDropped;
    private long audioJumps;
    private long audioRealigned;
    private long audioCutNs;
    private long audioAddedNs;
    private long audioSpeedChanges;
    private long audioReopened;
    private long audioUntimed;
    private long audioUnfinished;
    private long audioLateAtOutput;
    /** An audio output was looked at in this session: the line tells what it did. */
    private boolean audioOutputLooked;
    private long audioErrorMinNs;
    private long audioErrorMaxNs;
    private boolean audioErrorInInterval;
    private long audioLatencyNs;
    private boolean audioLatencyKnown;
    private long audioBufferedMinNs;
    private boolean audioBufferedInInterval;
    private long audioWriteWaitMaxNs;
    private boolean audioWriteWaitInInterval;
    private long audioBehindNs;
    private boolean audioBehindKnown;
    private long audioBehindIntervalNs;
    private boolean audioBehindInInterval;

    /**
     * @param renderTimesAreDisplayTimes whether the render times reported by the decoder are
     *        the instants pictures reached the screen, which holds from Android 14 on; the
     *        log line says which it is
     */
    public PlaybackStats(boolean renderTimesAreDisplayTimes) {
        renderTimeLabel = renderTimesAreDisplayTimes ? "late_ms(display) " : "late_ms(callback) ";
    }

    public synchronized void reset() {
        videoReceived = videoDecoded = videoShown = videoSkipped = videoOverdue = 0;
        videoUnseen = 0;
        videoQueueDepth = 0;
        handOver.clear();
        lateness.clear();
        audioPlayed = audioLost = 0;
        audioUnderruns = 0;
        audioErrorKnown = false;
        audioUndecodable = audioUnanswered = audioLeftOut = audioDropped = audioJumps = 0;
        audioRealigned = audioCutNs = audioAddedNs = audioSpeedChanges = audioReopened = 0;
        audioUntimed = audioUnfinished = audioLateAtOutput = 0;
        audioOutputLooked = false;
        audioErrorInInterval = audioBufferedInInterval = audioWriteWaitInInterval = false;
        audioBehindInInterval = false;
        audioLatencyKnown = audioBehindKnown = false;
    }

    public synchronized void videoReceived() { videoReceived++; }
    public synchronized void videoDecoded() { videoDecoded++; }
    /** A decoded picture was released without being shown. */
    public synchronized void videoSkipped() { videoSkipped++; }
    /**
     * A picture was decoded while a video of its own sender covered the session: it was
     * shown to nobody, and is not one the device was too slow for.
     */
    public synchronized void videoUnseen() { videoUnseen++; }
    /** Compressed pictures waiting for the decoder. */
    public synchronized void videoQueueDepth(int depth) { videoQueueDepth = depth; }

    /** A decoded picture was handed to the display. */
    public synchronized void videoShown() { videoShown++; }

    /**
     * A picture was handed to the display {@code afterDeadlineNs} after its deadline; negative
     * when ahead of it, which is the normal case: the display needs the picture a little
     * before it shows it. A picture handed over past its deadline is counted as overdue.
     */
    public synchronized void videoHandOver(long afterDeadlineNs) {
        handOver.add(afterDeadlineNs);
        if (afterDeadlineNs > 0) videoOverdue++;
    }

    /**
     * The decoder reports that a picture was rendered {@code lateNs} after its deadline;
     * negative when early. Not every picture shown is reported.
     */
    public synchronized void videoLateness(long lateNs) {
        lateness.add(lateNs);
    }

    public synchronized void audioPlayed() { audioPlayed++; }
    /** A frame that never arrived was replaced by silence. */
    public synchronized void audioLost() { audioLost++; }
    /**
     * The audio output had nothing to play {@code more} times since it was last looked at.
     * Added up over every output of the session: one opened anew, or for a new stream,
     * counts its own from zero.
     */
    public synchronized void audioUnderruns(long more) { audioUnderruns += more; }

    /**
     * The decoder refused a frame, played as silence in its place and counted played all
     * the same.
     */
    public synchronized void audioUndecodable() { audioUndecodable++; }
    /** The decoder refused to give the last sound of a stream that stopped. */
    public synchronized void audioUnfinished() { audioUnfinished++; }
    /** The decoder took a frame and gave nothing for it: it is not played. */
    public synchronized void audioUnanswered() { audioUnanswered++; }
    /** A frame came too late to be played and was left out undecoded. */
    public synchronized void audioLeftOut() { audioLeftOut++; }
    /** A frame went unplayed because more sound than the player holds waited before it. */
    public synchronized void audioDropped() { audioDropped++; }
    /** The stream did not go on where it was: what followed was placed afresh. */
    public synchronized void audioJumped() { audioJumps++; }
    /** Sound already placed on its deadlines was placed again. */
    public synchronized void audioRealigned() { audioRealigned++; }
    /**
     * Sound left out to put the rest on its deadlines: by a placement, the first of a stream
     * included, or with a frame that came too late to be played.
     */
    public synchronized void audioCut(long durationNs) { audioCutNs += durationNs; }
    /** Silence written by a realignment. */
    public synchronized void audioSilenceAdded(long durationNs) { audioAddedNs += durationNs; }
    /** The output was set to play at another speed, to make up a small error. */
    public synchronized void audioSpeedChanged() { audioSpeedChanges++; }
    /** The audio output was replaced by a new one. */
    public synchronized void audioOutputReopened() { audioReopened++; }
    /**
     * A frame was not played because its deadline could not be told: it came without a
     * sender time, before the sender's clock was known, or due further ahead than sound is
     * ever held for.
     */
    public synchronized void audioUntimed() { audioUntimed++; }
    /**
     * Sound handed over in time was cut all the same for being late: the output or this
     * device lost the time, which no playback delay makes up for. Counted once a second at
     * most. Read with the underruns: an output that runs dry was not given its sound in time
     * by this device; one that does not lost the time itself. Never counted on an output that
     * has not yet reported when it presents a frame: a count of none there says nothing of it.
     * Counted too when the deadline of sound handed over in time came more than 60 ms sooner
     * by a step of the estimate of the sender's clock, though nothing lost any time: no line
     * of the log tells such a step, and the count alone does not tell it apart.
     */
    public synchronized void audioLateAtOutput() { audioLateAtOutput++; }

    /**
     * The instant a sound is heard minus the instant it is due, as measured once a second:
     * the line gives the last, and the smallest and the largest of the interval.
     */
    public synchronized void audioError(long errorNs) {
        audioErrorNs = errorNs;
        audioErrorKnown = true;
        audioErrorMinNs = audioErrorInInterval ? Math.min(audioErrorMinNs, errorNs) : errorNs;
        audioErrorMaxNs = audioErrorInInterval ? Math.max(audioErrorMaxNs, errorNs) : errorNs;
        audioErrorInInterval = true;
        audioOutputLooked = true;
    }

    /** How long the audio output takes to present a sample, as last measured. */
    public synchronized void audioOutputLatency(long latencyNs) {
        audioLatencyNs = latencyNs;
        audioLatencyKnown = true;
        audioOutputLooked = true;
    }

    /**
     * How much sound waited in the audio output at a measurement: the line gives the least
     * of the interval. None means it ran dry, or nearly.
     */
    public synchronized void audioBuffered(long bufferedNs) {
        audioBufferedMinNs = audioBufferedInInterval
                ? Math.min(audioBufferedMinNs, bufferedNs) : bufferedNs;
        audioBufferedInInterval = true;
        audioOutputLooked = true;
    }

    /**
     * The longest time a write to the audio output waited for room since the last call: the
     * line gives the longest of the interval. An output that stops taking sound keeps its
     * writer waiting.
     */
    public synchronized void audioWriteWait(long waitedNs) {
        audioWriteWaitMaxNs = audioWriteWaitInInterval
                ? Math.max(audioWriteWaitMaxNs, waitedNs) : waitedNs;
        audioWriteWaitInInterval = true;
        audioOutputLooked = true;
    }

    /**
     * The time the audio output lost since the stream began: the time that passed while it
     * held sound, minus the time the sound it took lasts at the speed it played at. What this
     * device cut or wrote does not count in it; see {@link AudioOutputAccount}. A clock of the
     * output a little slower than the sample rate counts too, the more the longer the stream:
     * that is a steady slope, where a stall is a step. The line gives the total, and what was
     * lost in the interval, where a stall stands out from the slope.
     *
     * @param sinceLookNs what of it was lost since the output was last looked at
     */
    public synchronized void audioBehind(long behindNs, long sinceLookNs) {
        audioBehindNs = behindNs;
        audioBehindKnown = true;
        audioBehindIntervalNs = audioBehindInInterval ? audioBehindIntervalNs + sinceLookNs
                : sinceLookNs;
        audioBehindInInterval = true;
        audioOutputLooked = true;
    }

    /**
     * The log line for the interval that ends now; starts a new interval of timings. What cut
     * or bent the sound comes after the delay, and what the audio output did comes last, so
     * that a reader of the parts before reads them as it did.
     */
    public synchronized String report(long playbackDelayNs) {
        StringBuilder line = new StringBuilder(520);
        line.append("video received=").append(videoReceived)
                .append(" decoded=").append(videoDecoded)
                .append(" shown=").append(videoShown)
                .append(" skipped=").append(videoSkipped)
                .append(" overdue=").append(videoOverdue)
                .append(" queue=").append(videoQueueDepth);
        // Only for a session that was covered: the line of any other is the one it was.
        if (videoUnseen > 0) line.append(" unseen=").append(videoUnseen);
        line.append(" handover_ms ");
        handOver.appendTo(line);
        line.append(' ').append(renderTimeLabel);
        lateness.appendTo(line);
        line.append(" | audio played=").append(audioPlayed)
                .append(" lost=").append(audioLost)
                .append(" underruns=").append(audioUnderruns)
                .append(" error_ms=").append(millisOrUnknown(audioErrorKnown, audioErrorNs))
                .append(" | delay_ms=").append(playbackDelayNs / 1_000_000L);
        line.append(" | audio_incidents undecodable=").append(audioUndecodable)
                .append(" unanswered=").append(audioUnanswered)
                .append(" left_out=").append(audioLeftOut)
                .append(" dropped=").append(audioDropped)
                .append(" jumps=").append(audioJumps)
                .append(" realigned=").append(audioRealigned)
                .append(" cut_ms=").append(Math.round(audioCutNs / 1e6))
                .append(" added_ms=").append(Math.round(audioAddedNs / 1e6))
                .append(" speed_changes=").append(audioSpeedChanges)
                .append(" reopened=").append(audioReopened)
                .append(" untimed=").append(audioUntimed)
                .append(" unfinished=").append(audioUnfinished)
                .append(" late_at_output=").append(audioLateAtOutput);
        // Only once an audio output was looked at: the line of a session without sound is
        // the one it was.
        if (audioOutputLooked) {
            line.append(" | audio_output error_min_ms=")
                    .append(millisOrUnknown(audioErrorInInterval, audioErrorMinNs))
                    .append(" error_max_ms=")
                    .append(millisOrUnknown(audioErrorInInterval, audioErrorMaxNs))
                    .append(" latency_ms=")
                    .append(millisOrUnknown(audioLatencyKnown, audioLatencyNs))
                    .append(" buffered_min_ms=")
                    .append(millisOrUnknown(audioBufferedInInterval, audioBufferedMinNs))
                    .append(" write_wait_max_ms=")
                    .append(millisOrUnknown(audioWriteWaitInInterval, audioWriteWaitMaxNs))
                    .append(" behind_ms=")
                    .append(millisOrUnknown(audioBehindKnown, audioBehindNs))
                    .append(" behind_interval_ms=")
                    .append(millisOrUnknown(audioBehindInInterval, audioBehindIntervalNs));
        }
        handOver.clear();
        lateness.clear();
        audioErrorInInterval = audioBufferedInInterval = audioWriteWaitInInterval = false;
        audioBehindInInterval = false;
        return line.toString();
    }

    private static String millisOrUnknown(boolean known, long nanos) {
        return known ? millis(nanos) : "unknown";
    }

    private static String millis(long nanos) {
        return String.format(Locale.ROOT, "%.1f", nanos / 1e6);
    }
}
