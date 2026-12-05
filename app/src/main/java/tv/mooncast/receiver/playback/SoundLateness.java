package tv.mooncast.receiver.playback;

import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * What sound cut for being late tells the playback delay.
 *
 * <p>Such sound has no room to give back, however early it was handed over: each cut, a
 * frame left out undecoded or sound realigned away, holds the delay, and no step is taken
 * back until the sound has had room for as long as {@link SpareRoom} asks, counted from the
 * last cut. Nothing is raised for it here: a longer delay spares only sound the network
 * handed over too late, and holds the pictures back as long as it lasts.
 *
 * <p>That room is counted in the sound handed over, as {@link SpareRoom} counts it: a sound
 * that falls silent after a cut, its stream still open, holds the delay until it comes back
 * and has had its room, however long the pictures have room meanwhile, as a sound that
 * falls silent while its room is counted does.
 *
 * <p>Sound that was handed over in time and is cut all the same is late by the doing of the
 * output or of this device: what a longer delay adds waits upstream of the decoder, and the
 * output holds no more for it. It is counted and told, and the line says which of the two
 * lost the time. An output that ran dry since the look before had nothing to play for a
 * while: this device did not write its sound in time, held up as it was. One that did not
 * run dry had its sound and lost the time after this app, in the output itself. The words
 * are the same whichever it is up to "sooner than it had to be"; only the underruns of the
 * output tell the two apart, as a test of 19 November 2026 showed, the app stopped 300 ms.
 * Sound handed over in time whose
 * deadline came more than {@link AudioSyncPolicy#RESYNC_ABOVE_NS} sooner, by a step of the
 * estimate of the sender's clock, is counted too, though neither lost any time: no line of
 * the log tells such a step, and the count alone does not tell it apart.
 *
 * <p>All of this holds only once the output has reported when it presents a frame. Until it
 * has, the time it takes is not known, nor whether sound was handed over in time, and the
 * sound tells the delay nothing, its room no more than its cuts: the delay is then not held
 * for sound cut for being late, nothing is counted as late at the output, and the pictures
 * alone take the delay back, as before.
 *
 * <p>Used from the thread of the sound.
 */
final class SoundLateness {
    /**
     * How long a moment of sound late at the output lasts, counted from its first cut: the
     * cuts within it are that moment, and the first one after it begins the next, however
     * close it comes to the cut before.
     */
    static final long SAME_MOMENT_NS = 1_000_000_000L;

    private final PlaybackDelay delay;
    private final SpareRoom spare;
    private final AudioOutputTimeline timeline;
    private final PlaybackStats stats;
    private final ReceiverLog log;
    /** Moments of sound late at the output though handed over in time, and when the last began. */
    private long lateAtOutput;
    private long lateAtOutputAtNs;
    /** The underruns the output had counted at the last measurement of the sound. */
    private int underrunsAtLook;

    SoundLateness(PlaybackDelay delay, SpareRoom spare, AudioOutputTimeline timeline,
            PlaybackStats stats, ReceiverLog log) {
        this.delay = delay;
        this.spare = spare;
        this.timeline = timeline;
        this.stats = stats;
        this.log = log;
    }

    /**
     * The sound was measured against its deadline.
     *
     * @param underruns how many times the output in use had nothing to play, since it was
     *        opened
     */
    void looked(int underruns) {
        underrunsAtLook = underruns;
    }

    /**
     * Sound is about to be cut for being late, or, sound alone, was found later than pictures
     * would allow and is made up by the speed: late at the output all the same.
     *
     * @param nowNs the current {@link System#nanoTime()}
     * @param lagNs when its frame was handed over, counted from its sender time
     * @param underruns how many times the output in use had nothing to play, since it was
     *        opened
     */
    void onCut(long nowNs, long lagNs, int underruns) {
        if (!timeline.latencyMeasured()) return;
        spare.none();
        long marginNs = delay.currentNs() - lagNs - Math.max(0, timeline.latencyNs());
        // An output opened anew since the look before counts from zero.
        int ranDry = underruns >= underrunsAtLook ? underruns - underrunsAtLook : underruns;
        if (marginNs >= 0) lateAtOutput(nowNs, marginNs, ranDry);
    }

    /** Counts a moment of sound late at the output, told at the first and each power of two. */
    private void lateAtOutput(long nowNs, long marginNs, int ranDry) {
        if (lateAtOutput > 0 && nowNs - lateAtOutputAtNs < SAME_MOMENT_NS) return;
        lateAtOutputAtNs = nowNs;
        stats.audioLateAtOutput();
        if (Long.bitCount(++lateAtOutput) != 1) return;
        String who = ranDry == 0
                ? "the output did not run dry since the look before: it lost that time itself,"
                        + " after this app"
                : "the output ran dry " + (ranDry == 1 ? "once" : ranDry + " times")
                        + " since the look before: this device was late to write it";
        log.info("Sound is late at the output though it was handed over "
                + marginNs / 1_000_000L + " ms sooner than it had to be, and " + who + ", "
                + lateAtOutput + " so far: no delay makes up for that");
    }
}
