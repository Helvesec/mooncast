package tv.mooncast.receiver.playback;

import java.util.function.LongSupplier;
import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * What the arrivals of one audio stream tell the playback delay: it is raised when the output
 * is measured to need more time than the sound leaves it, and let back down once the sound has
 * long come with more time than it needs. Moving the sound to the deadlines the delay then
 * gives is left to {@link AudioPlayback}.
 *
 * <p>Used from one thread, the one of {@link AudioPlayer}.
 */
final class SoundDelayNeed {
    /**
     * In how many slices of {@link DeliveryLag} in a row the sound must have been short of
     * time before the delay is raised for it: two seconds of sound coming in.
     */
    private static final int LASTING_SLICES = 20;

    private final PlaybackDelay delay;
    private final SpareRoom spare;
    private final ReceiverLog log;
    private final LongSupplier nanoTime;
    private final DeliveryLag lag;
    /** The count of slices of {@link #lag} when the delay was first found short, or -1. */
    private long shortSinceSlice = -1;

    /**
     * @param spare when sound with room to spare lets the delay be taken back; also held by
     *        {@link SoundLateness}, which tells it of sound cut for being late
     * @param nanoTime the clock of {@link AudioPlayback}, {@link System#nanoTime()}
     * @param frameNs how long the sound of one frame lasts
     */
    SoundDelayNeed(PlaybackDelay delay, SpareRoom spare, ReceiverLog log, LongSupplier nanoTime,
            long frameNs) {
        this.delay = delay;
        this.spare = spare;
        this.log = log;
        this.nanoTime = nanoTime;
        lag = new DeliveryLag(frameNs);
    }

    /**
     * A frame with a deadline was handed over, in the order of the stream.
     *
     * @param deliveredNs when the network handed it over
     * @param lagNs that instant minus the one its sender time stands for on this device
     */
    void arrived(long deliveredNs, long lagNs) {
        lag.add(deliveredNs, lagNs);
    }

    /**
     * Raises the playback delay when the output is measured to need more time than the sound
     * usually leaves it. Every deadline moves with it, for the pictures at once;
     * {@code AudioPlayback.followDelay} then moves the sound.
     *
     * <p>The delay is lowered again only slowly, so the need must be the stream's and not a
     * moment's: either every frame so far came on its own and tells the same, as with a
     * sender that leaves no margin, or the need was there at each look for two seconds of
     * sound.
     *
     * <p>Sound that has long come with more time than the output needs lets the delay be
     * taken back, a step at a time, as {@link SpareRoom} says: what it was raised for, for
     * the sound or for the pictures, is over. Not while sound is cut for being late: see
     * {@link SoundLateness}.
     *
     * <p>What the sound usually needs is told to the delay as soon as it could ask for a
     * raise: a raise made meanwhile for the pictures then covers the sound in the same move.
     *
     * @param latencyMeasured whether the output reported when it presents a frame
     * @param latencyNs the time the output takes, as last measured
     */
    void look(boolean latencyMeasured, long latencyNs) {
        if (!latencyMeasured || !lag.known()) return;
        long usualNs = lag.usualNs();
        if (lag.steadyFromTheStart() || lag.slices() >= LASTING_SLICES) {
            delay.soundUsuallyNeeds(usualNs, latencyNs);
        }
        if (!delay.shortForAudio(usualNs, latencyNs)) {
            shortSinceSlice = -1;
            long neededNs = PlaybackDelay.forAudio(lag.highNs(), latencyNs);
            if (spare.look(neededNs, lag.slices(), nanoTime.getAsLong())) {
                log.info("Playback delay lowered to " + delay.currentNs() / 1_000_000L
                        + " ms: sound has long been handed over with time to spare");
            }
            return;
        }
        delay.keep(PlaybackDelay.Medium.SOUND);
        if (shortSinceSlice < 0) shortSinceSlice = lag.slices();
        if (!lag.steadyFromTheStart() && lag.slices() - shortSinceSlice < LASTING_SLICES) return;
        delay.requireForAudio(usualNs, latencyNs);
        shortSinceSlice = -1;
        log.info("Playback delay raised to " + delay.currentNs() / 1_000_000L
                + " ms: sound is handed over " + usualNs / 1_000_000L + " ms from its "
                + "sender time and the audio output takes " + latencyNs / 1_000_000L
                + " ms");
    }

    /** What the arrivals so far told about the stream no longer holds for what follows. */
    void forget() {
        lag.clear();
        shortSinceSlice = -1;
        spare.forget();
        delay.needUnknown(PlaybackDelay.Medium.SOUND);
    }
}
