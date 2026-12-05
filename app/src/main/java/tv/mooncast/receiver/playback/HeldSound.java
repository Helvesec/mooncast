package tv.mooncast.receiver.playback;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import tv.mooncast.receiver.airplay.AudioFormat;
import tv.mooncast.receiver.airplay.AudioFrame;
import tv.mooncast.receiver.airplay.SenderClock;

/**
 * The music a pause cut, held to be played again at the resume.
 *
 * <p>An iPhone sends its music 1.75 s before it is due and discards nothing at a pause: its
 * stream goes on through the pause as silence, and what was sent before is not sent again.
 * The music not heard yet at the pause is therefore due to the listener, right before the
 * music that follows the silence. The first sample of that music that is not silent carries
 * the exact instant it is due; the held music is timed to end there, and begins at once when
 * it is as long as the sender is ahead.
 *
 * <p>What says where the one ends and the other begins is the silence, counted in samples of
 * the stream, never in arrivals: {@link #PAUSE_MS} of it, or {@link #RESUMED_MS} once the
 * music is known to be resumed. So does a break between the place of a frame and the instant
 * it is due, for a sender that stops counting while it pauses. Whether the two go together is
 * not told here: see {@link ResumeGate}.
 *
 * <p>Used from the thread of {@link AudioPlayer}. Only for frames that stand alone, which a
 * decoder answers at once.
 */
final class HeldSound {
    /** Silence is a step of the 16-bit scale at most: dither, and nothing that is heard. */
    static final int SILENCE = 1;
    /** Shorter silences belong to the music; a pause as short as this is heard as one. */
    static final long PAUSE_MS = 300;
    /** The shortest pause measured between an answered order and the next was 0.33 s. */
    static final long RESUMED_MS = 100;
    /** Music that goes on this long after "playing" says that nothing was paused. */
    static final long NO_PAUSE_MS = 300;
    /** Two frames that follow each other are due one after the other within this. */
    static final long BREAK_NS = 100_000_000L;
    /** No more than the player keeps waiting; a sender is ahead by 1.75 s. */
    static final long MOST_MS = AudioQueue.HELD_NS / 1_000_000L;
    /** The join is looked at over this much on each side. */
    private static final int JOIN_MS = 10;

    private enum Phase {
        /** The music sent before the pause still comes. */
        TAIL,
        /** Silence. */
        GAP,
        /** The music after the silence comes, and waits for its turn. */
        AHEAD
    }

    private final AudioFormat format;
    private AudioDecoder decoder;
    private short[] decoded;
    /** The encoding of a silent frame, and its samples: those of a pause are all alike. */
    private byte[] silentPayload;
    private short[] silentSamples;

    private Phase phase = Phase.TAIL;
    private final ArrayDeque<SoundPiece> held = new ArrayDeque<>();
    private final ArrayDeque<SoundPiece> ahead = new ArrayDeque<>();
    private long heldFrames;
    private long aheadFrames;
    /** Where the last sound of the held music ends. */
    private long heldEnd = AudioPosition.NO_POSITION;
    /** Silence since then; a frame that was lost tells neither sound nor silence. */
    private long quietFrames;
    private long aheadQuietFrames;
    /** The first sound of the new music. */
    private long newFrom;
    /** A silence too short for a pause not known to be resumed: its two ends. */
    private boolean doubt;
    private long doubtEnd;
    private long doubtFrom;
    private long expected = AudioPosition.NO_POSITION;
    private long expectedDueNs;
    private long musicSincePlaying;
    private boolean overflowed;
    private boolean overStreams;
    private boolean overlapChecked;
    /** A suffix still being compared, or -1 before the first probe is long enough. */
    private int overlapFrames = -1;
    /** Frames with sound taken since the pause before a silence. */
    private int tailPieces;
    private boolean tailBegan;
    /** The quietest peak of the frames taken since the pause before a silence was found. */
    private int quietest = Integer.MAX_VALUE;
    private final OrderedPauseTail orderedPause;
    private MusicJoinPreparation preparation;

