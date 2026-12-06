package tv.mooncast.receiver.playback;

import android.os.Process;
import android.os.SystemClock;
import java.util.ArrayList;
import java.util.List;
import java.util.function.LongSupplier;
import tv.mooncast.receiver.airplay.AudioFormat;
import tv.mooncast.receiver.airplay.AudioFrame;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderClock;

/**
 * Runs the playback of one audio stream on a thread of its own: frames are queued by the
 * network thread, which never waits, and played by {@link AudioPlayback} on the decoder and
 * the audio output of the device. What a pause cuts is kept by {@link SoundResume} when it is
 * worth it; otherwise it is dropped, and what comes until the sender says "playing" is
 * refused.
 */
final class AudioPlayer {
    private static final long IDLE_WAIT_MS = 10;
    private static final long CLOSE_WAIT_MS = 1_000;

    /** The decoder and output opened on the player's thread. */
    interface Devices {
        default AudioDecoder decoder(AudioFormat format)
                throws UnsupportedAudioException, AudioDecoderException {
            return AudioDecoders.create(format);
        }

        default PcmOutput output(AudioFormat format, ReceiverLog log)
                throws UnsupportedAudioException, AudioOutputException {
            return new AudioTrackOutput(format.sampleRate, format.channels, log);
        }

        /** The clock deadlines are compared with. */
        default LongSupplier nanoTime() { return System::nanoTime; }

        /** A clock that goes on while the device sleeps. */
        default long elapsedNs() { return SystemClock.elapsedRealtimeNanos(); }

        /** Starts the thread of a player. */
        default void start(AudioPlayer player, Thread thread) { thread.start(); }
    }

    /** A frame as it came from the network, with the instant it was handed over. */
    static final class Arrival {
        final AudioFrame frame;
        final long deliveredNs;

        Arrival(AudioFrame frame, long deliveredNs) {
            this.frame = frame;
            this.deliveredNs = deliveredNs;
        }
    }

    private final AudioFormat format;
    private final SenderClock clock;
    private final PlaybackDelay delay;
    private final PlaybackStats stats;
    private final ReceiverLog log;
    private final Thread thread;
    private final Devices devices;
    private final LongSupplier nanoTime;
    private final ResumeGate gate;
    private final SoundResume resume;

    private final Object queueLock = new Object();
    private final Object gainLock = new Object();
    private final AudioQueue<Arrival> queue;
    private boolean flushRequested;
    private volatile boolean paused;
    /** The pause just told is to be held. */
    private boolean pauseRequested;
    private boolean pauseCrossedPlay;
    /** Frames are taken though the sender says "paused". */
    private boolean accepting;
    /** When the sender last said "playing", or the stream opened. */
    private volatile long playingSinceNs;
    private volatile boolean closed;
    private float gain;
    private volatile AudioPosition position;
    private AudioDecoder decoder;
    private PcmOutput output;
    private SeekOutputGain seekGain;
    private SeekOutputGain.Input seekInput;
    private AudioPlayback playback;
    private SoundResume.HeldOver heldOver;
    /** A frame came: a FLUSH now discards what is held as well. */
    private boolean offered;
    private boolean flushKeepsHeld;

    AudioPlayer(AudioFormat format, SenderClock clock, PlaybackDelay delay, PlaybackStats stats,
            ReceiverLog log, float gain) {
        this(format, clock, delay, stats, log, gain, new Devices() {},
                new ResumeGate(System::nanoTime));
    }

    AudioPlayer(AudioFormat format, SenderClock clock, PlaybackDelay delay, PlaybackStats stats,
            ReceiverLog log, float gain, Devices devices, ResumeGate gate) {
        this(format, clock, delay, stats, log, gain, devices, gate, null);
    }

