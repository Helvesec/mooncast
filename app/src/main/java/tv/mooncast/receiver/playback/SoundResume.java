package tv.mooncast.receiver.playback;

import java.util.ArrayDeque;
import java.util.List;
import java.util.function.LongSupplier;
import tv.mooncast.receiver.airplay.AudioFormat;
import tv.mooncast.receiver.airplay.AudioFrame;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderClock;

/**
 * The pauses of one audio stream, for its {@link AudioPlayer}: the music cut at a pause goes
 * to {@link HeldSound}, what comes next is kept from being played until {@link ResumeGate} says
 * whether the two go together, and both then play, each at its own place and instant.
 *
 * <p>Whatever is in doubt ends as if nothing had been held: what came since "playing" plays
 * when it is due, and the rest is dropped. Nothing is lost by waiting for the answer, since
 * the new music is due as long after it comes as its sender is ahead.
 *
 * <p>Used from the thread of {@link AudioPlayer}, but for what says otherwise.
 */
final class SoundResume {
    /** Less than this is not worth holding: it is dropped, as it always was. */
    static final long LEAST_MS = 500;
    /**
     * The new music is not kept waiting any closer to when it is due. A frame behind one that
     * was lost is handed over 250 ms before that, and still finds its way.
     */
    static final long LAST_CALL_NS = 200_000_000L;
    /** A pause longer than this ends what was begun before it. */
    static final long KEPT_NS = 30L * 60 * 1_000_000_000L;
    /**
     * Music held while sound of something else plays waits this long for its stream to
     * close: Spotify says "playing" at once after "paused", and closes its stream 2 s later.
     */
    static final long DORMANT_NS = 3_000_000_000L;

    /** The music held when a stream closed, for the next one if it goes on with it. */
    static final class HeldOver {
        final HeldSound held;
        final AudioFormat format;
        final SenderClock clock;
        final long sinceNs;
        long latencyNs;

        HeldOver(HeldSound held, AudioFormat format, SenderClock clock, long sinceNs) {
            this.held = held;
            this.format = format;
            this.clock = clock;
            this.sinceNs = sinceNs;
        }

        /** Whether a stream of that format, of that session, may go on with it. */
        boolean fits(AudioFormat other, SenderClock of) {
            return clock == of && format.codec == other.codec
                    && format.sampleRate == other.sampleRate
                    && format.channels == other.channels
                    && format.samplesPerFrame == other.samplesPerFrame;
        }
    }

    private final AudioFormat format;
    private final SenderClock clock;
    private final PlaybackDelay delay;
    private final ResumeGate gate;
    private final ReceiverLog log;
    private final AudioPlayer.Devices devices;
    private final LongSupplier nanoTime;
    private final ArrayDeque<SoundPiece> ready = new ArrayDeque<>();
    private volatile long readyFrames;
    /** Of {@link #ready}, how many pieces were held. */
    private int heldPieces;
    private long heldUntilPosition;
    private HeldSound held;
    /** Held music that sound of something else came after, while its stream may close. */
    private HeldSound dormant;
    private long dormantSinceNs;
    private AudioDecoder decoder;
    private volatile boolean holding;
    private boolean replayed;
    private long heldSinceNs;
    private long measuredLatencyNs;
    private MusicJoinPreparation preparation;

    SoundResume(AudioFormat format, SenderClock clock, PlaybackDelay delay, ResumeGate gate,
            ReceiverLog log, AudioPlayer.Devices devices) {
        this.format = format;
        this.clock = clock;
        this.delay = delay;
        this.gate = gate;
        this.log = log;
        this.devices = devices;
        nanoTime = devices.nanoTime();
    }

    /** Whether a pause with that many frames waiting is to be held; from any thread. */
    boolean mayHold(int framesWaiting) {
        if (!HeldSound.holds(format) || !clock.known()) return false;
        if (holding) return true;
        long samples = (long) framesWaiting * format.samplesPerFrame + readyFrames;
        return samples * 1000 / format.sampleRate >= LEAST_MS && gate.mayHold();
    }

    /** The music is held: what comes goes to {@link #take}, and nothing is played. */
    boolean holding() { return holding; }

    /** Prime an empty output only when doing so cannot delay the earliest held start. */
    boolean mayPrimeOutput() {
        if (!holding || held == null || !held.aheadCame() || !clock.known()) return false;
        long due = held.newDueNs();
        if (due == Long.MIN_VALUE) return false;
        long starts = clock.toLocalNanoTime(due) + delay.currentNs()
                - held.heldMillis() * 1_000_000L;
        return starts - nanoTime.getAsLong() >= LAST_CALL_NS;
    }

    /** There is sound to play before what waits: see {@link #next}. */
    boolean replaying() { return !ready.isEmpty(); }

    /** What an order let play while the sender still says "paused" is to be held again. */
    boolean lapsed(boolean paused) {
        return paused && replayed && !gate.opening() && !gate.contrary();
    }

