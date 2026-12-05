package tv.mooncast.receiver.playback;

/**
 * Tells the periodic log line where a delay of the sound comes from, at each measurement of
 * one audio stream: how much sound waited in the output, how long a write waited for room,
 * how long the output takes to present a sample, and how much time the output lost since the
 * stream began.
 *
 * <p>The time lost is the time that passed while the output held sound, less the time that
 * the sound it took in that while lasts at the speed it played at. An output that plays in
 * real time loses none, however its sound is cut or bent here; one that stalls loses the time
 * it stalled for, and keeps it lost when this device then cuts the sound or plays it faster
 * to be on time again: the line puts what the output lost beside what this device cut. A
 * while in which the output ran dry does not count: it took nothing because it had nothing,
 * which the underruns of the line tell; nor does the while in which an output was emptied or
 * replaced. The count runs over the whole stream, whatever placed the sound again: it says
 * what the output lost, the line says elsewhere what this device cut for it.
 *
 * <p>The time is counted on the clock of this device, the sound on the sample rate: an output
 * whose clock is slower than that rate loses time all along, 0.18 s in an hour at 50
 * millionths, and one whose clock is faster gains it, which counts below zero. That is a
 * steady slope of the total; a stall is a step. The line gives what was lost in its interval
 * as well, where a stall stands out from the slope.
 *
 * <p>Used from the thread of {@link AudioPlayer}; nothing here allocates.
 */
final class AudioOutputAccount {
    private final PlaybackStats stats;
    private final AudioOutputFeed feed;
    private final int sampleRate;
    private long behindNs;
    private boolean looked;
    private long lookedAtNs;
    private long consumedAtLook;
    private boolean heldSoundAtLook;

    AudioOutputAccount(PlaybackStats stats, AudioOutputFeed feed, int sampleRate) {
        this.stats = stats;
        this.feed = feed;
        this.sampleRate = sampleRate;
    }

    /**
     * The sound is measured against its deadline.
     *
     * @param consumedFrames what the output had taken out of its buffer, read for that
     *        measurement
     */
    void looked(long nowNs, long consumedFrames) {
        long bufferedFrames = feed.buffered(consumedFrames);
        double speed = feed.speed();
        long lostNs = 0;
        // A count lower than at the last look belongs to an output emptied or replaced since.
        if (looked && heldSoundAtLook && bufferedFrames > 0
                && consumedFrames >= consumedAtLook) {
            lostNs = nowNs - lookedAtNs - durationNs(consumedFrames - consumedAtLook, speed);
            behindNs += lostNs;
        }
        looked = true;
        lookedAtNs = nowNs;
        consumedAtLook = consumedFrames;
        heldSoundAtLook = bufferedFrames > 0;
        stats.audioBuffered(durationNs(bufferedFrames, speed));
        stats.audioWriteWait(feed.takeLongestWriteWaitNs());
        if (feed.latencyMeasured()) stats.audioOutputLatency(feed.latencyNs());
        stats.audioBehind(behindNs, lostNs);
    }

    /** How long that many frames last at that speed. */
    private long durationNs(long frames, double speed) {
        return Math.round(frames * 1e9 / (sampleRate * speed));
    }
}
