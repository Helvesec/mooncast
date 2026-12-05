package tv.mooncast.receiver.airplay;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Where a video played from its address is, as the sender reads it to draw its controls.
 * Immutable; a host builds one from what its player last reported.
 *
 * <p>A player has no number for what it does not know, the duration of a live stream above
 * all, and says so with NaN, an infinity or a negative flag. None of these can be written to
 * a sender, so the builder takes each as unknown: a time becomes 0, a range is left out.
 */
public final class PlaybackState {
    /** Before the player knows anything: not ready, no duration. */
    public static final PlaybackState NOT_READY = new Builder().build();

    /** Length of the video in seconds; 0 while unknown, as for a live stream. */
    public final double durationSeconds;
    public final double positionSeconds;
    /** Playback speed while playing, 0 while paused or loading. */
    public final double rate;
    /** True once the player can show pictures; a sender waits for it before it seeks. */
    public final boolean readyToPlay;
    /** True when the player has nothing left to show and waits for data. */
    public final boolean bufferEmpty;
    public final boolean bufferFull;
    /** True when what is loaded should last without a stall at the current pace. */
    public final boolean likelyToKeepUp;
    public final List<TimeRange> loadedRanges;
    public final List<TimeRange> seekableRanges;

    private PlaybackState(Builder builder) {
        durationSeconds = builder.durationSeconds;
        positionSeconds = builder.positionSeconds;
        rate = builder.rate;
        readyToPlay = builder.readyToPlay;
        bufferEmpty = builder.bufferEmpty;
        bufferFull = builder.bufferFull;
        likelyToKeepUp = builder.likelyToKeepUp;
        loadedRanges = Collections.unmodifiableList(new ArrayList<>(builder.loadedRanges));
        seekableRanges = Collections.unmodifiableList(new ArrayList<>(builder.seekableRanges));
    }

    public static Builder builder() { return new Builder(); }

    /**
     * This state with another position: what a host answers between the moment a sender
     * asked for a move and the moment its player took it up. A sender reads the state right
     * after it asked, and keeps what it reads then.
     */
    public PlaybackState at(double seconds) {
        Builder copy = new Builder();
        copy.durationSeconds = durationSeconds;
        copy.rate = rate;
        copy.readyToPlay = readyToPlay;
        copy.bufferEmpty = bufferEmpty;
        copy.bufferFull = bufferFull;
        copy.likelyToKeepUp = likelyToKeepUp;
        copy.loadedRanges.addAll(loadedRanges);
        copy.seekableRanges.addAll(seekableRanges);
        return copy.position(seconds).build();
    }

    public static final class Builder {
        private double durationSeconds;
        private double positionSeconds;
        private double rate;
        private boolean readyToPlay;
        private boolean bufferEmpty = true;
        private boolean bufferFull;
        private boolean likelyToKeepUp;
        private final List<TimeRange> loadedRanges = new ArrayList<>();
        private final List<TimeRange> seekableRanges = new ArrayList<>();

        private Builder() {}

        public Builder duration(double seconds) { durationSeconds = known(seconds); return this; }
        public Builder position(double seconds) { positionSeconds = known(seconds); return this; }
        public Builder rate(double value) { rate = known(value); return this; }
        public Builder readyToPlay(boolean value) { readyToPlay = value; return this; }

        public Builder buffer(boolean empty, boolean full, boolean keepsUp) {
            bufferEmpty = empty;
            bufferFull = full;
            likelyToKeepUp = keepsUp;
            return this;
        }

        public Builder loaded(double startSeconds, double durationSeconds) {
            if (isKnown(startSeconds) && isKnown(durationSeconds)) {
                loadedRanges.add(new TimeRange(startSeconds, durationSeconds));
            }
            return this;
        }

        public Builder seekable(double startSeconds, double durationSeconds) {
            if (isKnown(startSeconds) && isKnown(durationSeconds)) {
                seekableRanges.add(new TimeRange(startSeconds, durationSeconds));
            }
            return this;
        }

        /** False for NaN, an infinity and a negative number: a player's ways to say unknown. */
        private static boolean isKnown(double value) {
            return value >= 0 && value <= Double.MAX_VALUE;
        }

        private static double known(double value) {
            return isKnown(value) ? value : 0;
        }

        public PlaybackState build() { return new PlaybackState(this); }
    }
}
