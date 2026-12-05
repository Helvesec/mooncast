package tv.mooncast.receiver.playback;

import java.util.Arrays;

/**
 * Sound already decoded, with its place in the sender's count of samples: at most the length
 * of one frame of the stream. A piece without samples stands for a frame that was lost.
 */
final class SoundPiece {
    /** Where its first sample is in the sender's count of samples. */
    final long position;
    /** How many samples of each channel. */
    final int frames;
    /** Interleaved; null for a frame that was lost. */
    final short[] samples;
    /** When its first sample is due on the sender's clock, or {@link Long#MIN_VALUE}. */
    final long senderTimeNs;
    /** When the network handed it over, or {@link Long#MIN_VALUE}. */
    final long deliveredNs;
    /** Held through a pause, and timed again at the resume. */
    final boolean held;
    /** Its first sample does not go on from the one before it, whatever its place says. */
    final boolean apart;
    /** A previous held-to-new join begins here, even if a later pause held both sides. */
    final boolean resumeJoin;
    final MusicJoinPreparation preparation;
    final long preparationPosition;

    SoundPiece(long position, int frames, short[] samples, long senderTimeNs, long deliveredNs) {
        this(position, frames, samples, senderTimeNs, deliveredNs, false, false, false, null, position);
    }

    private SoundPiece(long position, int frames, short[] samples, long senderTimeNs,
            long deliveredNs, boolean held, boolean apart, boolean resumeJoin,
            MusicJoinPreparation preparation, long preparationPosition) {
        this.position = position;
        this.frames = frames;
        this.samples = samples;
        this.senderTimeNs = senderTimeNs;
        this.deliveredNs = deliveredNs;
        this.held = held;
        this.apart = apart;
        this.resumeJoin = resumeJoin;
        this.preparation = preparation;
        this.preparationPosition = preparationPosition;
    }

    boolean lost() { return samples == null; }

    long end() { return position + frames; }

    /** The samples of it from {@code from} to {@code to}, counted from its first. */
    SoundPiece part(int from, int to, int sampleRate) {
        if (from == 0 && to == frames) return this;
        short[] kept = null;
        if (samples != null) {
            int channels = samples.length / frames;
            kept = Arrays.copyOfRange(samples, from * channels, to * channels);
        }
        long due = senderTimeNs == Long.MIN_VALUE ? Long.MIN_VALUE
                : senderTimeNs + from * 1_000_000_000L / sampleRate;
        return new SoundPiece(position + from, to - from, kept, due, deliveredNs, held, apart,
                resumeJoin && from == 0, preparation, preparationPosition + from);
    }

    /** The same sound at another place, due at another instant, as held through a pause. */
    SoundPiece heldAt(long place, long dueSenderNs) {
        return new SoundPiece(place, frames, samples, dueSenderNs, deliveredNs, true, apart,
                resumeJoin, preparation, preparationPosition);
    }

    /** Marks a diagnostic boundary without changing the PCM, deadline or continuity. */
    SoundPiece atResumeJoin() {
        return new SoundPiece(position, frames, samples, senderTimeNs, deliveredNs, held, apart,
                true, preparation, preparationPosition);
    }

    SoundPiece prepared(MusicJoinPreparation plan, long originalPosition) {
        return new SoundPiece(position, frames, samples, senderTimeNs, deliveredNs, held, apart,
                resumeJoin, plan, originalPosition);
    }

    /** The same sound, which does not go on from what comes before it. */
    SoundPiece setApart() {
        return new SoundPiece(position, frames, samples, senderTimeNs, deliveredNs, held, true,
                resumeJoin, preparation, preparationPosition);
    }
}
