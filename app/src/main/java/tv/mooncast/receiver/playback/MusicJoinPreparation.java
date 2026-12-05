package tv.mooncast.receiver.playback;

import java.util.List;
import java.util.IdentityHashMap;
import java.util.concurrent.locks.LockSupport;
import java.util.concurrent.locks.ReentrantLock;
import tv.mooncast.receiver.airplay.AudioFormat;

/**
 * Previews independently decodable packets without removing them from the playback queue.
 * Only the worker decodes, fits and scales. Playback commits the complete pair before the
 * ordered tail's first write, or keeps the original pair permanently, without waiting.
 */
final class MusicJoinPreparation {
    private static final MusicJoinWorker WORKER = new MusicJoinWorker();
    private final ReentrantLock previewLock = new ReentrantLock();
    MusicJoinPreparation nextRequest;
    private final AudioFormat format;
    private final AudioPlayer.Devices devices;
    private List<SoundPiece> pieces;
    private int tailFrames;
    private long newFrom;
    private long tailFrom;
    private final AudioPlayer.Arrival[] queued;
    private final AudioPlayer.Arrival[] batch;
    private int previewCount;
    private long revision;
    private volatile boolean finished;
    private record Outcome(MusicJoinGain.Result result, String report, int prefixFrames) {}
    private volatile Outcome outcome;
    private boolean decided;
    private String decisionReport;
    private MusicJoinGain.Result selected;
    private boolean applied;
    private boolean heldTailWritten;
    private int decisionPrefixFrames;
    private final MusicJoinTiming timing = new MusicJoinTiming();
    private String advanceFailure;
    private short[] held;
    private short[] fresh;
    private long heldFrom;
    private int freshFrames;
    private volatile int preparedFrames;
    private AudioDecoder decoder;
    private long seenRevision = -1;
    private long timeoutNs;
    private int heldFrames;
    private final IdentityHashMap<AudioPlayer.Arrival, Boolean> previewed = new IdentityHashMap<>();
    private long lastQueuedPosition = AudioPosition.NO_POSITION;
    private volatile long completedPasses;

    /** Called by AudioPlayer's constructor, before its audio thread is started. */
    static void startWorker() { /* Calling this initializes the shared worker on the caller. */ }

    MusicJoinPreparation(AudioFormat format, AudioPlayer.Devices devices) {
        this.format = format;
        this.devices = devices;
        int capacity = new AudioQueue<AudioPlayer.Arrival>(format).capacity();
        queued = new AudioPlayer.Arrival[capacity];
        batch = new AudioPlayer.Arrival[capacity];
    }

    MusicJoinPreparation(AudioFormat format, AudioPlayer.Devices devices,
            List<SoundPiece> pieces, int tailFrames, boolean acceptedPause) {
        this(format, devices);
        begin(pieces, tailFrames, acceptedPause);
    }

    void begin(List<SoundPiece> pieces, int tailFrames, boolean acceptedPause) {
        begin(pieces, tailFrames, acceptedPause, false);
    }

    void begin(List<SoundPiece> pieces, int tailFrames, boolean acceptedPause, boolean attach) {
        begin(pieces, tailFrames, acceptedPause, attach, "not observed");
    }

    void begin(List<SoundPiece> pieces, int tailFrames, boolean acceptedPause, boolean attach,
            String advanceFailure) {
        this.pieces = pieces;
        this.tailFrames = tailFrames;
        this.advanceFailure = acceptedPause && tailFrames < 0 ? advanceFailure : null;
        long join = AudioPosition.NO_POSITION;
        for (SoundPiece piece : pieces) if (!piece.held) { join = piece.position; break; }
        newFrom = join;
        tailFrom = join - Math.max(0, tailFrames);
        if (attach) mark(pieces);
        if (!acceptedPause) finish("gain correction none (no accepted television PAUSE)");
        else if (tailFrames < 0 && advanceFailure != null) finish("gain correction none (advance unavailable)");
        else if (tailFrames < format.sampleRate * 150L / 1000
                || tailFrames > format.sampleRate * 400L / 1000) {
            finish("gain correction none (ordered tail outside 150..400 ms)");
        } else if (join == AudioPosition.NO_POSITION) {
            finish("gain correction none (no new music)");
        } else {
            timing.requested = true;
            timeoutNs = System.nanoTime() + 3_000_000_000L;
            WORKER.submit(this);
        }
    }

