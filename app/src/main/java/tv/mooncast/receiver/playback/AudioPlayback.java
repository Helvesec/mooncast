package tv.mooncast.receiver.playback;

import java.util.ArrayDeque;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import tv.mooncast.receiver.airplay.AudioFormat;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderClock;

/**
 * Plays one audio stream: decodes its frames and writes the samples to the output so that
 * each is heard at its deadline, the sender time of its frame plus the playback delay shared
 * with the video.
 *
 * <p>An audio output plays what it is given in order, as soon as it can. A sample is therefore
 * put on time by what precedes it: silence is written before the first one so that it comes
 * out at its deadline, and the following ones are then on time as long as the stream is
 * continuous. The error is measured every second and corrected as {@link AudioSyncPolicy}
 * says, for sound alone as for sound that pictures go with, read at each decision: pictures
 * opened in the middle of the music make the rule of pictures hold from the next one on. A
 * frame that never arrived is replaced by silence of the same length, which keeps the rest
 * in place; that silence takes the place of the frame in the order of the stream, after
 * the sound of the frames before it even when the decoder gives it late. Frames whose
 * deadline cannot be told are not played: those without a sender time, all of them until the
 * sender's clock has been related to this device's, and those due further ahead than sound is
 * ever held for.
 *
 * <p>Sound that comes to be played after its deadline while more of it already waits behind
 * is left out, and it is left out before it is decoded: a decoder may take as long for a frame
 * as the frame lasts, on a busy device, and a player that decoded what it then leaves out
 * would never make up for the time it lost. Sound that is late with nothing behind it is late
 * by the way the stream comes: leaving it out would make up nothing, the next frame would be
 * as late. That sound is decoded and played as {@link AudioSteering} says, and the delay is
 * raised for it if it goes on.
 *
 * <p>The stream is continuous as long as each frame starts at the sample position where the
 * one before ended. When it does not, the sender went elsewhere in its sound without saying
 * so: what follows is placed afresh on its own deadlines, as a first sound is.
 *
 * <p>Sound is written with its place in the sender's count of samples, and what does not go
 * on from the place where the sound written last ended is a join, whatever made it: sound
 * left out, silence written here, frames not played, a jump of the stream, a discard. The
 * output bends each join, see {@link JoinRamp}; that changes no count of samples, and no
 * deadline.
 *
 * <p>Used from one thread, the one of {@link AudioPlayer}.
 */
final class AudioPlayback {
    /** A decoder that still holds this many frames will not answer for the oldest. */
    private static final int MAX_FRAMES_IN_DECODER = 16;
    /**
     * A stream that gave no frame for this long has stopped, for now at least: a little
     * over four of the longest frames a sender uses, 1024 samples at 44.1 kHz. What the
     * decoder still holds is then out a tenth of a second after it went in, in time for
     * its deadline when the sender stamps its sound further ahead than that.
     */
    static final long STREAM_STOPPED_NS = 100_000_000L;
    /**
     * How far ahead of now a sound may be due and still wait for its turn: as long as the
     * player keeps frames for. A Mac that plays its music sends 1.7 s ahead, and up to a
     * second more at the start. A frame due later than that was timed by a synchronisation
     * that no longer describes the stream, and waiting for it would be seconds of silence.
     */
    static final long MAX_AHEAD_NS = AudioQueue.HELD_NS;
    private static final long NO_SOUND = Long.MIN_VALUE;

    private final SenderClock clock;
    private final PlaybackDelay delay;
    private final PlaybackStats stats;
    private final ReceiverLog log;
    private final AudioDecoder decoder;
    private final LongSupplier nanoTime;
    private final BooleanSupplier interrupted;
    private final int channels;
    private final int sampleRate;
    private final int samplesPerFrame;