    HeldSound(AudioFormat format, AudioDecoder decoder) {
        this.format = format;
        this.decoder = decoder;
        orderedPause = new OrderedPauseTail(format.sampleRate);
    }

    void orderedPause(long pauseNs, SenderClock clock, List<SoundPiece> cut) {
        orderedPause.capture(pauseNs, clock, cut);
    }

    boolean acceptedPause() { return orderedPause.accepted(); }

    int orderedTailFrames() { return orderedPause.frames(held, heldEnd); }

    void prepareWith(AudioPlayer.Devices devices) {
        preparation = new MusicJoinPreparation(format, devices);
    }

    MusicJoinPreparation preparation() { return preparation; }

    void nextOrderedPause(long pauseNs, SenderClock clock, AudioPlayer.Devices devices) {
        orderedPause(pauseNs, clock, new ArrayList<>(held));
        prepareWith(devices);
    }

    /** Whether the frames of a format stand alone: only such sound is held. */
    static boolean holds(AudioFormat format) {
        return format.codec == AudioFormat.Codec.ALAC || format.codec == AudioFormat.Codec.PCM;
    }

    /**
     * Holds what was not heard of the music at the pause, oldest first.
     *
     * @param from nothing before this place is held
     */
    void begin(List<SoundPiece> unheard, long from) {
        begin(unheard, from, false);
    }

    /** A delayed pause answer can arrive after both its silence and the resumed sound. */
    void begin(List<SoundPiece> unheard, long from, boolean crossedPlay) {
        begin(unheard, from, crossedPlay, Long.MIN_VALUE);
    }

    /** A crossed accepted PLAY separates already received sound even without digital silence. */
    void begin(List<SoundPiece> unheard, long from, boolean crossedPlay, long playOrderNs) {
        for (SoundPiece piece : unheard) {
            if (piece.end() <= from || piece.lost() && piece.position < from) continue;
            SoundPiece kept = piece.position >= from ? piece
                    : piece.part((int) (from - piece.position), piece.frames, format.sampleRate);
            if (crossedPlay && playOrderNs != Long.MIN_VALUE
                    && kept.deliveredNs >= playOrderNs) {
                if (phase == Phase.TAIL) endHeld();
                if (phase == Phase.GAP) takeGap(kept);
                else takeAhead(kept, true);
            } else {
                fillUpTo(kept.position);
                if (crossedPlay) rememberGap(kept, firstSound(kept));
                hold(kept);
            }
            expect(kept);
        }
        // The last gap belongs to the recent pause; earlier gaps may be in the music.
        if (crossedPlay) resumed();
    }

    /** A frame that came before the pause, to be given to {@link #begin}. */
    SoundPiece piece(AudioFrame frame, long deliveredNs) {
        short[] samples = frame.payload == null ? null : decode(frame.payload);
        int frames = samples == null ? format.samplesPerFrame : samples.length / format.channels;
        return new SoundPiece(frame.samplePosition, frames, samples, frame.senderTimeNs,
                deliveredNs);
    }

    /**
     * Takes a frame that came since the pause.
     *
     * @param resumed the music is resumed as far as it is known: the sender says "playing",
     *        or took an order to play
     * @param playing the sender says "playing"
     */
    void take(AudioFrame frame, long deliveredNs, boolean resumed, boolean playing) {
        SoundPiece piece = piece(frame, deliveredNs);
        boolean apart = expected != AudioPosition.NO_POSITION && (piece.position != expected
                || piece.senderTimeNs != Long.MIN_VALUE && expectedDueNs != Long.MIN_VALUE
                        && Math.abs(piece.senderTimeNs - expectedDueNs) > BREAK_NS);
        expect(piece);
        if (apart && phase == Phase.AHEAD) dropAhead();
        else if (apart) endHeld();
        switch (phase) {
            case TAIL: takeTail(piece, resumed, playing); break;
            case GAP: takeGap(piece); break;
            default: takeAhead(piece, resumed);
        }
        if (millis(heldFrames + aheadFrames) > MOST_MS) overflowed = true;
    }