    /** @param over what the stream before held at its pause, to go on with; or null */
    AudioPlayer(AudioFormat format, SenderClock clock, PlaybackDelay delay, PlaybackStats stats,
            ReceiverLog log, float gain, Devices devices, ResumeGate gate,
            SoundResume.HeldOver over) {
        if (HeldSound.holds(format)) MusicJoinPreparation.startWorker();
        this.devices = devices;
        this.gate = gate;
        nanoTime = devices.nanoTime();
        playingSinceNs = nanoTime.getAsLong();
        resume = new SoundResume(format, clock, delay, gate, log, devices);
        heldOver = over;
        if (over != null) resume.holdOver(over);
        accepting = over != null;
        this.format = format;
        this.clock = clock;
        this.delay = delay;
        this.stats = stats;
        this.log = log;
        this.gain = gain;
        queue = new AudioQueue<>(format);
        thread = new Thread(this::run, "audio-player");
    }

    AudioPosition.Snapshot position() {
        AudioPosition current = position;
        return current == null || closed ? null : current.snapshot();
    }

    void seekGain(SeekOutputGain value) {
        seekGain = value;
        seekInput = value.input(format.sampleRate, format.samplesPerFrame);
    }

    void start() { devices.start(this, thread); }

    /** Queues a frame; called from the network thread and never waits. */
    void offer(AudioFrame frame) {
        long deliveredNs = nanoTime.getAsLong();
        gate.received(frame.samplePosition + format.samplesPerFrame);
        if (seekInput != null) seekInput.received(frame.samplePosition + format.samplesPerFrame, deliveredNs);
        synchronized (queueLock) {
            offered = true;
            if (closed || paused && !accepting) return;
            if (!queue.add(new Arrival(frame, deliveredNs))) {
                stats.audioDropped();
                // Every frame after the first is dropped for the same reason: told again only
                // as their count doubles.
                long dropped = queue.dropped();
                if (AudioIncidents.worthTelling(dropped, 1)) {
                    log.info("More than " + AudioQueue.HELD_NS / 1_000_000_000L + " s of audio "
                            + "wait to be played: the oldest frames are dropped"
                            + AudioIncidents.soFar(dropped, 1));
                }
            }
            queueLock.notify();
        }
    }

    /** The sender discarded what it had sent: nothing queued so far is played. */
    void flush() {
        synchronized (queueLock) {
            queue.clear();
            flushRequested = true;
            // The FLUSH a stream opens with does not undo what the stream before held.
            flushKeepsHeld = !offered && heldOver != null;
            pauseRequested = false;
            accepting = flushKeepsHeld && accepting;
            queueLock.notify();
        }
    }

    void setGain(float value) {
        synchronized (gainLock) {
            if (gain == value) return;
            gain = value;
            if (output != null) output.setGain(value);
        }
    }

    boolean paused() { return paused; }

    /**
     * Pausing discards ahead once; later frames are refused until playback resumes. A pause
     * that can be held keeps what it cuts and what comes, and nothing of it is heard either.
     */
    void setPaused(boolean value) {
        synchronized (queueLock) {
            if (closed || paused == value) return;
            paused = value;
            if (!value) {
                playingSinceNs = nanoTime.getAsLong();
            } else if (resume.mayHold(queue.size())) {
                pauseRequested = true;
                pauseCrossedPlay = gate.crossedPlay();
                accepting = true;
            } else {
                queue.clear();
                flushRequested = true;
                // Not the FLUSH a stream opens with: what is ready to play goes as well.
                flushKeepsHeld = false;
                accepting = false;
            }
            queueLock.notify();
        }
    }

    /** Stops the thread and waits, briefly, for the output to be released. */
    void close() {
        closed = true;
        thread.interrupt();
        try {
            thread.join(CLOSE_WAIT_MS);
        } catch (InterruptedException stopping) {
            Thread.currentThread().interrupt();
        }
    }