    private final ArrayDeque<PendingSound> pending = new ArrayDeque<>();
    private final ArrayDeque<PendingSound.Chunk> chunks = new ArrayDeque<>();
    private final AudioDecoder.Output collect =
            (tag, samples) -> chunks.add(new PendingSound.Chunk(tag, samples));
    private final AudioSteering steering;
    private final SoundDelayNeed need;
    private final SoundLateness lateness;
    private final AudioIncidents incidents;
    private final AudioOutputFeed feed;
    private final AudioOutputAccount account;
    private final short[] silentFrame;
    private long nextTag;
    /** Tag of the frame whose samples are being written, or -1. */
    private long continuedTag = -1;
    /** Where the next samples of that frame start in the sender's count of samples. */
    private long continuedPosition;
    /**
     * Where the sound written last ended in the sender's count of samples, or
     * {@link #NO_SOUND} after silence written here, at first and after a discard.
     */
    private long writtenUpTo = NO_SOUND;
    /** When the last frame was given to be played. */
    private long lastFrameNs;
    /** The decoder was told that the stream stopped, since that frame. */
    private boolean decoderFinished;
    /** Where the next frame starts if the stream goes on without a jump; unknown at first. */
    private long expectedPosition = Long.MIN_VALUE;
    /** The playback delay the sound was last placed for. */
    private long placedForDelayNs;
    /** Late sound was left out undecoded since the last frame given to the decoder. */
    private boolean lateSoundLeftOut;
    /** Sound alone is late beyond what pictures allow, and the speed makes it up. */
    private boolean lateNotCut;

    /**
     * @param nanoTime the clock deadlines are compared with, {@link System#nanoTime()}
     * @param interrupted true when writing should stop at once: the stream is being closed,
     *        or the sender discarded what is being written
     */
    AudioPlayback(AudioFormat format, SenderClock clock, PlaybackDelay delay,
            PlaybackStats stats, ReceiverLog log, AudioDecoder decoder, PcmOutput output,
            LongSupplier nanoTime, BooleanSupplier interrupted) {
        this(format, clock, delay, stats, log, decoder, output, nanoTime, interrupted,
                JoinRamp.framesAt(format.sampleRate));
    }

    /** @param rampFrames how many frames a join is bent over; see {@link JoinRamp} */
    AudioPlayback(AudioFormat format, SenderClock clock, PlaybackDelay delay,
            PlaybackStats stats, ReceiverLog log, AudioDecoder decoder, PcmOutput output,
            LongSupplier nanoTime, BooleanSupplier interrupted, int rampFrames) {
        this.clock = clock;
        this.delay = delay;
        this.stats = stats;
        this.log = log;
        this.decoder = decoder;
        this.nanoTime = nanoTime;
        this.interrupted = interrupted;
        channels = format.channels;
        sampleRate = format.sampleRate;
        samplesPerFrame = format.samplesPerFrame;
        AudioOutputTimeline timeline = new AudioOutputTimeline(sampleRate);
        steering = new AudioSteering(sampleRate);
        SpareRoom spare = new SpareRoom(delay, PlaybackDelay.Medium.SOUND);
        need = new SoundDelayNeed(delay, spare, log, nanoTime, framesToNs(samplesPerFrame));
        lateness = new SoundLateness(delay, spare, timeline, stats, log);
        incidents = new AudioIncidents(stats, log, sampleRate, samplesPerFrame);
        feed = new AudioOutputFeed(output, timeline, steering, incidents, log, nanoTime,
                interrupted, channels, sampleRate, rampFrames, HeldSound.holds(format), samplesPerFrame);
        account = new AudioOutputAccount(stats, feed, sampleRate);
        silentFrame = new short[samplesPerFrame * channels];
    }

    long measuredLatencyNs() { return feed.measuredLatencyNs(); }

    void rememberLatency(long latencyNs) { feed.rememberLatency(latencyNs); }