    /** The sender paused; {@code waiting} came and was not played. */
    void paused(AudioPlayback playback, List<AudioPlayer.Arrival> waiting, boolean again,
            boolean crossedPlay)
            throws UnsupportedAudioException, AudioDecoderException {
        if (holding) {
            // They came while the sender said "playing".
            for (AudioPlayer.Arrival one : waiting) {
                if (decoder == null) held.streamOpened(decoder());
                held.take(one.frame, one.deliveredNs, true, true);
            }
            boolean came = held.aheadCame();
            held.pausedAgain(came && gate.together(held.heldEnd(), held.newFrom()));
            if (came) {
                held.nextOrderedPause(gate.pauseOrderNs(), clock, devices);
                gate.holds(held.heldFrom());
            }
            playback.discard();
            return;
        }
        if (again) gate.pausedAgain();
        measuredLatencyNs = playback.measuredLatencyNs();
        // Asked before the output is emptied, decoded after: the pause is heard at once.
        List<SoundPiece> cut = playback.unheard();
        playback.discard(true);
        cut.addAll(ready);
        clearReady(true);
        dormant = null;
        held = new HeldSound(format, decoder());
        for (AudioPlayer.Arrival one : waiting) cut.add(held.piece(one.frame, one.deliveredNs));
        playback.reserveHeldDiagnostic(cut);
        held.orderedPause(gate.pauseOrderNs(), clock, cut);
        held.prepareWith(devices);
        held.begin(cut, gate.holdFrom(), crossedPlay, gate.playOrderNs());
        gate.holds(cut.isEmpty() ? 0 : cut.get(0).position);
        heldSinceNs = devices.elapsedNs();
        holding = true;
        replayed = false;
    }

    void take(AudioPlayer.Arrival one, boolean paused)
            throws UnsupportedAudioException, AudioDecoderException {
        if (decoder == null) held.streamOpened(decoder());
        held.take(one.frame, one.deliveredNs, gate.resumed(), !paused);
    }

    /**
     * Looks whether the music held may play.
     *
     * @param playingSinceNs when the sender said "playing", unless {@code paused}
     * @return true when nothing is held any more and nothing of it plays
     */
    boolean look(AudioPlayback playback, boolean paused, long playingSinceNs) {
        String why = gate.refusal();
        if (why == null && held.overflowed()) why = "it goes on as if nothing were paused";
        if (why == null && !held.heldAtLeast(LEAST_MS)) why = "too little of it";
        if (why == null && devices.elapsedNs() - heldSinceNs > KEPT_NS) why = "too long ago";
        if (why == null && gate.resumed()) held.resumed();
        if (why == null && !paused && held.neverPaused()) why = "no silence";
        if (why != null) return giveUp(why, paused, playingSinceNs);
        if (!held.aheadCame()) return false;
        long due = held.newDueNs();
        if (due == Long.MIN_VALUE || !clock.known()) {
            return giveUp("no instant for the new music", paused, playingSinceNs);
        }
        if (held.overStreams() && !held.trimRepeatedEnd()) {
            long latest = clock.toLocalNanoTime(due) + delay.currentNs() - LAST_CALL_NS;
            long starts = clock.toLocalNanoTime(held.overlapStartsNs()) + delay.currentNs();
            // A prefix must have time to arrive at the stream's pace. The new head is still
            // released at least LAST_CALL_NS before its own deadline if that proof stalls.
            long until = Math.min(latest, Math.max(starts, held.overlapArrivesNs()));
            if (nanoTime.getAsLong() < until) return false;
            return giveUp("overlap not proved before the held music is due", paused,
                    playingSinceNs);
        }
        switch (gate.ask(held.heldEnd(), held.newFrom())) {
            case PLAY:
                release(due, playback);
                return false;
            case REFUSE:
                return giveUp(gate.refusal(), paused, playingSinceNs);
            default:
                long leftNs = clock.toLocalNanoTime(due) + delay.currentNs()
                        - nanoTime.getAsLong();
                if (leftNs >= LAST_CALL_NS) return false;
                // Sound of something else, while nothing says that the music is resumed.
                if (!gate.resumed()) held.dropAhead();
                else return sleep(playingSinceNs);
                return false;
        }
    }

    /** The next sound to play before what waits, or null. */
    SoundPiece next() {
        SoundPiece piece = ready.poll();
        if (piece == null) return null;
        readyFrames -= piece.frames;
        if (piece.held) heldPieces--;
        return piece;
    }

