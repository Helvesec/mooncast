package tv.mooncast.receiver.playback;

import java.util.ArrayDeque;
import tv.mooncast.receiver.airplay.AudioFormat;

/**
 * The frames of an audio stream between the network, which hands them over as they come, and
 * the player, which writes each when its turn comes. A sender may be far ahead: a Mac that
 * plays its music sends its sound 1.7 s before it is due, in bursts, and up to a second of it
 * at once when it starts. The queue therefore holds a few seconds of sound, whatever the
 * length of a frame. Adding never waits; should the queue be full all the same, the oldest
 * frame goes, and the player sees the hole as a jump in the stream.
 *
 * <p>Not synchronised: {@link AudioPlayer} guards it with its own lock.
 */
final class AudioQueue<T> {
    /** How much sound the queue holds. */
    static final long HELD_NS = 4_000_000_000L;

    private final ArrayDeque<T> frames = new ArrayDeque<>();
    private final int capacity;
    private long dropped;

    AudioQueue(AudioFormat format) {
        long samples = HELD_NS / 1_000_000_000L * format.sampleRate;
        capacity = (int) Math.max(1, (samples + format.samplesPerFrame - 1)
                / Math.max(1, format.samplesPerFrame));
    }

    /** How many frames fit. */
    int capacity() { return capacity; }

    /** Adds a frame; returns false when the oldest one had to go to make room. */
    boolean add(T frame) {
        boolean room = frames.size() < capacity;
        if (!room) {
            frames.poll();
            dropped++;
        }
        frames.add(frame);
        return room;
    }

    /** The oldest frame, or null. */
    T poll() { return frames.poll(); }

    boolean isEmpty() { return frames.isEmpty(); }

    int size() { return frames.size(); }

    /** A reusable preview; ownership of the queued packets never changes. */
    int copyInto(T[] into) {
        if (into.length < capacity) throw new IllegalArgumentException("Preview capacity");
        frames.toArray(into);
        return frames.size();
    }

    void clear() { frames.clear(); }

    /** Frames that went unplayed because the queue was full, since it was created. */
    long dropped() { return dropped; }
}
