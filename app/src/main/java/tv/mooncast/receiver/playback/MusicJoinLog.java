package tv.mooncast.receiver.playback;

import java.util.Arrays;
import java.util.function.IntSupplier;
import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * Copies accepted PCM after resume correction and join ramps, before the local seek gain
 * so a temporary cut does not hide the join's levels. Storage is reserved at the first held
 * pause; the writer only copies samples and records presentation counters. A separate
 * worker calculates levels and correlation after the observation has been published.
 */
final class MusicJoinLog {
    private static final long WINDOW_NS = 400_000_000L;
    /** The current outer join and one overlapping inner join; overload is reported. */
    private static final int SLOTS = 2;
    static final String TAIL_NOT_REACHED = "gain correction none (held tail not reached)";
    private final ReceiverLog log;
    private final int channels;
    private final int rate;
    private final IntSupplier underruns;
    private final short[] tail;
    private final boolean[] tailSilence;
    private final MusicJoinReport.Registration registration;
    private final Observation[] observations = new Observation[SLOTS];
    private int tailNext;
    private int tailCount;
    private Observation current;
    private final MusicJoinDetails correction = new MusicJoinDetails();
    private MusicJoinPreparation outerPreparation;
    private long submitted;
    private volatile long completed;
    private volatile boolean overflow;
    private volatile Throwable workerFailure;
    private boolean failureReported;

    MusicJoinLog(ReceiverLog log, int channels, int rate, IntSupplier underruns) {
        this.log = log;
        this.channels = channels;
        this.rate = rate;
        this.underruns = underruns;
        int binFrames = Math.max(1, rate / 50);
        tail = new short[40 * binFrames * channels];
        tailSilence = new boolean[40 * binFrames];
        for (int i = 0; i < observations.length; i++) {
            observations[i] = new Observation(this, tail.length, tailSilence.length, 20 * binFrames * channels);
        }
        registration = new MusicJoinReport.Registration(this);
        MusicJoinReport.register(registration);
    }

    /** The released resume owns the outer observation; carried plans own inner joins. */
    void observe(MusicJoinPreparation preparation) {
        outerPreparation = preparation;
        correction.reset();
    }

    /** Capture only this resume's numeric decision; formatting belongs to the consumer. */
    void correction(MusicJoinPreparation preparation) {
        if (preparation != null && preparation != outerPreparation) return;
        if (preparation == null) correction.reset();
        else preparation.detailsInto(correction);
        if (current != null && !current.joined) current.correction.copyFrom(correction);
    }

    boolean observes(boolean held) {
        if (held || current != null) return true;
        for (int i = 0; i < observations.length; i++) {
            if (observations[i].state == Observation.CAPTURING) return true;
        }
        return false;
    }

    void written(short[] pcm, int offset, int count, boolean held, boolean silence,
            long beginsNs) {
        written(pcm, offset, count, held, silence, beginsNs, false);
    }

    void written(short[] pcm, int offset, int count, boolean held, boolean silence,
            long beginsNs, boolean resumeJoin) {
        written(pcm, offset, count, held, silence, beginsNs, resumeJoin, null);
    }

    void written(short[] pcm, int offset, int count, boolean held, boolean silence,
            long beginsNs, boolean resumeJoin, MusicJoinPreparation preparation) {
        if (count == 0 || !observes(held)) return;
        if (held && current != null && current.joined) {
            publish(current, "next resume before observation ended");
            current = null;
        }
        if (held && current == null) {
            correction.reset();
            current = reserve();
            tailCount = tailNext = 0;
        }
        if (preparation != null) correction(preparation);
        if (held && resumeJoin && current != null && !current.joined && tailCount > 0) {
            Observation inner = reserve();
            if (inner != null) {
                if (preparation != null) preparation.detailsInto(inner.correction);
                joined(inner, beginsNs);
            }
        }
        if (!held && current != null && !current.joined) joined(current, beginsNs);
        for (int i = 0; i < observations.length; i++) {
            Observation observation = observations[i];
            if (observation.state == Observation.CAPTURING && observation.joined) {
                int copied = Math.min(count, observation.after.length - observation.afterCount);
                System.arraycopy(pcm, offset, observation.after, observation.afterCount, copied);
                observation.afterCount += copied;
                if (silence) observation.silenceFrames += copied / channels;
            }
        }
        if (held) appendTail(pcm, offset, count, silence);
    }