    /** The music is resumed: a silence too short to say so alone does now. */
    void resumed() {
        if (phase != Phase.TAIL) return;
        if (millis(quietFrames) >= RESUMED_MS) {
            endHeld();
        } else if (doubt) {
            splitAtDoubt();
        }
    }

    /** Whether the music after the silence began to come. */
    boolean aheadCame() { return phase == Phase.AHEAD; }

    /** Whether sound goes on as if nothing had been paused. */
    boolean neverPaused() { return millis(musicSincePlaying) > NO_PAUSE_MS; }

    /** More came than is ever held: nothing is played again. */
    boolean overflowed() { return overflowed; }

    long heldMillis() { return heldEnd == AudioPosition.NO_POSITION ? 0
            : millis(heldFrames - Math.max(0, end(held) - heldEnd)); }

    /** Removing a proven duplicate does not make the remaining unique music worthless. */
    boolean heldAtLeast(long leastMs) {
        return overlapChecked ? millis(heldFrames + overlapFrames) >= leastMs
                : heldMillis() >= leastMs;
    }

    /** Where the held music begins in the count of samples of its stream. */
    long heldFrom() { return held.isEmpty() ? 0 : held.peek().position; }

    /** Where the held music ends in the count of samples of its stream. */
    long heldEnd() { return heldEnd; }

    /** Where the new music begins, once {@link #aheadCame}. */
    long newFrom() { return newFrom; }

    /** When the new music is due on the sender's clock, or {@link Long#MIN_VALUE}. */
    long newDueNs() {
        SoundPiece first = ahead.peek();
        return first == null || first.senderTimeNs == Long.MIN_VALUE ? Long.MIN_VALUE
                : first.senderTimeNs + nanos(newFrom - first.position);
    }

    /** When the first sound of the new music was handed over. */
    long newCameNs() { return ahead.isEmpty() ? Long.MIN_VALUE : ahead.peek().deliveredNs; }

    /** Arrival of the last audible sample, relative to the accepted pause order. */
    long soundAfterPauseMs(long pauseNs) {
        if (pauseNs == Long.MIN_VALUE) return -1;
        for (java.util.Iterator<SoundPiece> it = held.descendingIterator(); it.hasNext();) {
            SoundPiece piece = it.next();
            if (piece.position >= heldEnd || piece.deliveredNs == Long.MIN_VALUE) continue;
            return Math.max(0, (piece.deliveredNs - nanos(Math.max(0, piece.end() - heldEnd))
                    - pauseNs) / 1_000_000L);
        }
        return -1;
    }

    /** For the log: what came after the pause before any silence. */
    String tail() {
        return tailPieces + " frames of sound after the pause" + (quietest == Integer.MAX_VALUE ? ""
                : ", the quietest of peak " + quietest);
    }

    /**
     * The held music, timed to end where the new one begins, then the new one. Nothing is
     * held any more.
     */
    List<SoundPiece> release() {
        long due = newDueNs();
        long shift = newFrom - heldEnd;
        List<SoundPiece> played = new ArrayList<>();
        for (SoundPiece piece : heldToItsEnd()) {
            long place = piece.position + shift;
            played.add(piece.heldAt(place, due - nanos(newFrom - place)));
        }
        SoundPiece first = ahead.poll();
        List<SoundPiece> after = new ArrayList<>();
        after.add(first.part((int) (newFrom - first.position), first.frames, format.sampleRate));
        after.addAll(ahead);
        if (!played.isEmpty() && jumps(played, after)) after.set(0, after.get(0).setApart());
        if (!played.isEmpty()) after.set(0, after.get(0).atResumeJoin());
        played.addAll(after);
        if (preparation != null) {
            preparation.begin(played, orderedTailFrames(), acceptedPause(), true, orderedPause.unavailable());
        }
        forget();
        return played;
    }