    /**
     * Plays the next frame of the stream.
     *
     * @param payload the encoded frame, or null for a frame that was lost on the way
     * @param samplePosition position of its first sample in the sender's count of samples
     * @param senderTimeNs when its first sample is due on the sender's clock, or
     *        {@link Long#MIN_VALUE}
     * @param deliveredNs when the frame was handed over by the network
     * @param moreWaiting whether frames that follow this one were already handed over and
     *        wait for their turn
     */
    void play(byte[] payload, long samplePosition, long senderTimeNs, long deliveredNs,
            boolean moreWaiting) throws AudioOutputException {
        boolean jumped = expectedPosition != Long.MIN_VALUE && samplePosition != expectedPosition;
        if (jumped) incidents.jumped(samplePosition - expectedPosition);
        expectedPosition = samplePosition + samplesPerFrame;
        long now = nanoTime.getAsLong();
        lastFrameNs = now;
        decoderFinished = false;
        incidents.tellLeftOutLate(now);
        // Arrivals are counted here, in the order the frames were handed over, and not as
        // their samples come out: the decoder may hold a frame while those behind it are
        // looked at. Those before a jump say nothing about the lead of what follows it.
        if (jumped) { need.forget(); feed.prepareJoin(null); }
        if (payload != null && canBeTimed(senderTimeNs, now)) {
            need.arrived(deliveredNs, deliveredNs - clock.toLocalNanoTime(senderTimeNs));
        }
        if (payload != null && mayBeLeftOut(senderTimeNs, jumped, moreWaiting, now)) {
            // The delay is given its chance to move first: a sender that leaves less time
            // than the output needs has all its sound late, and the delay is raised for it
            // from its arrivals.
            feed.readReport(now);
            raiseDelayIfNeeded();
            followDelay();
            long lateNs = moreWaiting ? lateBeyondPlayingNs(senderTimeNs, jumped, now) : 0;
            if (lateNs > 0) {
                lateness.onCut(now, deliveredNs - clock.toLocalNanoTime(senderTimeNs),
                        feed.underruns());
                // Not decoded. What the decoder still holds comes before it and is settled
                // as ever; what follows is placed afresh.
                incidents.leftOutLate(lateNs, now);
                lateSoundLeftOut = true;
                steering.restart();
                settle();
                return;
            }
            // Not decoded either: the whole of it is sound a realignment said to leave out.
            if (owedToARealignment(senderTimeNs, jumped, now)) {
                leaveOutOwed(0, samplesPerFrame);
                return;
            }
        }
        PendingSound frame = new PendingSound(nextTag++, samplePosition, senderTimeNs, deliveredNs,
                payload == null, jumped, lateSoundLeftOut);
        lateSoundLeftOut = false;
        pending.add(frame);
        if (frame.lost) {
            stats.audioLost();
        } else {
            try {
                decoder.decode(payload, frame.tag, collect);
            } catch (AudioDecoderException broken) {
                incidents.frameRefused(broken);
                frame.silent = true;
            }
        }
        settle();
    }

    /**
     * Plays sound already decoded, at its place and on its own deadline as a frame is. It is
     * not counted among the arrivals: what it waited here says nothing about the network. Sound
     * that comes late for its deadline is left out as its placement says, never before.
     */
    void play(SoundPiece piece) throws AudioOutputException {
        if (piece.preparation != null) {
            feed.prepareJoin(piece.preparation, piece.preparationPosition - piece.position);
        }
        boolean jumped = expectedPosition != Long.MIN_VALUE && piece.position != expectedPosition;
        if (jumped && piece.preparation == null) feed.prepareJoin(null);
        if (jumped) incidents.jumped(piece.position - expectedPosition);
        expectedPosition = piece.end();
        lastFrameNs = nanoTime.getAsLong();
        decoderFinished = false;
        PendingSound sound = new PendingSound(nextTag++, piece, jumped);
        pending.add(sound);
        if (!piece.lost()) chunks.add(new PendingSound.Chunk(sound.tag, piece.samples));
        settle();
    }

    /** The sound written to the output that it has not taken yet, oldest first. */
    List<SoundPiece> unheard() { return feed.unheard(); }

    /**
     * No frame to play for now. Once that has lasted {@link #STREAM_STOPPED_NS} while the
     * decoder still holds frames, the stream has ended or pauses, and the decoder is told
     * so, once: a decoder that gives the sound of a frame only when later frames go in
     * would keep the last ones, at the end of a stream for good, and through a pause until
     * they are late for their deadline and cost the sound that follows them.
     */
    void idle() throws AudioOutputException {
        if (!pending.isEmpty() && !decoderFinished
                && nanoTime.getAsLong() - lastFrameNs >= STREAM_STOPPED_NS) {
            decoderFinished = true;
            try {
                decoder.finish(collect);
            } catch (AudioDecoderException broken) {
                incidents.lastSoundRefused(broken);
            }
            settle();
        }
        feed.keepGoing();
    }

    /** The sender discarded what it had sent: nothing given so far is played. */
    void discard() { discard(false); }
    void discard(boolean retainingPrepared) {
        pending.clear();
        chunks.clear();
        need.forget();
        continuedTag = -1;
        expectedPosition = Long.MIN_VALUE;
        writtenUpTo = NO_SOUND;
        decoder.reset();
        feed.discard(retainingPrepared);
        incidents.discarded();
    }
    int underruns() { return feed.underruns(); }
    void prepareJoin(MusicJoinPreparation preparation) { feed.prepareJoin(preparation); }
    void observeJoin(MusicJoinPreparation preparation) { feed.observeJoin(preparation); }
    void reserveHeldDiagnostic(List<SoundPiece> pieces) { feed.reserveHeldDiagnostic(pieces); }
    void closeDiagnostic() { feed.closeDiagnostic(); }