    void poll(long nowNs) {
        for (int i = 0; i < observations.length; i++) {
            Observation observation = observations[i];
            if (observation.state != Observation.CAPTURING || !observation.joined) continue;
            if (observation.atJoin < 0 && nowNs >= observation.joinNs) {
                observation.atJoin = underruns.getAsInt();
                observation.joinSampleDelayNs = nowNs - observation.joinNs;
            }
        }
        while (true) {
            Observation earliest = null;
            for (int i = 0; i < observations.length; i++) {
                Observation observation = observations[i];
                if (observation.state == Observation.CAPTURING && observation.joined
                        && nowNs >= observation.joinNs + WINDOW_NS
                        && (earliest == null || observation.joinNs < earliest.joinNs)) {
                    earliest = observation;
                }
            }
            if (earliest == null) return;
            earliest.afterJoin = underruns.getAsInt();
            earliest.afterSampleDelayNs = nowNs - earliest.joinNs - WINDOW_NS;
            publish(earliest, earliest.afterCount == earliest.after.length
                    ? "complete" : "new window incomplete");
            if (current == earliest) current = null;
        }
    }

    void discard(long nowNs) { finish(nowNs, "discarded before +400 ms", "discarded before join"); }
    void close(long nowNs) { finish(nowNs, "closed before +400 ms", "closed before join"); }

    private void finish(long nowNs, String joinedState, String heldState) {
        poll(nowNs);
        for (int i = 0; i < observations.length; i++) {
            Observation observation = observations[i];
            if (observation.state != Observation.CAPTURING) continue;
            if (!observation.joined) freezeTail(observation);
            publish(observation, observation.joined ? joinedState : heldState);
        }
        current = null;
        correction.reset();
        outerPreparation = null;
    }

    private Observation reserve() {
        for (int i = 0; i < observations.length; i++) {
            Observation observation = observations[i];
            if (observation.state != Observation.FREE) continue;
            observation.joined = false;
            observation.beforeCount = observation.afterCount = 0;
            observation.silenceFrames = 0;
            observation.atJoin = observation.afterJoin = -1;
            observation.joinSampleDelayNs = observation.afterSampleDelayNs = 0;
            observation.correction.copyFrom(correction);
            observation.state = Observation.CAPTURING;
            return observation;
        }
        // A stalled diagnostic worker must never stall or allocate on the audio thread.
        overflow = true;
        MusicJoinReport.wake();
        return null;
    }

    private void joined(Observation observation, long beginsNs) {
        freezeTail(observation);
        observation.joinNs = beginsNs;
        observation.joined = true;
    }

    private void freezeTail(Observation observation) {
        int first = Math.floorMod(tailNext - tailCount, tailSilence.length);
        int firstFrames = Math.min(tailCount, tailSilence.length - first);
        System.arraycopy(tail, first * channels, observation.before, 0, firstFrames * channels);
        System.arraycopy(tail, 0, observation.before, firstFrames * channels,
                (tailCount - firstFrames) * channels);
        observation.beforeCount = tailCount * channels;
        // Silence flags are copied too; their counting belongs to the worker.
        System.arraycopy(tailSilence, first, observation.beforeSilence, 0, firstFrames);
        System.arraycopy(tailSilence, 0, observation.beforeSilence, firstFrames,
                tailCount - firstFrames);
    }

