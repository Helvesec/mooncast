package tv.mooncast.receiver.playback;

import java.util.List;

/** Recognises an exact, lossless repetition of the reserve at the start of a new stream. */
final class HeldOverlap {
    static final int PROBE_MS = 10;

    private HeldOverlap() {}

    /** A possible suffix is not removable until all its samples have been compared. */
    record Match(int frames, boolean complete) {}

    static Match compare(List<SoundPiece> before, List<SoundPiece> after, int rate,
            int channels) {
        short[] held = samples(before, Integer.MAX_VALUE, channels);
        short[] probe = samples(after, held.length / channels, channels);
        int least = rate * PROBE_MS / 1000 * channels;
        if (probe.length < least) return new Match(0, true);
        // Prefer the shortest overlap when a periodic waveform gives several exact matches.
        for (int at = held.length - least; at >= 0; at -= channels) {
            int count = Math.min(held.length - at, probe.length);
            int i = 0;
            while (i < count && held[at + i] == probe[i]) i++;
            if (i == count) {
                // A prefix alone proves nothing about the part that has not arrived yet.
                return new Match((held.length - at) / channels,
                        probe.length >= held.length - at);
            }
        }
        return new Match(0, true);
    }

    private static short[] samples(List<SoundPiece> pieces, int limit, int channels) {
        int frames = 0;
        for (SoundPiece piece : pieces) {
            // A loss cannot prove an overlap across it.
            if (piece.lost()) return new short[0];
            frames += Math.min(piece.frames, limit - frames);
            if (frames == limit) break;
        }
        short[] samples = new short[frames * channels];
        int at = 0;
        for (SoundPiece piece : pieces) {
            int count = Math.min(piece.samples.length, samples.length - at);
            System.arraycopy(piece.samples, 0, samples, at, count);
            at += count;
            if (at == samples.length) break;
        }
        return samples;
    }
}
