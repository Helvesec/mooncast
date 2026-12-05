package tv.mooncast.receiver.playback;

/**
 * How the audio output is kept on the sender's clock. The error of a sample is the instant it
 * will be heard minus the instant it is due: positive when the sound is late.
 *
 * <p>A small error is absorbed by playing half a percent faster or slower, which nobody hears.
 * A large one is not worth chasing at that pace and is removed at once, by inserting silence
 * or leaving sound out, which is heard.
 *
 * <p>How large depends on what the sound goes with. The sound of a mirrored screen, or of
 * any session that opened pictures, must stay with them: beyond 60 ms it is realigned. Sound
 * alone, music above all, has nothing to stay with: an output that falls behind is caught up
 * by the speed, unheard, up to 400 ms, a delay on what the sender shows of its track for a
 * minute or so. That is when the output can change its speed; one that plays at one speed
 * only has nothing else to catch up by, and keeps the rule of the pictures. The app then
 * adds no jump of its own to the one an output that falls behind makes itself; that jump,
 * sound the output did not play in time, it cannot take back. Chosen on 19 November 2026,
 * when an emulator's output fell behind by 77 to 105 ms five times in a minute of music,
 * each time cut at once; 400 ms is what the series of that minute needed not to be cut.
 */
public final class AudioSyncPolicy {
    /** Beyond this the output is realigned at once, when pictures go with the sound. */
    public static final long RESYNC_ABOVE_NS = 60_000_000L;
    /** Beyond this the output is realigned at once, when the sound is alone. */
    public static final long SOUND_ALONE_RESYNC_ABOVE_NS = 400_000_000L;
    /** A correction starts beyond this error and stops once the error is back within... */
    static final long CORRECT_ABOVE_NS = 5_000_000L;
    /** ...this one, so that the speed does not flip on every measurement. */
    static final long SETTLED_BELOW_NS = 1_000_000L;

    public static final double NORMAL_SPEED = 1.0;
    public static final double FAST_SPEED = 1.005;
    public static final double SLOW_SPEED = 0.995;

    private AudioSyncPolicy() {}

    public static boolean needsResync(long errorNs) {
        return needsResync(errorNs, false);
    }

    /**
     * @param soundAlone no pictures go with the sound, and its output can change its speed
     */
    public static boolean needsResync(long errorNs, boolean soundAlone) {
        return Math.abs(errorNs) > resyncAboveNs(soundAlone);
    }

    /** Beyond which error the output is realigned at once; see {@link #needsResync}. */
    public static long resyncAboveNs(boolean soundAlone) {
        return soundAlone ? SOUND_ALONE_RESYNC_ABOVE_NS : RESYNC_ABOVE_NS;
    }

    /** The speed to play at, given the error just measured and the speed in use. */
    public static double speedFor(long errorNs, double currentSpeed) {
        if (errorNs > CORRECT_ABOVE_NS) return FAST_SPEED;
        if (errorNs < -CORRECT_ABOVE_NS) return SLOW_SPEED;
        if (currentSpeed > NORMAL_SPEED && errorNs > SETTLED_BELOW_NS) return FAST_SPEED;
        if (currentSpeed < NORMAL_SPEED && errorNs < -SETTLED_BELOW_NS) return SLOW_SPEED;
        return NORMAL_SPEED;
    }

    /**
     * What puts the next sample on time: a positive count is frames of silence to write before
     * it, a negative count is frames of sound to leave out, zero is nothing to do.
     */
    public static long framesToRealign(long errorNs, int sampleRate) {
        return -Math.round(errorNs * (double) sampleRate / 1e9);
    }
}