    AudioPosition position() { return feed.position(); }
    void observePosition() { feed.observePosition(); }
    void seekGain(SeekOutputGain gain) { feed.seekGain(gain); }

    void setGain(float wanted) {
        feed.setGain(wanted);
    }

    /**
     * Writes what can be written, in the order of the frames. The oldest frame not written
     * yet comes first: silence if it is a silent one, else the samples the decoder gave for
     * it. While the decoder still holds that frame, everything behind it waits, the silence
     * of a lost frame included: written ahead of its turn it would push the older sound out.
     */
    private void settle() throws AudioOutputException {
        while (true) {
            PendingSound oldest = pending.peek();
            PendingSound.Chunk chunk = chunks.peek();
            if (oldest != null && oldest.silent) {
                pending.poll();
                // A piece lost is as long as it says: a part of a frame, at a held pause.
                output(oldest, oldest.frames == 0 || oldest.frames == samplesPerFrame
                        ? silentFrame : new short[oldest.frames * channels]);
            } else if (chunk == null) {
                if (pending.size() <= MAX_FRAMES_IN_DECODER) return;
                pending.poll();
                incidents.unanswered();
            } else if (oldest == null || chunk.tag < oldest.tag) {
                chunks.poll();
                // More samples of a frame already started: they follow it without a new
                // decision.
                if (chunk.tag == continuedTag) {
                    int frames = chunk.samples.length / channels;
                    long position = continuedPosition;
                    continuedPosition += frames;
                    writeFrom(chunk.samples, leaveOutOwed(0, frames), position);
                }
            } else if (chunk.tag == oldest.tag) {
                pending.poll();
                chunks.poll();
                output(oldest, chunk.samples);
            } else {
                // The decoder went past this frame without giving anything for it.
                pending.poll();
                incidents.unanswered();
            }
        }
    }

    /** Writes the samples of a frame, decoded or silent, placing them if it is time to. */
    private void output(PendingSound source, short[] samples) throws AudioOutputException {
        int frames = samples.length / channels;
        continuedTag = -1;
        if (source.jumped) {
            // The sound written so far ends here. What follows has deadlines of its own.
            steering.restart();
        } else if (source.afterLateSound) {
            // The sound before this frame was left out undecoded, behind a frame the
            // decoder may still have held then. That older frame came out since, later
            // than any, and what a realignment asked to leave out for it was left out
            // already: none of it is taken off this frame, which is placed afresh.
            steering.restart();
        }
        long now = nanoTime.getAsLong();
        if (!hasDeadline(source, now)) {
            feed.keepGoing();
            return;
        }
        feed.sourceHeld(source.held, source.resumeJoin ? source.position : AudioPosition.NO_POSITION);
        // Silence made here is whole; only a decoder gives the samples of a frame in parts.
        if (!source.silent) {
            continuedTag = source.tag;
            continuedPosition = source.position + frames;
        }
        raiseDelayIfNeeded();
        followDelay();
        // Sound still owed to a realignment is left out without a new look, but only once
        // the stream is placed: until then every frame is measured, so that sound far
        // behind is given up no longer than it is behind.
        int from = steering.aligned() ? leaveOutOwed(0, frames) : 0;
        if (from == frames) return;
        boolean ranDry = feed.ranDry();
        if (steering.measureDue(now, ranDry, feed.latencyMeasured())) {
            while (true) {
                measure(source, from, now);
                from = leaveOutOwed(from, frames);
                // Sound far ahead of its deadline is not placed yet: it waits some more.
                // Sound far behind is left out a stretch at a time, this frame to begin
                // with, and measured again on a later one.
                if (interrupted.getAsBoolean()) {
                    // The silence that placed the sound may have been stopped part way: what
                    // is written once the sound goes on is placed afresh.
                    steering.restart();
                    break;
                }
                if (steering.aligned() || from == frames) break;
                now = nanoTime.getAsLong();
            }
        }
        if (from == 0 && steering.aligned()) incidents.playedOnTime();
        if (source.apart) writtenUpTo = NO_SOUND;
        if (source.silent) {
            writeSilentFrom(samples, from);
        } else {
            writeFrom(samples, from, source.position);
        }
    }