    /** Caller holds the queue lock; both arrays already exist before any tail is written. */
    void preview(AudioQueue<AudioPlayer.Arrival> queue) {
        if (finished || !previewLock.tryLock()) return;
        try {
            if (finished) return;
            previewCount = queue.copyInto(queued);
            revision++;
        } finally { previewLock.unlock(); }
    }

    /** Called before a write. Returns only published, immutable PCM, never waits. */
    short[] copy(short[] original, int offset, int count, long position, short[] scratch) {
        if (position == AudioPosition.NO_POSITION) return null;
        long end = position + count / format.channels;
        if (!decided && end > tailFrom) {
            // One volatile publication owns both PCM arrays and their description. A late
            // worker cannot alter the writer's irrevocable decision or its diagnostic.
            timing.firstTailWriteNs = System.nanoTime();
            Outcome completed = outcome;
            timing.missedDeadline = completed == null;
            MusicJoinGain.Result ready = completed == null ? null : completed.result;
            decisionPrefixFrames = completed == null ? preparedFrames : completed.prefixFrames;
            selected = ready;
            applied = ready != null && ready.applied;
            decisionReport = completed != null ? completed.report
                    : decisionPrefixFrames < format.sampleRate * 400L / 1000
                            ? "gain correction none (new prefix incomplete before first held-tail write)"
                            : "gain correction none (estimate not ready before first held-tail write)";
            decided = true;
            finished = true;
        }
        if (!applied || end <= heldFrom || position >= newFrom + freshFrames) return null;
        System.arraycopy(original, offset, scratch, 0, count);
        copyRange(selected.heldPcm, heldFrom, position, count, scratch);
        copyRange(selected.freshPcm, newFrom, position, count, scratch);
        return scratch;
    }

    private void copyRange(short[] corrected, long from, long position, int count, short[] into) {
        long start = Math.max(from, position);
        long end = Math.min(from + corrected.length / format.channels,
                position + count / format.channels);
        if (end <= start) return;
        System.arraycopy(corrected, (int) (start - from) * format.channels,
                into, (int) (start - position) * format.channels,
                (int) (end - start) * format.channels);
    }

    void mark(List<SoundPiece> released) {
        for (int i = 0; i < released.size(); i++) {
            SoundPiece piece = released.get(i);
            if (piece.end() > tailFrom) released.set(i, piece.prepared(this, piece.position));
        }
    }

    String summary() {
        if (decided) return decisionReport;
        Outcome completed = outcome;
        if (completed == null) return "gain correction none (preparation pending)";
        return completed.result != null && completed.result.applied
                ? "gain correction none (held tail not reached)" : completed.report;
    }

    /** The audio writer copies numbers and immutable fit ownership; it never formats them. */
    void detailsInto(MusicJoinDetails into) {
        Outcome completed = outcome;
        into.description = summary();
        into.result = selected != null ? selected : completed == null ? null : completed.result;
        into.applied = decided && applied;
        into.rate = format.sampleRate;
        into.tailFrames = tailFrames;
        into.prefixFrames = decided ? decisionPrefixFrames
                : completed == null ? preparedFrames : completed.prefixFrames;
        into.timing = timing;
        into.advanceFailure = advanceFailure;
    }

    /** Stop previewing a pair whose PCM will be retained by another pause. */
    void stopPreview() { finished = true; }

    void cancel() {
        if (!heldTailWritten) withdraw();
        else finished = true;
    }

    /** A selected pair only becomes retained playback after the output accepts its tail. */
    void written(long position, int frames) {
        if (frames > 0 && position < newFrom && position + frames > tailFrom) heldTailWritten = true;
    }

    /** A removed held side must never leave its new-side correction attached. */
    void withdraw() {
        if (!decided) decisionPrefixFrames = preparedFrames;
        applied = false;
        selected = null;
        decisionReport = "gain correction none (held music withdrawn)";
        decided = true;
        finished = true;
    }

    boolean past(long position) { return position >= newFrom + format.sampleRate * 400L / 1000; }

    private void finish(String reason) {
        if (finished) return;
        timing.stopped = true;
        outcome = new Outcome(null, reason, preparedFrames);
        finished = true;
    }

    void workerFailed() { finish("gain correction none (preview worker failed)"); }

