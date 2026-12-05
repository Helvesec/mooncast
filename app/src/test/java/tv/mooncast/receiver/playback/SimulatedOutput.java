package tv.mooncast.receiver.playback;

import java.util.ArrayList;
import java.util.List;

/**
 * An output of 44.1 kHz stereo on a clock of its own, which a write that finds no room moves
 * on: it holds a tenth of a second, plays what it took, and what it took is heard a fixed
 * latency later, emptied since or not, as a track of the platform does.
 */
final class SimulatedOutput implements PcmOutput {
    static final int RATE = 44_100;
    static final long MS = 1_000_000L;

    /** The clock of the test; nothing moves it but the test and the writes that wait. */
    static final class Clock {
        long now = 5_000_000 * MS;
        /** What happens meanwhile, on the threads of the network. */
        Runnable meanwhile = () -> {};

        void pass(long ns) {
            now += ns;
            meanwhile.run();
        }
    }

    /** A stereo sample as it was heard. */
    static final class Heard {
        final long atNs;
        final short left;
        final short right;

        Heard(long atNs, short left, short right) {
            this.atNs = atNs;
            this.left = left;
            this.right = right;
        }

        boolean silent() { return left == 0 && right == 0; }

        /** The place in the music made by {@link #music}, or -1 for anything else. */
        long place() {
            boolean music = left >= 1000 && left < 21_000 && right >= 100;
            return music ? (right - 100) * 20_000L + left - 1000 : -1;
        }
    }

    final Clock clock;
    /** Everything heard that was not silence, in order. */
    final List<Heard> heard = new ArrayList<>();
    /** Optional complete presentation trace, including source zero crossings and priming. */
    List<Heard> presented;
    private final ArrayList<short[]> buffer = new ArrayList<>();
    long capacityFrames = RATE / 10;
    long latencyNs = 80 * MS;
    /** How long it takes to begin after it was empty from a discard. */
    long wakeNs;
    /** It tells what it presents only from this instant on. */
    long reportsFromNs;
    /** It presents later than it lets know until it reports. */
    private long atNs;
    private double carried;
    private long taken;
    private long consumedBase;
    private long startsAtNs = Long.MIN_VALUE;
    private double speed = 1;
    private long waitedNs;
    private int underruns;
    int discards;
    int silentFramesWritten;
    boolean released;
    float gain = 1f;
    boolean refusesSpeed;
    int refusedSpeeds;

    SimulatedOutput(Clock clock) {
        this.clock = clock;
        atNs = clock.now;
    }

    /** The sample of the music at {@code place}: never silent, and no two alike nearby. */
    static short left(long place) { return (short) (1000 + place % 20_000); }

    static short right(long place) { return (short) (100 + place / 20_000); }

    /** A frame of PCM as it travels, of {@code frames} samples of the music from a place on. */
    static byte[] music(long place, int frames) {
        byte[] bytes = new byte[frames * 4];
        for (int i = 0; i < frames; i++) sample(bytes, i, left(place + i), right(place + i));
        return bytes;
    }

    static void sample(byte[] bytes, int at, short left, short right) {
        bytes[at * 4] = (byte) (left >> 8);
        bytes[at * 4 + 1] = (byte) left;
        bytes[at * 4 + 2] = (byte) (right >> 8);
        bytes[at * 4 + 3] = (byte) right;
    }

    void advance() {
        long now = clock.now;
        if (now <= atNs) return;
        long from = startsAtNs == Long.MIN_VALUE ? now : Math.max(atNs, Math.min(now, startsAtNs));
        double frames = (now - from) * RATE * speed / 1e9 + carried;
        long want = (long) Math.floor(frames + 1e-9);
        carried = frames - want;
        for (long i = 0; i < want; i++) {
            if (taken >= buffer.size()) {
                if (startsAtNs != Long.MIN_VALUE && taken > 0) underruns++;
                startsAtNs = Long.MIN_VALUE;
                carried = 0;
                break;
            }
            short[] sample = buffer.get((int) taken++);
            long at = from + Math.round(i * 1e9 / (RATE * speed)) + latencyNs;
            boolean audible = sample[0] != 0 || sample[1] != 0;
            if (audible || presented != null) {
                Heard value = new Heard(at, sample[0], sample[1]);
                if (audible) heard.add(value);
                if (presented != null) presented.add(value);
            }
        }
        atNs = now;
    }

    @Override public int write(short[] samples, int offset, int count) {
        advance();
        waitedNs = 0;
        while (buffer.size() - taken >= capacityFrames && waitedNs < 20 * MS) {
            clock.pass(2 * MS);
            waitedNs += 2 * MS;
            advance();
        }
        int frames = (int) Math.min(count / 2, capacityFrames - (buffer.size() - taken));
        for (int i = 0; i < frames; i++) {
            buffer.add(new short[] {samples[offset + 2 * i], samples[offset + 2 * i + 1]});
            if (samples[offset + 2 * i] == 0 && samples[offset + 2 * i + 1] == 0) {
                silentFramesWritten++;
            }
        }
        if (frames > 0 && startsAtNs == Long.MIN_VALUE) {
            startsAtNs = clock.now + (taken == 0 ? wakeNs : 0);
        }
        return frames * 2;
    }

    @Override public long writeWaitNs() { return waitedNs; }
    @Override public void reopen() { throw new AssertionError("unexpected reopen"); }

    @Override public long consumedFrames() {
        advance();
        return taken;
    }

    @Override public boolean presentation(Presentation into) {
        advance();
        long presented = taken - latencyNs * RATE / 1_000_000_000L;
        if (clock.now < reportsFromNs || presented <= 0 || taken >= buffer.size()) return false;
        into.frame = presented;
        into.nanoTime = clock.now;
        return true;
    }

    @Override public boolean setSpeed(double factor) {
        advance();
        if (refusesSpeed && factor != 1) {
            refusedSpeeds++;
            return false;
        }
        speed = factor;
        return true;
    }

    @Override public void setGain(float value) { gain = value; }

    @Override public void discard() {
        advance();
        buffer.clear();
        taken = 0;
        carried = 0;
        startsAtNs = Long.MIN_VALUE;
        discards++;
    }

    @Override public int underruns() { return underruns; }
    @Override public void release() { released = true; }
}