    private void run() {
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
        } catch (RuntimeException refused) {
            // The default priority will do.
        }
        try {
            while (!closed) turn(true);
        } catch (InterruptedException stopping) {
            // Closed while waiting for a frame.
        } catch (UnsupportedAudioException | AudioDecoderException | AudioOutputException
                | RuntimeException failure) {
            // The session goes on with its picture; only the sound is given up.
            if (!closed) log.warn("Audio is not played: " + failure.getMessage(), failure);
        } finally {
            closed = true;
            synchronized (queueLock) {
                queue.clear();
            }
            try {
                if (playback != null) playback.closeDiagnostic();
            } finally {
                try {
                    PcmOutput retired;
                    synchronized (gainLock) {
                        retired = output;
                        output = null;
                    }
                    if (retired != null) retired.release();
                } finally {
                    try {
                        if (decoder != null) decoder.release();
                    } finally {
                        resume.release();
                    }
                }
            }
        }
    }

    /** Opens the decoder and the output, on the thread that uses them. */
    private void open() throws UnsupportedAudioException, AudioDecoderException,
            AudioOutputException {
        decoder = devices.decoder(format);
        PcmOutput opened = devices.output(format, log);
        synchronized (gainLock) {
            output = opened;
            output.setGain(gain);
        }
        playback = new AudioPlayback(format, clock, delay, stats, log, decoder, output, nanoTime,
                this::interrupted);
        if (seekGain != null) playback.seekGain(seekGain);
        if (heldOver != null) {
            playback.rememberLatency(heldOver.latencyNs);
            playback.reserveHeldDiagnostic(List.of());
        }
        position = playback.position();
    }

    /** What the stream holds of a pause for the next one, once it closed; or null. */
    SoundResume.HeldOver heldOver() {
        return thread.isAlive() ? null : resume.heldOver();
    }

    /** One look at what came and what was asked for; waits a little when that is nothing. */
    void turn(boolean mayWait) throws InterruptedException, UnsupportedAudioException,
            AudioDecoderException, AudioOutputException {
        if (playback == null) open();
        Arrival next = null;
        List<Arrival> cut = null;
        boolean flush;
        boolean keep;
        boolean asked;
        boolean crossedPlay;
        boolean moreWaiting;
        synchronized (queueLock) {
            if (mayWait && !flushRequested && !pauseRequested && !resume.replaying()
                    && (queue.isEmpty() || paused && !accepting)) {
                queueLock.wait(IDLE_WAIT_MS);
            }
            flush = flushRequested;
            flushRequested = false;
            keep = flushKeepsHeld;
            asked = pauseRequested;
            crossedPlay = asked && pauseCrossedPlay;
            pauseRequested = false;
            if (asked || !flush && resume.lapsed(paused)) {
                cut = new ArrayList<>();
                for (Arrival one = queue.poll(); one != null; one = queue.poll()) cut.add(one);
            } else if (!flush && (!paused || accepting) && !resume.replaying()) {
                next = queue.poll();
            }
            moreWaiting = !queue.isEmpty();
            if (resume.replaying()) resume.preview(queue);
        }
        if (flush) {
            if (!keep) resume.flushed();
            playback.discard();
        }
        if (cut != null) resume.paused(playback, cut, !asked, crossedPlay);
        if (resume.holding()) {
            if (next != null) resume.take(next, paused);
            if (resume.look(playback, paused, playingSinceNs)) holdsNoMore();
            // Do not queue priming silence ahead of an imminent held start.
            if (resume.mayPrimeOutput()) playback.idle();
        } else {
            if (resume.watch(playback, paused)) holdsNoMore();
            SoundPiece piece = resume.next();
            if (piece != null) {
                playback.play(piece);
            } else if (next == null) {
                playback.idle();
            } else {
                playback.play(next.frame.payload, next.frame.samplePosition,
                        next.frame.senderTimeNs, next.deliveredNs, moreWaiting);
            }
        }
        playback.observePosition();
    }

    /** A pause goes on as one that is not held. */
    private void holdsNoMore() {
        synchronized (queueLock) {
            if (pauseRequested) return;
            accepting = false;
            if (paused) queue.clear();
        }
    }

    /** True when what is being written is no longer wanted. */
    private boolean interrupted() {
        if (closed) return true;
        synchronized (queueLock) {
            return flushRequested || pauseRequested || paused && !gate.opening()
                    || gate.contrary();
        }
    }
}