    /** What came after {@code sinceNs}, as it came; nothing is held any more. */
    List<SoundPiece> giveUp(long sinceNs) {
        List<SoundPiece> played = new ArrayList<>();
        for (SoundPiece piece : held) if (piece.deliveredNs > sinceNs) played.add(piece);
        for (SoundPiece piece : ahead) if (piece.deliveredNs > sinceNs) played.add(piece);
        forget();
        return played;
    }

    /** What came after {@code sinceNs} and the silence, as it came; the held music stays. */
    List<SoundPiece> giveUpAhead(long sinceNs) {
        List<SoundPiece> played = new ArrayList<>();
        for (SoundPiece piece : ahead) if (piece.deliveredNs > sinceNs) played.add(piece);
        dropAhead();
        return played;
    }

    /** The new music was none: what comes next may be. */
    void dropAhead() {
        ahead.clear();
        aheadFrames = 0;
        overlapChecked = false;
        overlapFrames = -1;
        phase = Phase.GAP;
    }

    /**
     * Paused again before the held music was played.
     *
     * @param together the new music is known to follow the held one
     */
    void pausedAgain(boolean together) {
        musicSincePlaying = 0;
        if (phase != Phase.AHEAD) return;
        List<SoundPiece> kept = new ArrayList<>();
        if (together) {
            kept.addAll(release());
        } else {
            SoundPiece first = ahead.poll();
            kept.add(first.part((int) (newFrom - first.position), first.frames,
                    format.sampleRate));
            kept.addAll(ahead);
        }
        long due = expectedDueNs;
        long next = expected;
        forget();
        begin(kept, Long.MIN_VALUE);
        expected = next;
        expectedDueNs = due;
    }

    /** The stream closed: what is held waits for the next one, whose samples count afresh. */
    void streamClosed() {
        if (phase == Phase.TAIL) endHeld();
        else if (phase == Phase.AHEAD) dropAhead();
        expected = AudioPosition.NO_POSITION;
        musicSincePlaying = 0;
        silentPayload = null;
        decoder = null;
    }

    /** A new stream of the same format goes on. */
    void streamOpened(AudioDecoder with) {
        decoder = with;
        overStreams = expected == AudioPosition.NO_POSITION && heldEnd != AudioPosition.NO_POSITION;
    }

    /** Whether the held music and the new one belong to two streams. */
    boolean overStreams() { return overStreams; }

    /** The repeated suffix has not played yet: remove it here, leaving new deadlines intact. */
    boolean trimRepeatedEnd() {
        if (overlapChecked) return true;
        if (millis(aheadFrames) < HeldOverlap.PROBE_MS) return false;
        List<SoundPiece> after = new ArrayList<>(ahead);
        SoundPiece first = after.get(0);
        after.set(0, first.part((int) (newFrom - first.position), first.frames,
                format.sampleRate));
        HeldOverlap.Match match = HeldOverlap.compare(heldToItsEnd(), after,
                format.sampleRate, format.channels);
        overlapFrames = match.frames();
        if (!match.complete()) return false;
        heldEnd -= overlapFrames;
        List<SoundPiece> kept = heldToItsEnd();
        held.clear();
        held.addAll(kept);
        heldFrames = 0;
        for (SoundPiece piece : kept) heldFrames += piece.frames;
        overlapChecked = true;
        return true;
    }

    /**
     * Latest useful instant to complete the comparison, on the sender's clock. A candidate
     * shortens the held sound, so its possible beginning moves later by that same length.
     * Before the first probe there is no candidate from which to predict that beginning.
     */
    long overlapStartsNs() {
        return overlapFrames < 0 ? newDueNs()
                : newDueNs() - nanos(heldFrames - overlapFrames);
    }

