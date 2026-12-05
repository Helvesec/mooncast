package tv.mooncast.receiver.volume;

import tv.mooncast.receiver.playback.VolumeGain;

/**
 * The volume a sender set, as the screen shows it: in the sixteen steps the volume keys of an
 * iPhone go by, from -30 dB to 0 dB by 1.875 dB, read by the same law as the sound
 * ({@link VolumeGain}). At the bottom of that range and below it nothing is heard: no step at
 * all. What is heard, however little, has a step.
 */
public final class VolumeShown {
    public static final int STEPS = 16;

    /** From 0 (silent) to {@link #STEPS} (full). */
    public final int steps;
    /** From 0 to 1, straight in decibels: for a drawing that is not in steps. */
    public final float share;

    private VolumeShown(int steps, float share) {
        this.steps = steps;
        this.share = share;
    }

    public static VolumeShown of(double decibels) {
        if (VolumeGain.silent(decibels)) return new VolumeShown(0, 0f);
        if (decibels >= 0) return new VolumeShown(STEPS, 1f);
        float share = (float) ((decibels - VolumeGain.MINIMUM_DB) / -VolumeGain.MINIMUM_DB);
        return new VolumeShown(Math.max(1, Math.round(share * STEPS)), share);
    }

    /** No step: the bottom of the range, or "muted". */
    public boolean silent() {
        return steps == 0;
    }

    @Override public boolean equals(Object other) {
        if (!(other instanceof VolumeShown)) return false;
        VolumeShown that = (VolumeShown) other;
        return steps == that.steps && Float.compare(share, that.share) == 0;
    }

    @Override public int hashCode() {
        return 31 * steps + Float.hashCode(share);
    }

    /** As the log writes it: "15 of 16", or "silent". */
    @Override public String toString() {
        return silent() ? "silent" : steps + " of " + STEPS;
    }
}