    /**
     * Whether the sender time of a frame can be turned into a deadline. Until the sender's
     * clock is related to this one, by a timing exchange or by an estimate, its times mean
     * nothing here, and a deadline made from one would be anywhere. A deadline further ahead
     * than sound is ever held for is no deadline either: see {@link #MAX_AHEAD_NS}. A frame
     * without a deadline is not played, and counted.
     */
    private boolean hasDeadline(PendingSound source, long now) {
        if (canBeTimed(source.senderTimeNs, now)) return true;
        if (source.senderTimeNs == Long.MIN_VALUE) {
            incidents.withoutSenderTime();
        } else if (!clock.known()) {
            incidents.beforeTheSenderClock();
        } else {
            incidents.dueTooFarAhead(aheadNs(source.senderTimeNs, now));
        }
        return false;
    }

    /** Whether a sender time stands for a deadline here; see {@link #hasDeadline}. */
    private boolean canBeTimed(long senderTimeNs, long now) {
        return senderTimeNs != Long.MIN_VALUE && clock.known()
                && aheadNs(senderTimeNs, now) <= MAX_AHEAD_NS;
    }

    /** How far ahead of now a sender time is due, with the delay in force. */
    private long aheadNs(long senderTimeNs, long now) {
        return clock.toLocalNanoTime(senderTimeNs) + delay.currentNs() - now;
    }

    /**
     * By how much a frame is too late to be played, or zero when some of it can be. It is
     * too late when the whole of it would be heard after its deadline, were it written this
     * instant: none of it would be played, so it need not be decoded. Sound that goes on
     * from sound on time is allowed what {@link AudioSyncPolicy} lets the speed make up for;
     * beyond that it would be realigned away all the same.
     */
    private long lateBeyondPlayingNs(long senderTimeNs, boolean jumped, long now) {
        if (senderTimeNs == Long.MIN_VALUE || !clock.known()) return 0;
        long endDueNs = clock.toLocalNanoTime(senderTimeNs) + delay.currentNs()
                + framesToNs(samplesPerFrame);
        long lateNs = feed.presentationNs(feed.consumed(), now) - endDueNs;
        long allowedNs = steering.aligned() && !jumped
                ? AudioSyncPolicy.resyncAboveNs(soundAlone()) : 0;
        return Math.max(0, lateNs - allowedNs);
    }

    /**
     * Whether a frame may be left out without being decoded: it comes too late to be
     * played while more sound waits behind it, or it is sound a realignment said to leave
     * out.
     */
    private boolean mayBeLeftOut(long senderTimeNs, boolean jumped, boolean moreWaiting,
            long now) {
        if (senderTimeNs == Long.MIN_VALUE || !clock.known()) return false;
        return moreWaiting && lateBeyondPlayingNs(senderTimeNs, jumped, now) > 0
                || owedToARealignment(senderTimeNs, jumped, now);
    }

    /**
     * Whether the whole of a frame is sound that a realignment said to leave out. It must
     * be the next sound to be written, of a stream that goes on: while the decoder holds
     * older frames, theirs comes first and is left out first. A frame that would not be
     * played anyway, due further ahead than sound is held for, takes nothing off.
     */
    private boolean owedToARealignment(long senderTimeNs, boolean jumped, long now) {
        return !jumped && pending.isEmpty() && chunks.isEmpty()
                && steering.owes(samplesPerFrame)
                && aheadNs(senderTimeNs, now) <= MAX_AHEAD_NS;
    }

    /**
     * Writes the samples of a chunk of sound from {@code from} on.
     *
     * @param position where the first sample of the chunk is in the sender's count of samples
     */
    private void writeFrom(short[] samples, int from, long position)
            throws AudioOutputException {
        int frames = samples.length / channels;
        if (from >= frames) return;
        feed.writeSound(samples, from * channels, (frames - from) * channels,
                position + from == writtenUpTo, position + from);
        writtenUpTo = position + frames;
        stats.audioPlayed();
    }

    /** Writes the silence that stands for a frame that cannot be played. */
    private void writeSilentFrom(short[] silence, int from) throws AudioOutputException {
        int frames = silence.length / channels;
        if (from >= frames) return;
        feed.writeSilence(frames - from);
        writtenUpTo = NO_SOUND;
        stats.audioPlayed();
    }

