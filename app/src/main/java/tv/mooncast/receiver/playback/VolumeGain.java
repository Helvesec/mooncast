package tv.mooncast.receiver.playback;

/** Turns the volume a sender sets, in decibels, into the linear gain of the audio output. */
public final class VolumeGain {
    /** The bottom of the range, where nothing is heard: the lowest step of the volume keys. */
    public static final double MINIMUM_DB = -30.0;
    /** The value a sender uses for "muted". */
    public static final double MUTED_DB = -144.0;

    private VolumeGain() {}

    /**
     * Whether nothing is heard: at the bottom of the range, at anything lower, and at anything
     * that is not a number. What is drawn of a volume reads its silence here too, so that the
     * loudspeaker is struck through where nothing is heard, and nowhere else.
     */
    public static boolean silent(double decibels) {
        return Double.isNaN(decibels) || decibels <= MINIMUM_DB;
    }

    /**
     * From 0 dB (full volume) down to just above -30 dB the gain follows the decibel scale;
     * what is {@link #silent} has none.
     */
    public static float fromDecibels(double decibels) {
        if (silent(decibels)) return 0f;
        if (decibels >= 0) return 1f;
        return (float) Math.pow(10.0, decibels / 20.0);
    }

    /** The gain the output plays at: the sender's, or none while this device silences it. */
    public static float heard(float gain, boolean silenced) {
        return silenced ? 0f : gain;
    }
}