    void prepare() {
        try {
            if (finished) return;
            if (held == null && !initialize()) return;
            if (freshFrames < fresh.length / format.channels) {
                int count = 0;
                previewLock.lock();
                try {
                    if (revision != seenRevision) {
                        seenRevision = revision;
                        count = previewCount;
                        System.arraycopy(queued, 0, batch, 0, count);
                    }
                } finally { previewLock.unlock(); }
                for (int i = 0; i < count && !finished
                        && freshFrames < fresh.length / format.channels; i++) {
                    AudioPlayer.Arrival one = batch[i];
                    if (previewed.put(one, Boolean.TRUE) != null) continue;
                    if (lastQueuedPosition != AudioPosition.NO_POSITION
                            && one.frame.samplePosition < lastQueuedPosition) {
                        finish("gain correction none (new prefix jumps back)"); return;
                    }
                    if (one.frame.samplePosition < newFrom + freshFrames) continue;
                    lastQueuedPosition = one.frame.samplePosition;
                    if (one.frame.payload == null) {
                        finish("gain correction none (new prefix packet missing)"); return;
                    }
                    decoder.decode(one.frame.payload, one.frame.samplePosition,
                            (tag, samples) -> append(tag, samples));
                }
            }
            // A complete prefix may finish its fit for the diagnostic after playback has
            // irrevocably kept the original pair. An incomplete one reports a lower bound.
            if (finished && (!timing.missedDeadline
                    || freshFrames < fresh.length / format.channels)) return;
            if (freshFrames < fresh.length / format.channels) {
                if (System.nanoTime() >= timeoutNs) {
                    finish("gain correction none (new prefix unavailable)");
                } else {
                    // An incomplete prefix must not block another pause's complete pair.
                    // Rescheduling and its allocation happen on this worker, not in preview().
                    WORKER.retry(this);
                }
                return;
            }
            timing.startedNs = System.nanoTime();
            MusicJoinGain.Result fit = MusicJoinGain.estimate(held, heldFrames, fresh,
                    freshFrames, format.channels, format.sampleRate, tailFrames, true);
            timing.readyNs = System.nanoTime();
            String summary = fit.applied ? "gain correction applied"
                    : "gain correction none (" + fit.reason + ")";
            if (finished) return;
            outcome = new Outcome(fit, summary, preparedFrames);
            finished = true;
        } catch (UnsupportedAudioException | AudioDecoderException | RuntimeException failure) {
            finish("gain correction none (preview decode or estimate failed)");
        } finally {
            completedPasses++;
            if (finished && decoder != null) {
                AudioDecoder used = decoder;
                decoder = null;
                used.release();
            }
        }
    }

    private boolean initialize() throws UnsupportedAudioException, AudioDecoderException {
        for (SoundPiece piece : pieces) if (piece.held) heldFrames += piece.frames;
        heldFrames = Math.min(heldFrames, format.sampleRate * 800 / 1000);
        heldFrom = newFrom - heldFrames;
        held = new short[heldFrames * format.channels];
        fresh = new short[format.sampleRate * 400 / 1000 * format.channels];
        for (SoundPiece piece : pieces) {
            if (piece.end() <= heldFrom || piece.position >= newFrom + fresh.length / format.channels) continue;
            if (piece.lost()) { finish("gain correction none (missing PCM around join)"); return false; }
            if (piece.held) {
                long from = Math.max(heldFrom, piece.position);
                long to = Math.min(newFrom, piece.end());
                if (to > from) System.arraycopy(piece.samples,
                        (int) (from - piece.position) * format.channels, held,
                        (int) (from - heldFrom) * format.channels,
                        (int) (to - from) * format.channels);
            } else if (!append(piece.position, piece.samples)) return false;
        }
        if (freshFrames > 0) lastQueuedPosition = newFrom + freshFrames;
        if (!finished) decoder = devices.decoder(format);
        return !finished;
    }

    private boolean append(long position, short[] samples) {
        if (freshFrames == fresh.length / format.channels) return true;
        if (position != newFrom + freshFrames) {
            finish("gain correction none (new prefix is discontinuous)"); return false;
        }
        int count = Math.min(samples.length, fresh.length - freshFrames * format.channels);
        System.arraycopy(samples, 0, fresh, freshFrames * format.channels, count);
        freshFrames += count / format.channels;
        preparedFrames = freshFrames;
        return true;
    }

    /** Tests may wait for the worker; the audio writer never calls this. */
    void awaitForTest() throws InterruptedException {
        long until = System.nanoTime() + 5_000_000_000L;
        while (!finished && System.nanoTime() < until) {
            if (Thread.interrupted()) throw new InterruptedException();
            LockSupport.parkNanos(1_000_000L);
        }
        if (!finished) throw new AssertionError("Preparation did not finish");
    }
}