    /**
     * Follows what plays again: taken back when what the sender said since is contrary, and
     * over once all of it was played.
     *
     * @return true when nothing may be played any more
     */
    boolean watch(AudioPlayback playback, boolean paused) {
        if (!replayed) return false;
        playback.observePosition();
        AudioPosition.Snapshot heard = playback.position().snapshot();
        if (heldPieces == 0 && heard != null && heard.samplePosition >= heldUntilPosition) {
            // A late contradiction cannot withdraw music that was already heard. The output
            // now contains the new stream, which remains valid whatever the old track was.
            end();
            return false;
        }
        if (gate.contrary()) {
            log.info("Music held at the pause is taken back: " + gate.refusal());
            if (preparation != null) preparation.withdraw();
            playback.discard();
            ready.removeIf(piece -> piece.held);
            for (int i = ready.size(); i > 0; i--) {
                SoundPiece piece = ready.remove();
                ready.add(piece.preparation == preparation
                        ? piece.prepared(null, piece.position) : piece);
            }
            heldPieces = 0;
            readyFrames = 0;
            for (SoundPiece piece : ready) readyFrames += piece.frames;
            if (paused) clearReady();
            end();
            return paused;
        }
        if (heldPieces == 0 && !paused && !gate.awaitingNewPlace()) end();
        return false;
    }

    /**
     * Goes on with what the stream before held. New sound supplies its join and deadline;
     * an accepted play may authorize that join before the sender reports its place.
     */
    void holdOver(HeldOver over) {
        held = over.held;
        heldSinceNs = over.sinceNs;
        measuredLatencyNs = over.latencyNs;
        holding = true;
    }

    /** What is held when the stream closes, for the next one; null for nothing. */
    HeldOver heldOver() {
        HeldSound kept = holding ? held : dormant;
        if (kept == null || gate.refusal() != null || !holding
                && nanoTime.getAsLong() - dormantSinceNs > DORMANT_NS) {
            return null;
        }
        kept.streamClosed();
        HeldOver over = new HeldOver(kept, format, clock, heldSinceNs);
        over.latencyNs = measuredLatencyNs;
        return over;
    }

    void release() {
        if (preparation != null) preparation.cancel();
        if (decoder != null) decoder.release();
    }

    /** Queue remains untouched; its independently decodable prefix is previewed off-thread. */
    void preview(AudioQueue<AudioPlayer.Arrival> queue) {
        if (preparation != null) preparation.preview(queue);
    }

    /** The sender discarded what it had sent. */
    void flushed() {
        dormant = null;
        if (holding) log.info("Music held at the pause is not played again: flushed");
        clearReady();
        end();
    }

    private void release(long dueSenderNs, AudioPlayback playback) {
        long now = nanoTime.getAsLong();
        long silence = held.newFrom() - held.heldEnd();
        log.info("Music resumed: " + held.heldMillis() + " ms held play again, "
                + (held.overStreams() ? "on a new stream"
                        : "silence of " + silence * 1000 / format.sampleRate + " ms")
                + ", the new music came "
                + (now - held.newCameNs()) / 1_000_000L + " ms ago and is due in "
                + (clock.toLocalNanoTime(dueSenderNs) + delay.currentNs() - now) / 1_000_000L
                + " ms, " + gate.told() + ", " + held.tail()
                + ", sound after pause order " + held.soundAfterPauseMs(gate.pauseOrderNs())
                + " ms, " + gate.positionSummary() + ", underruns " + playback.underruns());
        List<SoundPiece> pieces = held.release();
        preparation = held.preparation();
        playback.observeJoin(preparation);
        for (SoundPiece piece : pieces) {
            ready.add(piece);
            readyFrames += piece.frames;
            if (piece.held) {
                heldPieces++;
                heldUntilPosition = piece.end();
            }
        }
        held = null;
        holding = false;
        replayed = true;
        gate.released();
    }

    /** Sound of something else came, and plays: the music held waits for the stream to close. */
    private boolean sleep(long playingSinceNs) {
        log.info("Music held at the pause waits for its stream to close: nothing told of the"
                + " track in time, " + held.tail());
        List<SoundPiece> since = held.giveUpAhead(playingSinceNs);
        for (SoundPiece piece : since) {
            ready.add(piece);
            readyFrames += piece.frames;
        }
        dormant = held;
        dormantSinceNs = nanoTime.getAsLong();
        held = null;
        holding = false;
        return true;
    }

    private AudioDecoder decoder() throws UnsupportedAudioException, AudioDecoderException {
        if (decoder == null) decoder = devices.decoder(format);
        return decoder;
    }

    private boolean giveUp(String why, boolean paused, long playingSinceNs) {
        log.info("Music held at the pause is not played again: " + why + ", " + held.tail());
        List<SoundPiece> since = held.giveUp(playingSinceNs);
        if (!paused) {
            for (SoundPiece piece : since) {
                ready.add(piece);
                readyFrames += piece.frames;
            }
        }
        end();
        return true;
    }

    private void clearReady() { clearReady(false); }

    private void clearReady(boolean retainingPrepared) {
        if (preparation != null) {
            if (retainingPrepared) preparation.stopPreview();
            else preparation.cancel();
        }
        ready.clear();
        readyFrames = 0;
        heldPieces = 0;
    }

    private void end() {
        held = null;
        holding = false;
        replayed = false;
        gate.over();
    }
}