    /**
     * Compares when the next sample, the one at {@code from} in the frame of {@code source},
     * will be heard with when it is due, and applies what {@link AudioSteering} decides.
     */
    private void measure(PendingSound source, int from, long now) throws AudioOutputException {
        feed.readReport(now);
        raiseDelayIfNeeded();
        followDelay();
        // Computed here, after the delay had its chance to move: the clock may also have been
        // corrected since the frame arrived.
        long dueNs = clock.toLocalNanoTime(source.senderTimeNs) + delay.currentNs()
                + framesToNs(from);
        long consumedFrames = feed.consumed();
        long errorNs = feed.presentationNs(consumedFrames, now) - dueNs;
        boolean soundAlone = soundAlone();
        boolean cut = AudioSyncPolicy.needsResync(errorNs, soundAlone);
        if (steering.aligned() && errorNs > AudioSyncPolicy.RESYNC_ABOVE_NS) {
            // Sound alone that is not cut is late at the output all the same: told once,
            // until it is back within what pictures allow.
            if (cut || !lateNotCut) {
                lateness.onCut(now,
                        source.deliveredNs - clock.toLocalNanoTime(source.senderTimeNs),
                        feed.underruns());
            }
            lateNotCut = !cut;
        } else {
            lateNotCut = false;
        }
        boolean wasAligned = steering.aligned();
        if (wasAligned) stats.audioError(errorNs);
        account.looked(now, consumedFrames);
        // Held music alone starts an output that was silent. A late guess or a small advance
        // is made up by speed, keeping the music continuous; a larger advance is placed again.
        long silenceFrames = steering.onMeasure(errorNs, now,
                feed.toldByReport(consumedFrames, now), AudioSyncPolicy.resyncAboveNs(soundAlone),
                source.held && soundAlone);
        boolean couldChangeSpeed = feed.speedAdjustable();
        feed.setSpeed(steering.speed());
        if (couldChangeSpeed && !feed.speedAdjustable()
                && steering.speed() != AudioSyncPolicy.NORMAL_SPEED
                && steering.speedUnavailable()) {
            // Only the extra tolerance for an early held guess depends on speed. Ordinary
            // drift and late held sound keep the fixed output's usual 60 ms tolerance.
            silenceFrames = steering.onMeasure(errorNs, now,
                    feed.toldByReport(consumedFrames, now), AudioSyncPolicy.RESYNC_ABOVE_NS,
                    false);
            cut = AudioSyncPolicy.needsResync(errorNs);
            feed.setSpeed(steering.speed());
        }
        incidents.measured(wasAligned, steering.placedAgain(), steering.aligned(),
                silenceFrames);
        if (steering.placedAgain()) {
            log.info((cut ? "Audio realigned"
                    : "Audio placed again on the first report of the output") + ": it was "
                    + errorNs / 1_000_000L + " ms off its deadline");
        }
        if (silenceFrames > 0) {
            feed.writeSilence(silenceFrames);
            writtenUpTo = NO_SOUND;
        }
        int underruns = feed.underruns();
        incidents.underruns(underruns);
        lateness.looked(underruns);
    }

    /**
     * No pictures go with the sound in this session, and its output can change its speed:
     * the speed makes up a larger error, see {@link AudioSyncPolicy}.
     */
    private boolean soundAlone() {
        return !delay.hasPictures() && feed.speedAdjustable();
    }

    /** What the steering still owes to a placement is left out of a chunk from {@code from}. */
    private int leaveOutOwed(int from, int frames) {
        int to = steering.skip(from, frames);
        incidents.leftOutByPlacement(to - from);
        return to;
    }

    /** Lets the arrivals of the sound move the delay; see {@link SoundDelayNeed#look}. */
    private void raiseDelayIfNeeded() {
        need.look(feed.latencyMeasured(), feed.latencyNs());
    }

    /**
     * The playback delay moved, raised here or by the video: every deadline moved with it.
     * The sound must not stay behind on the old deadlines, nor crawl to the new ones at half
     * a percent while the pictures are already there: it is placed afresh, as a first sound
     * is.
     *
     * <p>But for one step taken back: placed afresh, the sound would lose that step, a cut
     * that is heard, each time the delay goes down by one. It is then a step late, which the
     * speed makes up within two seconds, unheard; the pictures are that much ahead of it
     * meanwhile, less than the time one of them is shown for.
     */
    private void followDelay() {
        long current = delay.currentNs();
        if (current == placedForDelayNs) return;
        long takenBackNs = placedForDelayNs - current;
        placedForDelayNs = current;
        if (takenBackNs > 0 && takenBackNs <= PlaybackDelay.STEP_NS && feed.speedAdjustable()) return;
        steering.restart();
    }

    private long framesToNs(long frames) {
        return frames * 1_000_000_000L / sampleRate;
    }
}
