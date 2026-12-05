package tv.mooncast.receiver.playback;

import java.util.Locale;

/**
 * Bounded PCM evidence of repetition across a join, with no effect on the sound.
 * The first 40 ms after the join are compared with candidates in the preceding 400 ms.
 * A negative lag is the candidate's position relative to the join: -80 ms means that
 * the new prefix resembles sound written 80 ms before it. A low score cannot establish
 * continuity, nor identify music that the sender never transmitted.
 */
final class MusicJoinCorrelation {
    private static final int SEARCH_MS = 400;
    private static final int PROBE_MS = 40;
    private final int rate;
    private final int channels;
    private final int probeFrames;
    private final short[] tail;
    private final short[] head;
    private int tailNext;
    private int tailCount;
    private int headCount;
    private short[] before;

    MusicJoinCorrelation(int rate, int channels) {
        this.rate = rate;
        this.channels = channels;
        probeFrames = Math.max(1, rate * PROBE_MS / 1000);
        tail = new short[Math.max(1, rate * SEARCH_MS / 1000) * channels];
        head = new short[probeFrames * channels];
    }

    void held(short[] pcm, int offset, int count) {
        int capacity = tail.length / channels;
        for (int frame = 0; frame < count / channels; frame++) {
            System.arraycopy(pcm, offset + frame * channels, tail, tailNext * channels, channels);
            tailNext = (tailNext + 1) % capacity;
            tailCount = Math.min(capacity, tailCount + 1);
        }
    }

    void joined() {
        before = orderedTail();
    }

    /** An inner join owns a copy; subsequent held writes cannot change its evidence. */
    MusicJoinCorrelation snapshot() {
        MusicJoinCorrelation copy = new MusicJoinCorrelation(rate, channels);
        copy.before = orderedTail();
        return copy;
    }

    void after(short[] pcm, int offset, int count) {
        int frames = Math.min(count / channels, probeFrames - headCount);
        System.arraycopy(pcm, offset, head, headCount * channels, frames * channels);
        headCount += frames;
    }

    String summary() {
        if (before == null || before.length < head.length || headCount < probeFrames) {
            return "PCM correlation unavailable (requires 40 ms on each side)";
        }
        PcmCorrelation.Match match = PcmCorrelation.compare(before, head, channels);
        if (Double.isNaN(match.score())) return "PCM correlation unavailable (no varying PCM)";
        return String.format(Locale.ROOT,
                "PCM correlation best lag %d frames (%.3f ms), score %.4f"
                        + " (40 ms probe, %.3f ms held, all PCM lags; greatest absolute score)",
                match.lagFrames(), match.lagFrames() * 1000.0 / rate, match.score(),
                before.length * 1000.0 / channels / rate);
    }

    private short[] orderedTail() {
        short[] ordered = new short[tailCount * channels];
        int capacity = tail.length / channels;
        int first = Math.floorMod(tailNext - tailCount, capacity);
        int firstFrames = Math.min(tailCount, capacity - first);
        System.arraycopy(tail, first * channels, ordered, 0, firstFrames * channels);
        System.arraycopy(tail, 0, ordered, firstFrames * channels,
                (tailCount - firstFrames) * channels);
        return ordered;
    }
}