    /** The candidate can take its own duration to arrive after its first packet. */
    long overlapArrivesNs() {
        return newCameNs() + (overlapFrames < 0 ? HeldOverlap.PROBE_MS * 1_000_000L : nanos(overlapFrames));
    }

    private void takeTail(SoundPiece piece, boolean resumed, boolean playing) {
        tailBegan = true;
        int first = firstSound(piece);
        if (first >= 0) tailPieces++;
        rememberGap(piece, first);
        if (first >= 0 && playing) musicSincePlaying += piece.frames;
        hold(piece);
        if (millis(quietFrames) >= (resumed ? RESUMED_MS : PAUSE_MS)) {
            endHeld();
        } else if (doubt && resumed) {
            splitAtDoubt();
        }
    }

    private void rememberGap(SoundPiece piece, int first) {
        if (first >= 0 && heldEnd != AudioPosition.NO_POSITION
                && millis(quietFrames) >= RESUMED_MS) {
            doubt = true;
            doubtEnd = heldEnd;
            doubtFrom = piece.position + first;
        }
    }

    private void takeGap(SoundPiece piece) {
        int first = firstSound(piece);
        if (first < 0) return;
        phase = Phase.AHEAD;
        newFrom = piece.position + first;
        ahead.add(piece);
        aheadFrames = piece.frames;
        aheadQuietFrames = piece.frames - lastSound(piece) - 1;
    }

    /** Sound that stops again before the music is resumed was not the music. */
    private void takeAhead(SoundPiece piece, boolean resumed) {
        ahead.add(piece);
        aheadFrames += piece.frames;
        aheadQuietFrames = quietAfter(piece, aheadQuietFrames);
        if (!resumed && millis(aheadQuietFrames) >= PAUSE_MS) dropAhead();
    }

    private void hold(SoundPiece piece) {
        held.add(piece);
        heldFrames += piece.frames;
        quietFrames = quietAfter(piece, quietFrames);
        if (!piece.lost() && quietFrames < piece.frames) heldEnd = piece.end() - quietFrames;
    }

    private long quietAfter(SoundPiece piece, long before) {
        if (piece.lost()) return before;
        int last = lastSound(piece);
        return last < 0 ? before + piece.frames : piece.frames - last - 1;
    }

    /**
     * Frames that never came leave their place, so that what follows keeps its own; so does
     * the part of a frame that a realignment left out before the pause, which is no frame.
     */
    private void fillUpTo(long position) {
        if (held.isEmpty()) return;
        long at = end(held);
        long missing = position - at;
        if (missing < 0 || millis(missing) > MOST_MS) {
            forget();
            return;
        }
        while (at < position) {
            int frames = (int) Math.min(format.samplesPerFrame, position - at);
            hold(new SoundPiece(at, frames, null, Long.MIN_VALUE, Long.MIN_VALUE));
            at += frames;
        }
    }

    private void expect(SoundPiece piece) {
        expected = piece.end();
        expectedDueNs = piece.senderTimeNs == Long.MIN_VALUE ? Long.MIN_VALUE
                : piece.senderTimeNs + nanos(piece.frames);
    }

    private void endHeld() {
        List<SoundPiece> kept = heldToItsEnd();
        held.clear();
        heldFrames = 0;
        for (SoundPiece piece : kept) {
            held.add(piece);
            heldFrames += piece.frames;
        }
        doubt = false;
        quietFrames = 0;
        phase = Phase.GAP;
    }

    private void splitAtDoubt() {
        List<SoundPiece> all = new ArrayList<>(held);
        heldEnd = doubtEnd;
        long from = doubtFrom;
        endHeld();
        for (SoundPiece piece : all) {
            if (piece.end() <= from) continue;
            if (phase == Phase.GAP) takeGap(piece);
            else takeAhead(piece, true);
        }
    }

