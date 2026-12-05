package tv.mooncast.receiver.playback;

/**
 * Softens the joins of the sound written to one audio output. Where what is written does not
 * go on from what was written just before, the wave would jump from one value to another
 * between two samples, which is heard as a click: sound left out, silence written here or
 * sound after it, a jump of the stream, frames not played, a new start of the output. The
 * first {@link #RAMP_MS} ms written after such a join are bent instead, from the last value
 * written to the sound wanted, each channel on its own:
 * {@code written[i] = last + (wanted[i] - last) * (i + 1) / n}. After an output that played
 * silence of its own, emptied, replaced or run dry, the bend starts from zero, which is what
 * was heard, and not from the last value given to it.
 *
 * <p>Only values change: as many samples are written as without the bend, in the same
 * places, so that no deadline moves. Sound that goes on from what was written is written as
 * it is, to the bit.
 *
 * <p>Used from the thread of {@link AudioPlayer}; nothing here allocates after it is made.
 */
final class JoinRamp {
    /**
     * How long a join is bent over. A join of a 440 Hz tone at a quarter of full scale, from
     * one crest to the other, bent over n frames at 44.1 kHz, moves at most 16 000 / n more
     * between two samples than the tone itself, which moves up to 502; worked out at every
     * place of the tone, the largest move is 599 at 2 ms, 565 at 3 ms, 539 at 5 ms and 521 at
     * 10 ms. Every one of them is within the 600 the tests allow; 5 ms leaves room under it,
     * and longer, more of the sound is bent. In an emulator check with one ALAC frame
     * lost in 60, without the bend each lost frame was a
     * hole with sharp edges, its peak off the tone up to 0.997 of the tone; bent over 5 ms, at
     * most 0.054. An AAC decoder given frames that do not follow each other joins them by
     * itself over some 10 ms without a step, as measured with the AAC-ELD decoder of a Mac on
     * 19 November 2026: the bend then starts from a value close to the one it bends to, and
     * nothing longer is needed for it.
     */
    static final int RAMP_MS = 5;

    private final int channels;
    private final int rampFrames;
    /** The last value written, by channel. */
    private final short[] last;
    /** The value the bend under way starts from, by channel. */
    private final short[] start;
    private final short[] bent;
    /** Frames of the bend already written; {@link #rampFrames} when none is under way. */
    private int rampAt;

    /** @param rampFrames how many frames a join is bent over; 0 bends nothing */
    JoinRamp(int channels, int rampFrames) {
        if (channels <= 0 || rampFrames < 0) throw new IllegalArgumentException();
        this.channels = channels;
        this.rampFrames = rampFrames;
        last = new short[channels];
        start = new short[channels];
        bent = new short[rampFrames * channels];
        rampAt = rampFrames;
    }

    /** The frames of {@link #RAMP_MS} at that rate. */
    static int framesAt(int sampleRate) {
        return sampleRate * RAMP_MS / 1000;
    }

    /** What is written next does not go on from what was written: it is bent from it. */
    void join() {
        System.arraycopy(last, 0, start, 0, channels);
        rampAt = 0;
    }

    /**
     * The output played silence of its own since the last write, or holds nothing written
     * before: what is written next is bent from zero.
     */
    void fromSilence() {
        java.util.Arrays.fill(last, (short) 0);
        join();
    }

    /**
     * Bends what falls within a bend under way, at the start of what is about to be written,
     * into {@link #bent}; what follows it is written as it is.
     *
     * @param count the interleaved samples about to be written, whole frames
     * @return how many samples at the start of them were bent, all channels counted
     */
    int bend(short[] samples, int offset, int count) {
        int frames = count / channels;
        int bentFrames = Math.min(frames, rampFrames - rampAt);
        for (int i = 0; i < bentFrames; i++, rampAt++) {
            for (int c = 0; c < channels; c++) {
                int index = i * channels + c;
                int from = start[c];
                bent[index] = (short) (from + (samples[offset + index] - from) * (rampAt + 1)
                        / rampFrames);
            }
        }
        if (frames > 0) {
            int lastFrame = (frames - 1) * channels;
            for (int c = 0; c < channels; c++) {
                last[c] = frames <= bentFrames ? bent[lastFrame + c]
                        : samples[offset + lastFrame + c];
            }
        }
        return bentFrames * channels;
    }

    /** The bent samples of the last {@link #bend}. */
    short[] bent() {
        return bent;
    }
}