    private void appendTail(short[] pcm, int offset, int count, boolean silence) {
        int frames = count / channels;
        if (frames > tailSilence.length) {
            offset += (frames - tailSilence.length) * channels;
            frames = tailSilence.length;
        }
        int first = Math.min(frames, tailSilence.length - tailNext);
        System.arraycopy(pcm, offset, tail, tailNext * channels, first * channels);
        System.arraycopy(pcm, offset + first * channels, tail, 0, (frames - first) * channels);
        Arrays.fill(tailSilence, tailNext, tailNext + first, silence);
        Arrays.fill(tailSilence, 0, frames - first, silence);
        tailNext = (tailNext + frames) % tailSilence.length;
        tailCount = Math.min(tailSilence.length, tailCount + frames);
    }

    private void publish(Observation observation, String state) {
        observation.reason = state;
        observation.sequence = ++submitted;
        registration.pending.set(observation);
        observation.state = Observation.READY;
        MusicJoinReport.wake();
    }

    /** Called only by the shared diagnostic worker. Publication owns each slot until FREE. */
    void reportReady() {
        while (true) {
            Observation next = null;
            for (int i = 0; i < observations.length; i++) {
                Observation candidate = observations[i];
                if (candidate.state == Observation.READY
                        && (next == null || candidate.sequence < next.sequence)) next = candidate;
            }
            if (next == null) break;
            long sequence = next.sequence;
            try {
                log.info(MusicJoinReport.format(next, channels, rate));
            } catch (RuntimeException | AssertionError failure) {
                failed(failure);
            } finally {
                next.state = Observation.REPORTED;
                completed = sequence;
            }
        }
        if (overflow) {
            overflow = false;
            try {
                log.info("Music join: diagnostic unavailable (observation capacity exhausted)");
            } catch (RuntimeException | AssertionError failure) {
                failed(failure);
            }
        }
        Observation pinned = registration.pending.get();
        if (pinned != null && pinned.state == Observation.REPORTED) {
            registration.pending.compareAndSet(pinned, null);
        }
        // Reuse only after unpinning: a producer cannot publish the same token during CAS.
        for (int i = 0; i < observations.length; i++) {
            if (observations[i].state == Observation.REPORTED) {
                observations[i].correction.reset();
                observations[i].state = Observation.FREE;
            }
        }
    }

    private void failed(Throwable failure) {
        workerFailure = failure;
        if (failureReported) return;
        failureReported = true;
        try {
            log.warn("Music join diagnostic failed", failure);
        } catch (RuntimeException | AssertionError ignored) {
            // Reporting a diagnostic failure must not stop this shared consumer.
        }
    }

    /** Test barrier only: production playback never waits for a diagnostic. */
    void awaitIdleForTest() {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (completed < submitted || overflow) {
            if (System.nanoTime() > deadline) throw new AssertionError("Diagnostic worker timed out");
            java.util.concurrent.locks.LockSupport.parkNanos(100_000L);
        }
        if (workerFailure != null) throw new AssertionError("Diagnostic worker failed", workerFailure);
    }

    boolean belongsTo(ReceiverLog owner) { return log == owner; }

    static void awaitAllForTest(ReceiverLog owner) { MusicJoinReport.awaitIdleForTest(owner); }

    static final class Observation {
        static final int FREE = 0, CAPTURING = 1, READY = 2, REPORTED = 3;
        final MusicJoinLog owner;
        final short[] before;
        final boolean[] beforeSilence;
        final short[] after;
        volatile int state;
        boolean joined;
        int beforeCount;
        int afterCount;
        long silenceFrames;
        long joinNs;
        int atJoin;
        int afterJoin;
        long joinSampleDelayNs;
        long afterSampleDelayNs;
        long sequence;
        String reason;
        final MusicJoinDetails correction = new MusicJoinDetails();

        Observation(MusicJoinLog owner, int heldSamples, int heldFrames, int newSamples) {
            this.owner = owner;
            before = new short[heldSamples];
            beforeSilence = new boolean[heldFrames];
            after = new short[newSamples];
        }
    }
}