    private List<SoundPiece> heldToItsEnd() {
        List<SoundPiece> kept = new ArrayList<>();
        for (SoundPiece piece : held) {
            if (heldEnd == AudioPosition.NO_POSITION || piece.position >= heldEnd) break;
            kept.add(piece.end() <= heldEnd ? piece
                    : piece.part(0, (int) (heldEnd - piece.position), format.sampleRate));
        }
        return kept;
    }

    private void forget() {
        held.clear();
        ahead.clear();
        heldFrames = 0;
        aheadFrames = 0;
        heldEnd = AudioPosition.NO_POSITION;
        overlapChecked = false;
        overlapFrames = -1;
        overStreams = false;
        quietFrames = 0;
        doubt = false;
        musicSincePlaying = 0;
        phase = Phase.TAIL;
        expected = AudioPosition.NO_POSITION;
    }

    private static long end(ArrayDeque<SoundPiece> pieces) {
        return pieces.isEmpty() ? AudioPosition.NO_POSITION : pieces.peekLast().end();
    }

    /** Whether the wave jumps where the new music begins, beyond what it does around. */
    private boolean jumps(List<SoundPiece> before, List<SoundPiece> after) {
        int look = JOIN_MS * format.sampleRate / 1000;
        for (int c = 0; c < format.channels; c++) {
            int most = 0;
            int step = 0;
            int next = 0;
            int seen = 0;
            for (int i = before.size() - 1; i >= 0 && seen <= look; i--) {
                SoundPiece piece = before.get(i);
                if (piece.lost()) break;
                for (int at = piece.frames - 1; at >= 0 && seen <= look; at--, seen++) {
                    int value = piece.samples[at * format.channels + c];
                    if (seen > 0) most = Math.max(most, Math.abs(next - value));
                    else step = value;
                    next = value;
                }
            }
            seen = 0;
            for (int i = 0; i < after.size() && seen <= look && !after.get(i).lost(); i++) {
                SoundPiece piece = after.get(i);
                for (int at = 0; at < piece.frames && seen <= look; at++, seen++) {
                    int value = piece.samples[at * format.channels + c];
                    if (seen > 0) most = Math.max(most, Math.abs(value - next));
                    else step = Math.abs(value - step);
                    next = value;
                }
            }
            if (step > 2 * most + 32) return true;
        }
        return false;
    }

    /** The first sample frame of a piece that is not silent, or -1. */
    private int firstSound(SoundPiece piece) {
        if (piece.lost()) return -1;
        for (int i = 0; i < piece.samples.length; i++) {
            if (Math.abs(piece.samples[i]) > SILENCE) return i / format.channels;
        }
        return -1;
    }

    private int lastSound(SoundPiece piece) {
        if (piece.lost()) return -1;
        if (phase == Phase.TAIL && tailBegan) {
            int peak = 0;
            for (short sample : piece.samples) peak = Math.max(peak, Math.abs(sample));
            quietest = Math.min(quietest, peak);
        }
        for (int i = piece.samples.length - 1; i >= 0; i--) {
            if (Math.abs(piece.samples[i]) > SILENCE) return i / format.channels;
        }
        return -1;
    }

    /** Null for a frame that cannot be decoded: it stands for a lost one. */
    private short[] decode(byte[] payload) {
        if (silentPayload != null && Arrays.equals(payload, silentPayload)) return silentSamples;
        decoded = null;
        try {
            decoder.decode(payload, 0, (tag, samples) -> decoded = samples);
        } catch (AudioDecoderException broken) {
            return null;
        }
        short[] samples = decoded;
        if (samples == null || samples.length == 0) return null;
        for (short sample : samples) if (Math.abs(sample) > SILENCE) return samples;
        silentPayload = payload;
        silentSamples = samples;
        return samples;
    }

    private long millis(long frames) { return frames * 1000 / format.sampleRate; }

    private long nanos(long frames) { return frames * 1_000_000_000L / format.sampleRate; }
}
