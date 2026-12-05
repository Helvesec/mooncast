package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;
import tv.mooncast.receiver.airplay.AudioFormat;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderClock;

public class AudioPlaybackTest {
    private static final long MS = 1_000_000L;
    private static final int RATE = 48000;
    private static final int FRAME = 480;
    private static final long FRAME_NS = 10 * MS;
    /** The local instant the tests start at. */
    private static final long T0 = 5_000_000 * MS;
    /** What the sender's clock shows at that instant: the two clocks are unrelated. */
    private static final long SENDER_T0 = 9_000_000 * MS;

    /**
     * An output that takes everything at once. It plays nothing until {@link #plays} is
     * called; from then on {@link #advance} makes it take frames out of its buffer at the
     * sample rate and present each one a fixed latency later. With {@link #startsAtFrames}
     * it does so only once it holds that much, as a streaming track of the platform does.
     */
    private static final class FakeOutput implements PcmOutput {
        final List<Short> written = new ArrayList<>();
        /** Pairs of an instant and the frames consumed by then. */
        private final List<long[]> history = new ArrayList<>();
        private long latencyNs = -1;
        private long atNs;
        long consumed;
        long presentedFrame = -1;
        long presentedAtNs;
        double speed = 1.0;
        /** While set, the output takes nothing, and this runs at each refusal. */
        Runnable refusal;
        boolean refusesWhenReopened;
        int reopened;
        /** What it must hold before it takes its first frame. */
        long startsAtFrames;
        /** An output of the platform that plays at one speed only. */
        boolean refusesSpeed;
        double fastestSpeed = 1.0;
        /** Times it was set to play at another speed. */
        int speedsSet;
        /** Times it had nothing to play, from its opening, as a track of the platform counts. */
        int underrunCount;
        /** How far its clock is from the sample rate, in millionths: positive, it plays faster. */
        double ppm;
        private double carriedFrames;
        /** Until this instant it takes nothing, as a device whose writes have stalled. */
        long stalledUntilNs = Long.MIN_VALUE;
        /**
         * When positive, it holds no more than this many frames, as a track of the platform:
         * a write waits for room by running {@link #waitForRoom} once, then takes what fits.
         */
        long capacityFrames;
        Runnable waitForRoom;
        /** How long {@link #waitForRoom} takes, as the output tells it. */
        long roomWaitNs;
        private long lastWaitNs;
        /** An output that never reports when it presents a frame, as some devices do. */
        boolean reportsNothing;

        void plays(long startNs, long outputLatencyNs) {
            atNs = startNs;
            latencyNs = outputLatencyNs;
        }

        void advance(long toNs) {
            if (latencyNs < 0) return;
            if (consumed == 0 && written.size() < startsAtFrames) {
                atNs = toNs;
                return;
            }
            long fromNs = Math.max(atNs, Math.min(toNs, stalledUntilNs));
            // A drift, and a speed other than normal, are a fraction of a frame at each look:
            // it is carried over, or a speed of 1.005 would make nothing up in steps of 2 ms.
            double frames = (toNs - fromNs) * RATE * speed / 1e9 * (1 + ppm / 1e6)
                    + carriedFrames;
            long taken = (long) Math.floor(frames + 1e-9);
            carriedFrames = frames - taken;
            consumed = Math.min(written.size(), consumed + taken);
            atNs = toNs;
            history.add(new long[] {toNs, consumed});
            long presented = 0;
            for (int i = history.size() - 1; i >= 0; i--) {
                long[] entry = history.get(i);
                if (entry[0] <= toNs - latencyNs) {
                    presented = entry[1];
                    break;
                }
            }
            presentedFrame = presented > 0 ? presented : -1;
            presentedAtNs = toNs;
        }

        @Override public int write(short[] samples, int offset, int count) {
            if (refusal != null) {
                refusal.run();
                return 0;
            }
            int taken = count;
            lastWaitNs = 0;
            if (capacityFrames > 0) {
                if (written.size() - consumed >= capacityFrames) {
                    waitForRoom.run();
                    lastWaitNs = roomWaitNs;
                }
                taken = (int) Math.max(0, Math.min(count,
                        capacityFrames - (written.size() - consumed)));
            }
            for (int i = 0; i < taken; i++) written.add(samples[offset + i]);
            return taken;
        }

        @Override public long writeWaitNs() { return lastWaitNs; }

        @Override public void reopen() {
            reopened++;
            underrunCount = 0;
            if (!refusesWhenReopened) refusal = null;
        }

        @Override public long consumedFrames() { return consumed; }

        @Override public boolean presentation(Presentation into) {
            if (reportsNothing || presentedFrame < 0) return false;
            into.frame = presentedFrame;
            into.nanoTime = presentedAtNs;
            return true;
        }

        @Override public boolean setSpeed(double factor) {
            if (refusesSpeed) return false;
            speedsSet++;
            speed = factor;
            fastestSpeed = Math.max(fastestSpeed, factor);
            return true;
        }

        @Override public void setGain(float gain) {}
        @Override public void discard() { written.clear(); }
        @Override public int underruns() { return underrunCount; }
        @Override public void release() {}

        /** The instant the first sample of value {@code value} is heard, once it was. */
        long heardAtNs(int value) {
            return heardAtIndexNs(written.indexOf((short) value));
        }

        /** The instant the sample written at {@code index} is heard, once it was. */
        long heardAtIndexNs(int index) {
            for (long[] entry : history) {
                if (entry[1] > index) {
                    return entry[0] - (entry[1] - index) * 1_000_000_000L / RATE + latencyNs;
                }
            }
            throw new AssertionError("Sample " + index + " was not played yet");
        }

        /** The written samples as runs: "0x1920 7x480" is 1920 of silence, then 480 of 7. */
        String runs() {
            StringBuilder text = new StringBuilder();
            int start = 0;
            for (int i = 1; i <= written.size(); i++) {
                if (i == written.size() || !written.get(i).equals(written.get(start))) {
                    if (text.length() > 0) text.append(' ');
                    text.append(written.get(start)).append('x').append(i - start);
                    start = i;
                }
            }
            return text.toString();
        }
    }

    /**
     * Turns a frame whose first byte is n into a frame of samples that are all n. When it is
     * {@link #late}, the samples of a frame only come out when the next frame goes in, as
     * with a decoder that takes longer than it is waited for.
     */
    private static final class FakeDecoder implements AudioDecoder {
        boolean late;
        /** How many times it was told that the stream stopped. */
        int finished;
        private short[] held;
        private long heldTag;

        @Override public void finish(Output output) {
            finished++;
            if (held != null) output.onPcm(heldTag, held);
            held = null;
        }

        @Override public void decode(byte[] frame, long tag, Output output) {
            short[] samples = new short[FRAME];
            java.util.Arrays.fill(samples, frame[0]);
            if (!late) {
                output.onPcm(tag, samples);
                return;
            }
            if (held != null) output.onPcm(heldTag, held);
            held = samples;
            heldTag = tag;
        }

        @Override public void reset() {}
        @Override public void release() {}
    }

    /**
     * Gives the sound of a frame only once the second frame behind it has gone in, as the
     * decoder of the platform does with AAC-LC. Asked again it gives nothing more; told
     * that the stream stopped it gives what it holds.
     */
    private static final class TwoFramesBehindDecoder implements AudioDecoder {
        int finished;
        private final java.util.ArrayDeque<short[]> held = new java.util.ArrayDeque<>();
        private final java.util.ArrayDeque<Long> heldTags = new java.util.ArrayDeque<>();

        @Override public void decode(byte[] frame, long tag, Output output) {
            short[] samples = new short[FRAME];
            java.util.Arrays.fill(samples, frame[0]);
            held.add(samples);
            heldTags.add(tag);
            if (held.size() > 2) output.onPcm(heldTags.poll(), held.poll());
        }

        @Override public void finish(Output output) {
            finished++;
            while (!held.isEmpty()) output.onPcm(heldTags.poll(), held.poll());
        }

        @Override public void reset() {
            held.clear();
            heldTags.clear();
        }

        @Override public void release() {}
    }

    /**
     * A decoder that takes {@link #costNs} to answer each frame, as the decoder of the
     * platform does on a busy device: time passes, for the output too, while it works.
     */
    private final class SlowDecoder implements AudioDecoder {
        long costNs;
        int decoded;
        private final FakeDecoder inner = new FakeDecoder();

        @Override public void decode(byte[] frame, long tag, Output pcm) {
            decoded++;
            now += costNs;
            output.advance(now);
            inner.decode(frame, tag, pcm);
        }

        @Override public void reset() {}
        @Override public void release() {}
    }

    private static final class FakeLog implements ReceiverLog {
        final List<String> lines = new ArrayList<>();

        @Override public void info(String message) { lines.add(message); }
        @Override public void warn(String message, Throwable cause) { lines.add(message); }
    }

    private final SenderClock clock = new SenderClock();
    private final PlaybackDelay delay = new PlaybackDelay();
    {
        // Most of these tests tell the sound of a mirrored screen: pictures are open, and the
        // sound keeps to their rules. Those of a sound alone say so: see soundAlone().
        delay.picturesOpened();
    }
    private final PlaybackStats stats = new PlaybackStats(false);
    private final FakeLog log = new FakeLog();
    private final FakeOutput output = new FakeOutput();
    private long now = T0;
    /** Sample position of the next frame given to {@link #play}. */
    private long nextPosition = 77_000;

    /**
     * A player whose joins are not bent: these tests tell where each frame went by the value
     * of its samples, which a bend would change at a join. The bend changes values only,
     * never a count nor a place; the tests of the joins below check that on the same
     * stories, with the bend of the app.
     */
    private AudioPlayback playback(AudioDecoder decoder) {
        return playback(decoder, 0);
    }

    private AudioPlayback playback(AudioDecoder decoder, int rampFrames) {
        return new AudioPlayback(new AudioFormat(AudioFormat.Codec.PCM, RATE, 1, FRAME), clock,
                delay, stats, log, decoder, output, () -> now, () -> false, rampFrames);
    }

    /**
     * Plays the next frame of a stream that goes on without a jump, taken as soon as it was
     * handed over: nothing waits behind it.
     */
    private void play(AudioPlayback playback, byte[] payload, long senderTimeNs,
            long deliveredNs) throws AudioOutputException {
        play(playback, payload, senderTimeNs, deliveredNs, false);
    }

    private void play(AudioPlayback playback, byte[] payload, long senderTimeNs,
            long deliveredNs, boolean moreWaiting) throws AudioOutputException {
        playback.play(payload, nextPosition, senderTimeNs, deliveredNs, moreWaiting);
        nextPosition += FRAME;
    }

    /** Ten milliseconds pass, for the output too. */
    private void tick() {
        now += FRAME_NS;
        output.advance(now);
    }

    /** What the sender's clock shows at the local instant {@code localNs}. */
    private static long senderTime(long localNs) {
        return SENDER_T0 + (localNs - T0);
    }

    /** The sender's clock is measured: it shows SENDER_T0 when the local one shows T0. */
    private void measureClock() {
        clock.onExchange(T0, SENDER_T0, SENDER_T0, T0);
    }

    private static byte[] frame(int value) {
        return new byte[] {(byte) value};
    }

    /** A field of the periodic line, as the stats would report it now. */
    private long counted(String name) {
        String line = stats.report(delay.currentNs());
        Matcher field = Pattern.compile(" " + name + "=(-?\\d+)").matcher(line);
        if (!field.find()) throw new AssertionError(name + " is not in: " + line);
        return Long.parseLong(field.group(1));
    }

    private int linesStartingWith(String start) {
        int count = 0;
        for (String line : log.lines) {
            if (line.startsWith(start)) count++;
        }
        return count;
    }

    @Test public void playedPositionUsesDecodedSourceSamplesAfterTheOutputsAlignmentSilence()
            throws Exception {
        measureClock();
        AudioPlayback playback = playback(new FakeDecoder());
        play(playback, frame(7), SENDER_T0 + 100 * MS, now);
        playback.observePosition();
        assertEquals(null, playback.position().snapshot());
        output.presentedFrame = 1920 + 240;
        output.presentedAtNs = now;
        playback.observePosition();
        assertTrue("the presented sound has a stream position", playback.position().snapshot() != null);
        assertEquals(77240, playback.position().snapshot().samplePosition);
        assertEquals(now, playback.position().snapshot().atNanoTime);
    }

    @Test public void theFirstSoundIsPrecededByTheSilenceThatPutsItOnItsDeadline() throws Exception {
        measureClock();
        AudioPlayback playback = playback(new FakeDecoder());
        // Stamped 100 ms ahead, so due in 100 ms; an output not measured yet is taken to
        // need 60 ms: 40 ms of silence, 1920 frames, put the sound on time.
        play(playback, frame(7), SENDER_T0 + 100 * MS, now);
        play(playback, frame(8), SENDER_T0 + 100 * MS + FRAME_NS, now);
        assertEquals("0x1920 7x480 8x480", output.runs());
    }

    @Test public void aFrameWithoutASenderTimeIsNotPlayed() throws Exception {
        measureClock();
        AudioPlayback playback = playback(new FakeDecoder());
        play(playback, frame(7), Long.MIN_VALUE, now);
        // Only the 40 ms of silence that get the output going.
        assertEquals("0x1920", output.runs());
    }

    @Test public void aFrameIsHeldBackWhileTheSenderClockIsUnknown() throws Exception {
        AudioPlayback playback = playback(new FakeDecoder());
        // No timing exchange has completed and nothing estimated the clock: the sender time
        // of these frames cannot be turned into a deadline yet.
        play(playback, frame(7), SENDER_T0 + 100 * MS, now);
        play(playback, frame(8), SENDER_T0 + 100 * MS + FRAME_NS, now);
        assertEquals("0x1920", output.runs());
        assertEquals(1, log.lines.size());

        measureClock();
        play(playback, frame(9), SENDER_T0 + 100 * MS + 2 * FRAME_NS, now);
        // Due in 120 ms; 40 ms of silence wait in an output taken to need 60 ms: 20 ms more.
        assertEquals("0x2880 9x480", output.runs());
        assertEquals(1, log.lines.size());
    }

    @Test public void soundFarAheadOfItsDeadlineWaitsInShortStretchesMeasuredAgain()
            throws Exception {
        measureClock();
        List<Long> askedAt = new ArrayList<>();
        AudioPlayback playback = new AudioPlayback(
                new AudioFormat(AudioFormat.Codec.PCM, RATE, 1, FRAME), clock, delay, stats, log,
                new FakeDecoder(), output, () -> {
                    askedAt.add((long) output.written.size());
                    return now;
                }, () -> false, 0);
        // Due in 1.06 s: one second of silence, written 200 ms at a time with a new look at
        // the clocks in between, not in one blind stretch. The first look is the one that
        // tells, before the frame is decoded, that it does not come too late.
        play(playback, frame(7), SENDER_T0 + 1060 * MS, now);
        assertEquals("0x48000 7x480", output.runs());
        assertEquals(List.of(0L, 0L, 9600L, 19200L, 28800L, 38400L), askedAt);
    }

    @Test public void beforeTheFirstSoundSilenceKeepsTheOutputGoingUntilItReportsItsLatency()
            throws Exception {
        measureClock();
        output.plays(now, 100 * MS);
        AudioPlayback playback = playback(new FakeDecoder());
        for (int i = 0; i < 30; i++) {
            tick();
            playback.idle();
        }
        // 40 ms ahead at once, then 10 ms each time 10 ms were played. The first frame is
        // presented 100 ms after it was taken: the report at the twelfth look gives the
        // latency, and the silence stops there.
        assertEquals(1920 + 11 * 480, output.written.size());
    }

    @Test public void aDelayRaisedAtTheFirstSoundPlacesThatSoundOnTheNewDeadline()
            throws Exception {
        measureClock();
        output.plays(now, 100 * MS);
        AudioPlayback playback = playback(new FakeDecoder());
        // The output reports 100 ms of latency during the silence, then runs dry.
        prime(playback);
        int primed = output.written.size();
        // Frames reach the output 20 ms after their sender time: this sender left no margin
        // of its own. Three frames do not tell yet how its sound comes; they are late on a
        // delay of zero and left out.
        for (int i = 1; i <= 3; i++) {
            play(playback, frame(i), senderTime(now - 20 * MS), now);
            tick();
        }
        assertEquals(0, delay.currentNs());
        assertEquals(primed, output.written.size());
        // The fourth does, each having come on its own: with 100 ms of latency and 40 ms of
        // room the delay must be 160 ms, and it is raised without waiting any longer.
        play(playback, frame(4), senderTime(now - 20 * MS), now);
        assertEquals(160 * MS, delay.currentNs());
        // Due in 140 ms on an output that needs 100: 40 ms of silence first. The pictures
        // use the raised delay from now on, and so does this sound.
        output.written.subList(0, primed).clear();
        assertEquals("0x1920 4x480", output.runs());
    }

    @Test public void aDelayRaisedDuringTheStreamPlacesTheSoundAfreshInsteadOfChasingIt()
            throws Exception {
        measureClock();
        output.plays(now, 100 * MS);
        AudioPlayback playback = playback(new FakeDecoder());
        // Frames come 90 ms before their sender time. The first is placed on a guess of
        // 60 ms for the output: 30 ms of silence before it.
        play(playback, frame(1), senderTime(now + 90 * MS), now);
        for (int i = 2; i <= 25; i++) {
            tick();
            play(playback, frame(i), senderTime(now + 90 * MS), now);
        }
        assertEquals(0, delay.currentNs());
        // A quarter of a second in, the output is measured: 100 ms, more than the 90 ms the
        // sender left. The delay goes to -90 + 100 + 40 = 50 ms, and the next sound, heard
        // 130 ms after it came, is then 10 ms early for it.
        tick();
        play(playback, frame(26), senderTime(now + 90 * MS), now);
        assertEquals(50 * MS, delay.currentNs());
        String runs = output.runs();
        assertEquals("25x480 0x480 26x480", runs.substring(runs.indexOf("25x480")));
        assertEquals(1.0, output.speed, 0);
    }

    /** Lets the output report its latency over silence, before any sound. */
    private void prime(AudioPlayback playback) throws AudioOutputException {
        for (int i = 0; i < 30; i++) {
            tick();
            playback.idle();
        }
    }

    /** Frames come one every ten milliseconds, each stamped {@code leadNs} ahead. */
    private void playSteadily(AudioPlayback playback, int frames, long leadNs)
            throws AudioOutputException {
        for (int i = 0; i < frames; i++) {
            tick();
            play(playback, frame(i % 100 + 1), senderTime(now + leadNs), now);
        }
    }

    /**
     * Nothing is handed over for {@code heldNs}, then every frame the sender stamped in the
     * meantime comes at once.
     */
    private void playHeldUp(AudioPlayback playback, long heldNs, long leadNs)
            throws AudioOutputException {
        long from = now;
        for (long passed = 0; passed < heldNs; passed += FRAME_NS) tick();
        for (long sent = from + FRAME_NS; sent <= now; sent += FRAME_NS) {
            play(playback, frame(101), senderTime(sent + leadNs), now, sent + FRAME_NS <= now);
        }
    }

    /**
     * A Mac that mirrors its screen, on a device that stalls: sound stamped 160 ms ahead on
     * an output that takes 80 ms, four seconds of it, then nothing for {@code heldNs} and
     * all of that sound at once, then ten seconds as before.
     */
    private void stallFor(long heldNs) throws AudioOutputException {
        measureClock();
        output.plays(now, 80 * MS);
        AudioPlayback playback = playback(new FakeDecoder());
        prime(playback);
        playSteadily(playback, 400, 160 * MS);
        assertEquals(0, delay.currentNs());
        playHeldUp(playback, heldNs, 160 * MS);
        playSteadily(playback, 1000, 160 * MS);
    }

    @Test public void soundHeldUpForASecondAndAHalfDoesNotRaiseTheDelay() throws Exception {
        stallFor(1500 * MS);
        // The stall is over and the sound comes as before: nothing was measured that a
        // longer delay would cure.
        assertEquals(0, delay.currentNs());
    }

    @Test public void soundHeldUpForThreeSecondsDoesNotRaiseTheDelay() throws Exception {
        stallFor(3000 * MS);
        assertEquals(0, delay.currentNs());
    }

    @Test public void aFirstSecondOfSoundHandedOverAtOnceDoesNotRaiseTheDelay() throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        AudioPlayback playback = playback(new FakeDecoder());
        prime(playback);
        // The sender says when its samples are due a second after the first of them: that
        // second of sound waited in the receiver and comes at once, most of it past its
        // deadline. What follows comes 160 ms ahead, one frame at a time.
        playHeldUp(playback, 1000 * MS, 160 * MS);
        playSteadily(playback, 1500, 160 * MS);
        assertEquals(0, delay.currentNs());
    }

    @Test public void soundThatKeepsComingLateRaisesTheDelayOnceThatLasted() throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        AudioPlayback playback = playback(new FakeDecoder());
        prime(playback);
        playHeldUp(playback, 1000 * MS, 160 * MS);
        playSteadily(playback, 400, 160 * MS);
        assertEquals(0, delay.currentNs());
        // The network now takes 100 ms more for every frame: 60 ms ahead on an output that
        // takes 80 ms. A second of that is not yet the usual case.
        playSteadily(playback, 100, 60 * MS);
        assertEquals(0, delay.currentNs());
        // Four seconds are: -60 + 80 + 40 ms of room.
        playSteadily(playback, 300, 60 * MS);
        assertEquals(60 * MS, delay.currentNs());
    }

    @Test public void aRaiseForThePicturesCoversTheSoundOnceItsNeedIsKnown() throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        AudioPlayback playback = playback(new FakeDecoder());
        prime(playback);
        playHeldUp(playback, 1000 * MS, 160 * MS);
        playSteadily(playback, 400, 160 * MS);
        // The sound now comes 40 ms ahead on an output that takes 80 ms. A second of that
        // is not the usual case yet: a raise for the pictures is that raise alone.
        playSteadily(playback, 100, 40 * MS);
        assertTrue(delay.requireForVideo(1 * MS));
        assertEquals(30 * MS, delay.currentNs());
        // After another second it is, though not for long enough to raise the delay for
        // the sound. A raise for the pictures, which ask for 60 ms, now goes to the
        // -40 + 80 + 40 ms the sound needs.
        playSteadily(playback, 100, 40 * MS);
        assertEquals(30 * MS, delay.currentNs());
        assertTrue(delay.requireForVideo(1 * MS));
        assertEquals(80 * MS, delay.currentNs());
        playSteadily(playback, 1000, 40 * MS);
        assertEquals(80 * MS, delay.currentNs());
    }

    @Test public void aBurstOfSoundAtTheStartTellsNothingOfWhatTheSoundNeeds() throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        AudioPlayback playback = playback(new FakeDecoder());
        prime(playback);
        // 400 ms of sound that waited come at once, the first of it 240 ms after its
        // sender time. That is not the way the sound comes: a raise for the pictures made
        // then does not go to the 360 ms such sound would need.
        playHeldUp(playback, 400 * MS, 160 * MS);
        assertTrue(delay.requireForVideo(1 * MS));
        assertEquals(30 * MS, delay.currentNs());
    }

    @Test public void aJumpOfTheStreamTakesBackWhatTheSoundToldItNeeds() throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        AudioPlayback playback = playback(new FakeDecoder());
        prime(playback);
        playHeldUp(playback, 1000 * MS, 160 * MS);
        playSteadily(playback, 400, 160 * MS);
        playSteadily(playback, 200, 40 * MS);
        // The sender goes elsewhere in its sound, which comes 160 ms ahead from there.
        nextPosition += 10 * FRAME;
        playSteadily(playback, 1, 160 * MS);
        assertTrue(delay.requireForVideo(1 * MS));
        assertEquals(30 * MS, delay.currentNs());
    }

    @Test public void soundHandedOverLaterThanAnyDelayReachesDoesNotRaiseIt() throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        AudioPlayback playback = playback(new FakeDecoder());
        prime(playback);
        playSteadily(playback, 400, 160 * MS);
        // A network choked for five seconds: every frame comes 740 ms after its sender
        // time. The maximum would not have one of them heard on time.
        playSteadily(playback, 500, -740 * MS);
        assertEquals(0, delay.currentNs());
        playSteadily(playback, 1000, 160 * MS);
        assertEquals(0, delay.currentNs());
    }

    /**
     * Sound stamped 160 ms ahead starts on an output that was not measured yet, taken to need
     * 60 ms, and that needs {@code outputLatencyNs}.
     *
     * @return how long after its deadline the frame that comes 600 ms in is heard
     */
    private long errorAfterAStartOnAGuess(long outputLatencyNs) throws AudioOutputException {
        measureClock();
        output.plays(now, outputLatencyNs);
        AudioPlayback playback = playback(new FakeDecoder());
        long dueNs = 0;
        for (int i = 1; i <= 100; i++) {
            tick();
            play(playback, frame(i), senderTime(now + 160 * MS), now);
            if (i == 60) dueNs = now + 160 * MS;
        }
        assertEquals(0, delay.currentNs());
        return output.heardAtNs(60) - dueNs;
    }

    @Test public void soundPlacedLateOnAGuessOfTheOutputIsPlacedAgainOnItsFirstReport()
            throws Exception {
        // The first sound is heard 40 ms late: too little to be realigned, and seconds to
        // make up at half a percent. The first report of the output shows it, a quarter of
        // a second in, and 40 ms of sound are left out there.
        assertEquals(0, errorAfterAStartOnAGuess(100 * MS), 5 * MS);
        assertEquals(1.0, output.speed, 0);
    }

    @Test public void soundPlacedEarlyOnAGuessOfTheOutputIsPlacedAgainOnItsFirstReport()
            throws Exception {
        // Heard 40 ms early: 40 ms of silence put it back.
        assertEquals(0, errorAfterAStartOnAGuess(20 * MS), 5 * MS);
        assertEquals(1.0, output.speed, 0);
    }

    @Test public void soundPlacedOnAnOutputThatRanDryIsPlacedAgainOnItsNextReport()
            throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        AudioPlayback playback = playback(new FakeDecoder());
        prime(playback);
        playSteadily(playback, 300, 160 * MS);
        // The device stalls for three seconds and a half: the output runs dry, and what it
        // last reported is too old to tell anything. It starts again taking 40 ms where it
        // took 80: the sound placed on the latency remembered is heard 40 ms early.
        playHeldUp(playback, 3_500 * MS, 160 * MS);
        output.plays(now, 40 * MS);
        playSteadily(playback, 150, 160 * MS);
        tick();
        play(playback, frame(125), senderTime(now + 160 * MS), now);
        long dueNs = now + 160 * MS;
        playSteadily(playback, 40, 160 * MS);
        // The first report of the output after that shows it, and silence puts it back.
        assertEquals(0, output.heardAtNs(125) - dueNs, 5 * MS);
        assertEquals(0, delay.currentNs());
    }

    @Test public void aDelayRaisedForThePicturesPlacesTheSoundAfreshToo() throws Exception {
        measureClock();
        AudioPlayback playback = playback(new FakeDecoder());
        // Stamped 100 ms ahead on an output taken to need 60 ms: 40 ms of silence first.
        play(playback, frame(1), SENDER_T0 + 100 * MS, now);
        play(playback, frame(2), SENDER_T0 + 100 * MS + FRAME_NS, now);
        assertEquals("0x1920 1x480 2x480", output.runs());
        // The decoder of the pictures cannot make their deadlines: they move 30 ms later,
        // and the sound moves with them at once, by 30 ms of silence.
        delay.requireForVideo(10 * MS);
        assertEquals(30 * MS, delay.currentNs());
        play(playback, frame(3), SENDER_T0 + 100 * MS + 2 * FRAME_NS, now);
        assertEquals("0x1920 1x480 2x480 0x1440 3x480", output.runs());
        assertEquals(1.0, output.speed, 0);
    }

    /**
     * Sound stamped 160 ms ahead on an output that takes 80 ms, then four seconds of it only
     * 60 ms ahead: the delay is raised to -60 + 80 + 40 = 60 ms.
     */
    private AudioPlayback raisedForLateSound() throws AudioOutputException {
        measureClock();
        output.plays(now, 80 * MS);
        AudioPlayback playback = playback(new FakeDecoder());
        prime(playback);
        playSteadily(playback, 400, 160 * MS);
        playSteadily(playback, 400, 60 * MS);
        assertEquals(60 * MS, delay.currentNs());
        return playback;
    }

    /** How long after its deadline the next frame, stamped 160 ms ahead, is heard. */
    private long errorOfTheNextFrame(AudioPlayback playback) throws AudioOutputException {
        tick();
        play(playback, frame(125), senderTime(now + 160 * MS), now);
        long dueNs = now + 160 * MS + delay.currentNs();
        playSteadily(playback, 40, 160 * MS);
        return output.heardAtNs(125) - dueNs;
    }

    @Test public void soundInTimeAgainLetsTheDelayGoBackOneStepAtATime() throws Exception {
        AudioPlayback playback = raisedForLateSound();
        // The sound comes 160 ms ahead again. The late slices are all but out of the three
        // seconds kept after 2.6 s, and the room must then last ten seconds.
        playSteadily(playback, 1250, 160 * MS);
        assertEquals(60 * MS, delay.currentNs());
        playSteadily(playback, 20, 160 * MS);
        assertEquals(50 * MS, delay.currentNs());
        // Then a step every four seconds.
        for (int step = 4; step >= 0; step--) {
            playSteadily(playback, 380, 160 * MS);
            assertEquals((step + 1) * 10 * MS, delay.currentNs());
            playSteadily(playback, 20, 160 * MS);
            assertEquals(step * 10 * MS, delay.currentNs());
        }
        playSteadily(playback, 1000, 160 * MS);
        assertEquals(0, delay.currentNs());
        assertEquals(0, errorOfTheNextFrame(playback), 5 * MS);
    }

    @Test public void theSoundFollowsAStepTakenBackByItsSpeedAndLosesNothing() throws Exception {
        AudioPlayback playback = raisedForLateSound();
        playSteadily(playback, 1250, 160 * MS);
        int before = output.written.size();
        assertEquals(1.0, output.speed, 0);
        output.fastestSpeed = 1.0;
        // The six steps back to no delay, 26 seconds of sound.
        playSteadily(playback, 2600, 160 * MS);
        assertEquals(0, delay.currentNs());
        // Every frame was written whole, with no silence in between: nothing was cut out
        // of the sound and nothing put into it.
        List<Short> since = output.written.subList(before, output.written.size());
        assertEquals(2600 * FRAME, since.size());
        assertEquals(-1, since.indexOf((short) 0));
        // It caught up with its deadlines half a percent faster.
        assertEquals(AudioSyncPolicy.FAST_SPEED, output.fastestSpeed, 0);
        assertEquals(1.0, output.speed, 0);
        assertEquals(0, errorOfTheNextFrame(playback), 5 * MS);
    }

    @Test public void onAnOutputOfOneSpeedTheSoundIsPlacedAfreshAfterAStepTakenBack()
            throws Exception {
        AudioPlayback playback = raisedForLateSound();
        output.refusesSpeed = true;
        playSteadily(playback, 1250 + 2600 + 400, 160 * MS);
        assertEquals(0, delay.currentNs());
        // It could not catch up, and six steps would have left it 60 ms behind the pictures.
        assertEquals(0, errorOfTheNextFrame(playback), 5 * MS);
    }

    @Test public void theSoundKeepsADelayRaisedForThePicturesUntilTheyGiveItBack()
            throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        AudioPlayback playback = playback(new FakeDecoder());
        prime(playback);
        playSteadily(playback, 300, 160 * MS);
        delay.requireForVideo(10 * MS);
        assertEquals(30 * MS, delay.currentNs());
        // The sound has all the room it wants, for half a minute; the pictures do not.
        playSteadily(playback, 3000, 160 * MS);
        assertEquals(30 * MS, delay.currentNs());
        // The pictures tell that they need no more. The sound had told so already.
        assertTrue(delay.giveBack(PlaybackDelay.Medium.PICTURES, -40 * MS, now));
        assertEquals(20 * MS, delay.currentNs());
        playSteadily(playback, 1200, 160 * MS);
        assertEquals(0, delay.currentNs());
        assertEquals(0, errorOfTheNextFrame(playback), 5 * MS);
    }

    @Test public void soundThatComesLateAgainTakesBackTheWordItGave() throws Exception {
        AudioPlayback playback = raisedForLateSound();
        // In time for long enough to take a step back, and to tell the delay so.
        playSteadily(playback, 1270, 160 * MS);
        assertEquals(50 * MS, delay.currentNs());
        // The sender goes elsewhere in its sound, and what comes from there is only 30 ms
        // ahead: too little for the output, though two frames are not yet a need that
        // lasts. The pictures have room and the step before is old enough, but the delay
        // is not theirs to take back on the word the sound gave before.
        nextPosition += 10 * FRAME;
        playSteadily(playback, 2, 30 * MS);
        assertEquals(50 * MS, delay.currentNs());
        assertFalse(delay.giveBack(PlaybackDelay.Medium.PICTURES, -40 * MS,
                now + PlaybackDelay.LOWER_INTERVAL_NS));
        assertEquals(50 * MS, delay.currentNs());
    }

    @Test public void soundThatPausesGivesNothingBack() throws Exception {
        AudioPlayback playback = raisedForLateSound();
        // Nine seconds of sound in time, then a minute without any: no frame, no look.
        playSteadily(playback, 900, 160 * MS);
        for (int i = 0; i < 6000; i++) {
            tick();
            playback.idle();
        }
        assertEquals(60 * MS, delay.currentNs());
    }

    /**
     * Frames come one every ten milliseconds, stamped 166 ms ahead, as an iPhone mirroring
     * its screen sends them, and the pictures, which have room, tell the delay so at each
     * one. While {@code stalling}, the output takes nothing for 100 ms out of every 400, as
     * a device too busy to play in time.
     */
    private void playMirroredSound(AudioPlayback playback, int frames, boolean stalling)
            throws AudioOutputException {
        for (int i = 0; i < frames; i++) {
            if (stalling && (now - T0) % (400 * MS) == 0) output.stalledUntilNs = now + 100 * MS;
            tick();
            play(playback, frame(i % 100 + 1), senderTime(now + 166 * MS), now);
            delay.giveBack(PlaybackDelay.Medium.PICTURES, 0, now);
        }
    }

    @Test public void soundCutForBeingLateAtTheOutputHoldsTheDelayWithoutRaisingIt()
            throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        AudioPlayback playback = playback(new FakeDecoder());
        prime(playback);
        // The pictures needed 70 ms at the start of the session, and have room since.
        assertTrue(delay.requireForLatePictures(50 * MS, 0));
        assertEquals(70 * MS, delay.currentNs());
        playMirroredSound(playback, 400, false);
        assertEquals(70 * MS, delay.currentNs());
        // For a minute the output loses a quarter of its time, as on 17 November at 17:07.
        // The sound is handed over 166 ms ahead: it had all the time a delay can give, and
        // a longer one would not have it on time. But a sound cut every second has no room
        // to give back: the delay is held where it is, neither lowered nor raised.
        for (int second = 1; second <= 60; second++) {
            playMirroredSound(playback, 100, true);
            assertEquals("After " + second + " s of trouble", 70 * MS, delay.currentNs());
        }
        // What was cut is what the output lost, less what the speed made up.
        assertEquals(15_000, counted("cut_ms"), 500);
        assertTrue(counted("late_at_output") > 0);
        assertTrue(log.lines.toString(), linesStartingWith("Sound is late at the output") > 0);
        assertEquals(0, linesStartingWith("Playback delay"));
        // Once the output plays in time again, the room counts from the last cut.
        playMirroredSound(playback, 900, false);
        assertEquals(70 * MS, delay.currentNs());
        playMirroredSound(playback, 300, false);
        assertEquals(60 * MS, delay.currentNs());
    }

    @Test public void soundTheNetworkKeepsHoldingUpHoldsTheDelayWithoutRaisingIt()
            throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        AudioPlayback playback = playback(new FakeDecoder());
        prime(playback);
        assertTrue(delay.requireForLatePictures(50 * MS, 0));
        playMirroredSound(playback, 400, false);
        // For two minutes the network holds the sound back 300 ms every two seconds, then
        // hands it all over at once: what came too late is cut. A longer delay would have
        // had it on time, but no raise is made for it; nor is the delay taken back while
        // the sound is cut, and each hold-up cuts no more than the first.
        for (int i = 1; i <= 60; i++) {
            playHeldUp(playback, 300 * MS, 166 * MS);
            playMirroredSound(playback, 170, false);
            assertEquals("After " + i + " hold-ups", 70 * MS, delay.currentNs());
        }
        String line = stats.report(delay.currentNs());
        assertEquals(line, 60, counted("realigned"));
        assertEquals(line, 60 * 134, counted("cut_ms"));
        assertEquals(0, linesStartingWith("Playback delay"));
        // The network was late, not the output.
        assertEquals(line, 0, counted("late_at_output"));
    }

    @Test public void soundRealignedForComingEarlyHoldsNothing() throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        AudioPlayback playback = playback(new FakeDecoder());
        prime(playback);
        assertTrue(delay.requireForLatePictures(50 * MS, 0));
        playMirroredSound(playback, 500, false);
        // The sender stamps what follows 100 ms later than before: the sound is realigned
        // for coming early, with silence, and none of it is cut. The step is taken back ten
        // seconds after the sound began, as if nothing had happened.
        for (int i = 500; i < 1000; i++) {
            assertEquals("frame " + i, 70 * MS, delay.currentNs());
            tick();
            play(playback, frame(i % 100 + 1), senderTime(now + 266 * MS), now);
            delay.giveBack(PlaybackDelay.Medium.PICTURES, 0, now);
        }
        assertEquals(60 * MS, delay.currentNs());
        String line = stats.report(delay.currentNs());
        assertEquals(line, 1, counted("realigned"));
        assertEquals(line, 0, counted("cut_ms"));
        assertEquals(line, 100, counted("added_ms"));
    }

    @Test public void soundCutOnAnOutputThatReportsNothingLeavesThePicturesToGiveTheDelayBack()
            throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        output.reportsNothing = true;
        AudioPlayback playback = playback(new FakeDecoder());
        prime(playback);
        // The output never tells when it presents a frame: the sound tells the delay nothing,
        // and the pictures alone give back what they had it raised to.
        assertTrue(delay.requireForLatePictures(50 * MS, 0));
        for (int i = 0; i < 100; i++) {
            tick();
            play(playback, frame(i % 100 + 1), senderTime(now + 166 * MS), now);
        }
        // Once, the output takes nothing for 200 ms: the sound is cut for it.
        output.stalledUntilNs = now + 200 * MS;
        for (int i = 0; i < 100; i++) {
            tick();
            play(playback, frame(i % 100 + 1), senderTime(now + 166 * MS), now);
        }
        assertTrue(stats.report(delay.currentNs()), counted("cut_ms") > 0);
        assertEquals(70 * MS, delay.currentNs());
        // Whether that sound was handed over in time is not known: it is not counted as late
        // at the output.
        assertEquals(0, counted("late_at_output"));
        assertEquals(0, linesStartingWith("Sound is late at the output"));
        // A cut the sound cannot take back holds nothing: the pictures, which have room,
        // give the delay back a step at a time as they did before the cut.
        playMirroredSound(playback, 1700, false);
        assertEquals(20 * MS, delay.currentNs());
    }

    @Test public void soundThatFallsSilentAfterACutHoldsTheDelayUntilItComesBack()
            throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        AudioPlayback playback = playback(new FakeDecoder());
        prime(playback);
        assertTrue(delay.requireForLatePictures(50 * MS, 0));
        playMirroredSound(playback, 1200, false);
        assertEquals(60 * MS, delay.currentNs());
        // The output takes nothing for 150 ms: the sound is cut for it, then the sender
        // sends no more sound for a minute, the stream still open.
        output.stalledUntilNs = now + 150 * MS;
        playMirroredSound(playback, 150, false);
        assertTrue(stats.report(delay.currentNs()), counted("cut_ms") > 0);
        // Its room is counted in the sound it hands over: while there is none, the cut
        // holds the delay, however long the pictures have room.
        for (int i = 0; i < 6_000; i++) {
            tick();
            playback.idle();
            delay.giveBack(PlaybackDelay.Medium.PICTURES, 0, now);
        }
        assertEquals(60 * MS, delay.currentNs());
        // The sound comes back: a step is taken back once it has had room for ten seconds.
        nextPosition += 6_000 * FRAME;
        playMirroredSound(playback, 900, false);
        assertEquals(60 * MS, delay.currentNs());
        playMirroredSound(playback, 300, false);
        assertEquals(50 * MS, delay.currentNs());
    }

    @Test public void aJoltAloneRaisesNothingAndPutsTheNextStepOffForTenSeconds()
            throws Exception {
        AudioPlayback playback = raisedForLateSound();
        playSteadily(playback, 1000, 160 * MS);
        long realigned = counted("realigned");
        int raises = linesStartingWith("Playback delay raised");
        // The output takes nothing for 150 ms, a few seconds before a step would have been
        // taken back (see soundInTimeAgainLetsTheDelayGoBackOneStepAtATime). The sound is
        // cut for it: the step waits for ten seconds of room after that.
        output.stalledUntilNs = now + 150 * MS;
        playSteadily(playback, 270, 160 * MS);
        assertEquals(60 * MS, delay.currentNs());
        assertEquals(realigned + 1, counted("realigned"));
        playSteadily(playback, 700, 160 * MS);
        assertEquals(60 * MS, delay.currentNs());
        playSteadily(playback, 300, 160 * MS);
        assertEquals(50 * MS, delay.currentNs());
        // The network holds the sound back 300 ms, once: it is cut, and nothing is raised.
        playHeldUp(playback, 300 * MS, 160 * MS);
        playSteadily(playback, 500, 160 * MS);
        assertEquals(50 * MS, delay.currentNs());
        assertEquals(realigned + 2, counted("realigned"));
        assertEquals(raises, linesStartingWith("Playback delay raised"));
    }

    @Test public void soundRealignedForComingTooLateIsNotLateAtTheOutput() throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        AudioPlayback playback = playback(new FakeDecoder());
        prime(playback);
        assertTrue(delay.requireForLatePictures(80 * MS, 0));
        assertEquals(100 * MS, delay.currentNs());
        playSteadily(playback, 400, 166 * MS);
        // The network holds the sound back 266 ms, then hands over the next frame on its own,
        // 90 ms after its sender time, and the rest at the next instant. The frame that came
        // alone is not left out: it is measured late, and realigned. With 80 ms for the output
        // it would have been late on 100 ms whatever the output did.
        long sentNs = now + FRAME_NS + 166 * MS;
        for (int i = 0; i < 26; i++) tick();
        play(playback, frame(1), senderTime(sentNs), now);
        tick();
        for (sentNs += FRAME_NS; sentNs <= now + 166 * MS; sentNs += FRAME_NS) {
            play(playback, frame(101), senderTime(sentNs), now, sentNs < now + 166 * MS);
        }
        playSteadily(playback, 100, 166 * MS);
        String line = stats.report(delay.currentNs()) + " " + log.lines;
        assertTrue(line, counted("realigned") >= 1);
        assertEquals(line, 0, counted("late_at_output"));
    }

    @Test public void soundHeldUpByTheDecoderIsLateAtTheOutputThoughHandedOverInTime()
            throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        SlowDecoder decoder = new SlowDecoder();
        AudioPlayback playback = playback(decoder);
        prime(playback);
        assertTrue(delay.requireForLatePictures(50 * MS, 0));
        playMirroredSound(playback, 400, false);
        // The decoder takes 150 ms over one frame, handed over 166 ms ahead. It was handed
        // over in time: when it was handed over tells so, not when it was measured.
        decoder.costNs = 150 * MS;
        tick();
        play(playback, frame(1), senderTime(now + 166 * MS), now);
        decoder.costNs = 0;
        playMirroredSound(playback, 300, false);
        String line = stats.report(delay.currentNs()) + " " + log.lines;
        assertTrue(line, counted("realigned") >= 1);
        assertEquals(line, 1, counted("late_at_output"));
    }

    @Test public void soundPlacedAfreshLateIsNotLateAtTheOutput() throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        AudioPlayback playback = playback(new FakeDecoder());
        prime(playback);
        assertTrue(delay.requireForLatePictures(50 * MS, 0));
        playMirroredSound(playback, 400, false);
        // The stream jumps: what follows is placed afresh, and measured next a second later.
        nextPosition += 10 * FRAME;
        playMirroredSound(playback, 10, false);
        // The output takes nothing for 150 ms, and the stream jumps again before that second
        // is over: the sound after the jump is placed afresh 150 ms late. It is cut, but no
        // sound that was placed was cut for being late.
        output.stalledUntilNs = now + 150 * MS;
        playMirroredSound(playback, 30, false);
        nextPosition += 10 * FRAME;
        playMirroredSound(playback, 300, false);
        String line = stats.report(delay.currentNs()) + " " + log.lines;
        assertEquals(line, 150, counted("cut_ms"));
        assertEquals(line, 0, counted("late_at_output"));
        assertEquals(line, 0, linesStartingWith("Sound is late at the output"));
    }

    @Test public void soundWhoseDeadlineAClockStepBroughtForwardIsCountedLateAtTheOutput()
            throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        AudioPlayback playback = playback(new FakeDecoder());
        prime(playback);
        assertTrue(delay.requireForLatePictures(80 * MS, 0));
        assertEquals(100 * MS, delay.currentNs());
        playMirroredSound(playback, 400, false);
        assertEquals(0, counted("late_at_output"));
        // The estimate of the sender's clock steps by 100 ms: the deadlines of the sound,
        // stamped as before, come 100 ms sooner. Neither the output nor this device lost
        // any time, but the sound was handed over in time for the deadline it has now, and
        // the realignment is counted as late at the output all the same.
        clock.onExchange(now, senderTime(now) + 100 * MS, senderTime(now) + 100 * MS, now);
        playMirroredSound(playback, 300, false);
        String line = stats.report(delay.currentNs()) + " " + log.lines;
        assertEquals(line, 1, linesStartingWith("Audio realigned: it was 100 ms off"));
        assertEquals(line, 1, counted("late_at_output"));
    }

    @Test public void soundOnTimeTellsOfNoLatenessAtTheOutput() throws Exception {
        AudioPlayback playback = raisedForLateSound();
        playSteadily(playback, 3900, 160 * MS);
        assertEquals(0, delay.currentNs());
        assertEquals(0, counted("late_at_output"));
        assertEquals(0, linesStartingWith("Sound is late at the output"));
    }

    /** A session that opened no pictures: music, or the sound of a video sent alone. */
    private void soundAlone() {
        delay.reset();
        assertFalse(delay.hasPictures());
    }

    @Test public void musicSentFarAheadAndCutAtTheOutputLeavesTheDelayAlone() throws Exception {
        // The sound of a mirrored screen, which the pictures keep within 60 ms.
        AudioPlayback playback = onAnOutputThatHolds80Ms();
        // A phone that plays its music sends it 1.75 s ahead; the output stalls 150 ms under
        // it. No delay would have that sound on time: it stays at none, and the sound is
        // counted as cut as it ever was, and as late at the output.
        long fromNs = now + FRAME_NS;
        playAsTheyCanBeTaken(playback, fromNs, fromNs + 4_000 * MS, 1_750 * MS, 7);
        output.stalledUntilNs = now + 150 * MS;
        playAsTheyCanBeTaken(playback, fromNs + 4_000 * MS, fromNs + 8_000 * MS, 1_750 * MS, 7);
        String line = stats.report(delay.currentNs());
        assertEquals(line, 0, delay.currentNs());
        assertEquals(line, 1, counted("realigned"));
        assertEquals(line, 150, counted("cut_ms"), 10);
        assertEquals(line, 1, counted("late_at_output"));
        assertEquals(log.lines.toString(), 0, linesStartingWith("Playback delay"));
    }

    @Test public void theLineTellsTheTimeAStalledOutputLostAndKeptTheWriterWaitingFor()
            throws Exception {
        AudioPlayback playback = onAnOutputThatHolds80Ms();
        long nextNs = stallUnderQueuedSound(playback, now + FRAME_NS, 150 * MS);
        // The output had its sound, took none of it for 150 ms, and kept each write waiting
        // meanwhile: it lost that time itself. What was cut to be on time again does not
        // make it up.
        String line = stats.report(delay.currentNs());
        assertEquals(line, 150, millis(line, "behind_ms"), 3);
        assertEquals(line, 150, millis(line, "error_max_ms"), 10);
        // That write waited for the stall, and for the room it would have waited for anyway.
        assertEquals(line, 160, millis(line, "write_wait_max_ms"), 3);
        assertEquals(line, 80, millis(line, "latency_ms"), 1);
        assertEquals(line, 0, counted("underruns"));
        assertEquals(log.lines.toString(), 1, linesStartingWith("Sound is late at the output"
                + " though it was handed over 420 ms sooner than it had to be, and the output"
                + " did not run dry since the look before: it lost that time itself"));
        // The next interval: on time all along, no write waited longer than the output takes
        // to make room for a frame, nothing lost since.
        playAsTheyCanBeTaken(playback, nextNs, nextNs + 4_000 * MS, 500 * MS, 7);
        line = stats.report(delay.currentNs());
        assertEquals(line, 150, millis(line, "behind_ms"), 3);
        assertEquals(line, 0, millis(line, "error_max_ms"), 2);
        assertEquals(line, 10, millis(line, "write_wait_max_ms"), 0.1);
    }

    @Test public void theTimeTheOutputLostIsNotMadeUpByPlayingFaster() throws Exception {
        AudioPlayback playback = onAnOutputThatHolds80Ms();
        // A stall of 30 ms: the speed makes it up, nothing is cut. The output plays faster
        // for six seconds, and the sound it takes lasts that much less: it lost 30 ms, and
        // no more.
        long fromNs = stallUnderQueuedSound(playback, now + FRAME_NS, 30 * MS);
        playAsTheyCanBeTaken(playback, fromNs, fromNs + 8_000 * MS, 500 * MS, 7);
        String line = stats.report(delay.currentNs());
        assertTrue(line, counted("speed_changes") >= 2);
        assertEquals(line, 0, counted("cut_ms"));
        assertEquals(line, 0, millis(line, "error_ms"), 2);
        assertEquals(line, 30, millis(line, "behind_ms"), 3);
    }

    @Test public void anOutputWhoseClockIsSlowLosesTimeSteadilyAndAStallStandsOutOfIt()
            throws Exception {
        soundAlone();
        // An output whose clock is 200 millionths slow: it never stops taking sound, and
        // loses 0.2 ms each second, a millisecond in the five seconds of a line.
        output.ppm = -200;
        AudioPlayback playback = onAnOutputThatHolds80Ms();
        long fromNs = now + FRAME_NS;
        double largestInInterval = 0;
        String line = "";
        for (int lines = 0; lines < 24; lines++) {
            playAsTheyCanBeTaken(playback, fromNs, fromNs + 5_000 * MS, 1_750 * MS, 7);
            fromNs += 5_000 * MS;
            line = stats.report(delay.currentNs());
            largestInInterval = Math.max(largestInInterval,
                    Math.abs(millis(line, "behind_interval_ms")));
        }
        // Two minutes: the total climbs by the slope of the clock, the interval stays small.
        assertEquals(line, 24, millis(line, "behind_ms"), 2);
        assertTrue(line, largestInInterval <= 1.5);
        assertEquals(line, 0, millis(line, "error_ms"), 5);
        // A stall of 77 ms is a step of the total, which the line of its interval shows alone.
        output.stalledUntilNs = now + 77 * MS;
        playAsTheyCanBeTaken(playback, fromNs, fromNs + 5_000 * MS, 1_750 * MS, 7);
        line = stats.report(delay.currentNs());
        assertEquals(line, 78, millis(line, "behind_interval_ms"), 2);
        assertEquals(line, 101, millis(line, "behind_ms"), 3);
        assertEquals(line, 0, counted("cut_ms"));
    }

    /** A field of a log line in milliseconds. */
    private static double millis(String line, String name) {
        Matcher field = Pattern.compile(" " + name + "=(-?[\\d.]+)").matcher(line);
        if (!field.find()) throw new AssertionError(name + " is not in: " + line);
        return Double.parseDouble(field.group(1));
    }

    @Test public void musicAloneSentFarAheadAndLateAtTheOutputIsNotCut() throws Exception {
        soundAlone();
        AudioPlayback playback = onAnOutputThatHolds80Ms();
        // The same stall under music alone: the speed makes it up, nothing is cut, and the
        // log still tells the sound was late at the output.
        long fromNs = now + FRAME_NS;
        playAsTheyCanBeTaken(playback, fromNs, fromNs + 4_000 * MS, 1_750 * MS, 7);
        output.stalledUntilNs = now + 150 * MS;
        playAsTheyCanBeTaken(playback, fromNs + 4_000 * MS, fromNs + 40_000 * MS, 1_750 * MS, 7);
        String line = stats.report(delay.currentNs());
        assertEquals(line, 0, delay.currentNs());
        assertEquals(line, 0, counted("realigned"));
        assertEquals(line, 0, counted("cut_ms"));
        assertEquals(line, 0, counted("left_out"));
        assertEquals(line, 0, counted("added_ms"));
        assertEquals(line, 1, counted("late_at_output"));
        assertEquals(log.lines.toString(), 1, linesStartingWith("Sound is late at the output"));
        assertEquals(1.005, output.fastestSpeed, 0);
        assertEquals(line, 0, millis(line, "error_ms"), 5);
    }

    /**
     * Music alone, 1.75 s ahead on an output that holds 80 ms: the output takes nothing for
     * {@code stalledNs} four seconds in, and the music goes on for {@code seconds} more.
     */
    private AudioPlayback stallUnderMusic(long stalledNs, int seconds) throws Exception {
        AudioPlayback playback = onAnOutputThatHolds80Ms();
        long fromNs = now + FRAME_NS;
        playAsTheyCanBeTaken(playback, fromNs, fromNs + 4_000 * MS, 1_750 * MS, 7);
        output.stalledUntilNs = now + stalledNs;
        playAsTheyCanBeTaken(playback, fromNs + 4_000 * MS, fromNs + (4 + seconds) * 1_000 * MS,
                1_750 * MS, 7);
        return playback;
    }

    @Test public void musicAlone77MsLateAtTheOutputIsMadeUpBySpeedWithin20Seconds()
            throws Exception {
        soundAlone();
        stallUnderMusic(77 * MS, 18);
        String line = stats.report(delay.currentNs());
        assertEquals(line, 0, counted("cut_ms"));
        assertEquals(line, 0, counted("left_out"));
        assertEquals(line, 0, counted("realigned"));
        // Faster, then normal again once on time.
        assertEquals(1.005, output.fastestSpeed, 0);
        assertEquals(1.0, output.speed, 0);
        assertEquals(line, 0, millis(line, "error_ms"), 5);
    }

    @Test public void musicAloneOnAnOutputOfOneSpeedIsRealignedAsBefore() throws Exception {
        soundAlone();
        // A television whose output plays at one speed: nothing would make the 77 ms up.
        output.refusesSpeed = true;
        stallUnderMusic(77 * MS, 10);
        String line = stats.report(delay.currentNs());
        assertEquals(line, 1, counted("realigned"));
        assertEquals(line, 77, counted("cut_ms"), 10);
        assertEquals(line, 0, millis(line, "error_ms"), 5);
    }

    @Test public void musicAlone450MsLateIsCutInStretches() throws Exception {
        soundAlone();
        stallUnderMusic(450 * MS, 10);
        String line = stats.report(delay.currentNs());
        assertEquals(line, 450, counted("cut_ms"), 10);
        assertEquals(line, 0, millis(line, "error_ms"), 5);
        assertEquals(log.lines.toString(), 1, linesStartingWith("Audio realigned: it was 45"));
    }

    @Test public void musicAloneEarlyBy77MsIsSlowedWithoutSilence() throws Exception {
        soundAlone();
        AudioPlayback playback = onAnOutputThatHolds80Ms();
        long fromNs = now + FRAME_NS;
        playAsTheyCanBeTaken(playback, fromNs, fromNs + 4_000 * MS, 1_750 * MS, 7);
        // The sender stamps what follows 77 ms later: it is early by that much.
        playAsTheyCanBeTaken(playback, fromNs + 4_000 * MS, fromNs + 24_000 * MS,
                1_750 * MS + 77 * MS, 7);
        String line = stats.report(delay.currentNs());
        assertEquals(line, 0, counted("added_ms"));
        assertEquals(line, 0, counted("realigned"));
        assertTrue(line, counted("speed_changes") >= 2);
        assertEquals(line, 0, millis(line, "error_ms"), 5);
    }

    @Test public void picturesOpenedDuringSoundAloneMakeTheRuleStrictAtTheNextMeasurement()
            throws Exception {
        soundAlone();
        AudioPlayback playback = onAnOutputThatHolds80Ms();
        long fromNs = now + FRAME_NS;
        playAsTheyCanBeTaken(playback, fromNs, fromNs + 4_000 * MS, 1_750 * MS, 7);
        output.stalledUntilNs = now + 150 * MS;
        playAsTheyCanBeTaken(playback, fromNs + 4_000 * MS, fromNs + 6_000 * MS, 1_750 * MS, 7);
        assertEquals(0, counted("cut_ms"));
        // The sender starts showing its screen while the sound is still 140 ms late.
        delay.picturesOpened();
        playAsTheyCanBeTaken(playback, fromNs + 6_000 * MS, fromNs + 7_100 * MS, 1_750 * MS, 7);
        String line = stats.report(delay.currentNs());
        assertEquals(line, 1, counted("realigned"));
        assertEquals(line, 140, counted("cut_ms"), 15);
    }

    /**
     * The audio output of the emulator on 19 November, from 9:22:08: how long it took
     * nothing, and when, in seconds from the start of the music.
     */
    private static final double[][] STALLS_OF_19_NOVEMBER = {
        {12.0, 77.6}, {36.8, 45.3}, {37.3, 52.8}, {38.3, 105.4}, {41.8, 60.0}, {46.8, 9.6},
        {48.5, 76.4}, {59.6, 67.3}, {61.8, 16.0},
    };

    /** Plays two minutes of music through the stalls of 19 November; the largest error. */
    private double throughTheStallsOf19November() throws Exception {
        AudioPlayback playback = onAnOutputThatHolds80Ms();
        long startNs = now + FRAME_NS;
        long fromNs = startNs;
        double largest = 0;
        for (double[] stall : STALLS_OF_19_NOVEMBER) {
            long atNs = startNs + Math.round(stall[0] * 1_000) * MS;
            playAsTheyCanBeTaken(playback, fromNs, atNs, 1_750 * MS, 7);
            output.stalledUntilNs = now + Math.round(stall[1] * 1_000_000);
            fromNs = atNs;
        }
        // To 70 s after the last stall.
        for (long untilNs = fromNs + 5_000 * MS; untilNs <= startNs + 131_800 * MS;
                untilNs += 5_000 * MS) {
            playAsTheyCanBeTaken(playback, fromNs, untilNs, 1_750 * MS, 7);
            fromNs = untilNs;
            String line = stats.report(delay.currentNs());
            if (line.contains("error_max_ms=") && !line.contains("error_max_ms=unknown")) {
                largest = Math.max(largest, millis(line, "error_max_ms"));
            }
        }
        return largest;
    }

    @Test public void theStallsOf19NovemberCutNothingOfMusicAlone() throws Exception {
        soundAlone();
        double largest = throughTheStallsOf19November();
        String line = stats.report(delay.currentNs());
        assertEquals(line, 0, counted("cut_ms"));
        assertEquals(line, 0, counted("realigned"));
        assertTrue(line + ", largest error " + largest, largest < 400);
        // On time again within 70 s of the last stall.
        assertEquals(line, 0, millis(line, "error_ms"), 5);
    }

    @Test public void theStallsOf19NovemberCutTheSoundOfAMirroredScreenFiveTimes()
            throws Exception {
        throughTheStallsOf19November();
        String line = stats.report(delay.currentNs());
        assertEquals(line, 5, counted("realigned"));
    }

    @Test public void aJumpOfTheStreamMakesTheRoomBeShownAgain() throws Exception {
        AudioPlayback playback = raisedForLateSound();
        playSteadily(playback, 1200, 160 * MS);
        // The sender goes elsewhere in its sound: what follows may come another way.
        nextPosition += 10 * FRAME;
        playSteadily(playback, 980, 160 * MS);
        assertEquals(60 * MS, delay.currentNs());
        playSteadily(playback, 40, 160 * MS);
        assertEquals(50 * MS, delay.currentNs());
    }

    @Test public void aJumpOfTheStreamPlacesWhatFollowsOnItsOwnDeadline() throws Exception {
        measureClock();
        AudioPlayback playback = playback(new FakeDecoder());
        play(playback, frame(1), SENDER_T0 + 100 * MS, now);
        play(playback, frame(2), SENDER_T0 + 100 * MS + FRAME_NS, now);
        assertEquals("0x1920 1x480 2x480", output.runs());
        // The sender goes half a second further in its sound, without a lost frame in
        // between: the next frame is due 500 ms after the place it would have had. It gets
        // there by silence, 200 ms at a time, and not a second later at the next look.
        nextPosition += RATE / 2;
        play(playback, frame(3), SENDER_T0 + 100 * MS + 2 * FRAME_NS + 500 * MS, now);
        assertEquals("0x1920 1x480 2x480 0x24000 3x480", output.runs());
        assertEquals(1, log.lines.size());
    }

    @Test public void aJumpBackLeavesOutTheSoundAlreadyDueAndNoMore() throws Exception {
        measureClock();
        AudioPlayback playback = playback(new FakeDecoder());
        play(playback, frame(1), SENDER_T0 + 100 * MS, now);
        play(playback, frame(2), SENDER_T0 + 100 * MS + FRAME_NS, now);
        // The sender starts its sound again from earlier on; until it says when these
        // samples are due, they look 300 ms late, and are left out.
        nextPosition -= RATE;
        for (int i = 3; i <= 5; i++) {
            play(playback, frame(i), SENDER_T0 - 200 * MS + i * FRAME_NS, now);
        }
        assertEquals("0x1920 1x480 2x480", output.runs());
        // It says so: the next frame is due where the stream is, right after frame 2.
        play(playback, frame(6), SENDER_T0 + 100 * MS + 2 * FRAME_NS, now);
        play(playback, frame(7), SENDER_T0 + 100 * MS + 3 * FRAME_NS, now);
        assertEquals("0x1920 1x480 2x480 6x480 7x480", output.runs());
    }

    @Test public void aFrameDueFurtherAheadThanSoundIsHeldForIsNotWaitedFor() throws Exception {
        measureClock();
        AudioPlayback playback = playback(new FakeDecoder());
        play(playback, frame(1), SENDER_T0 + 100 * MS, now);
        // A jump of ten minutes that no synchronisation has caught up with yet: these
        // frames would be ten minutes of silence. They are not played.
        nextPosition += 600L * RATE;
        play(playback, frame(2), SENDER_T0 + 600_000 * MS, now);
        play(playback, frame(3), SENDER_T0 + 600_000 * MS + FRAME_NS, now);
        assertEquals("0x1920 1x480", output.runs());
        // The sender says when they are due: 100 ms ahead, as before.
        play(playback, frame(4), SENDER_T0 + 100 * MS + FRAME_NS, now);
        assertEquals("0x1920 1x480 4x480", output.runs());
    }

    @Test public void anOutputThatTakesNothingForASecondIsOpenedAnew() throws Exception {
        measureClock();
        AudioPlayback playback = playback(new FakeDecoder());
        play(playback, frame(1), SENDER_T0 + 100 * MS, now);
        assertEquals("0x1920 1x480", output.runs());
        // The output stops playing with its buffer full: each write waits its 20 ms for
        // room and comes back with nothing.
        output.refusal = () -> now += 20 * MS;
        play(playback, frame(2), SENDER_T0 + 100 * MS + FRAME_NS, now);
        // A second after the first write that came back empty, it is replaced.
        assertEquals(1, output.reopened);
        assertEquals(T0 + 1_020 * MS, now);
        assertTrue(log.lines.toString(), log.lines.get(0).startsWith("The audio output took"));
        assertEquals(1, counted("reopened"));
        // The sound goes on in the new output, placed there as a first sound is: due in
        // 100 ms on an output taken to need 60, behind the 10 ms of the frame that was
        // being written.
        String before = output.runs();
        play(playback, frame(3), senderTime(now + 100 * MS), now);
        assertEquals(before + " 0x1440 3x480", output.runs());
    }

    @Test public void theUnderrunsOfAnOutputOpenedAnewAddToThoseOfTheOneBefore()
            throws Exception {
        measureClock();
        AudioPlayback playback = playback(new FakeDecoder());
        output.underrunCount = 3;
        play(playback, frame(1), SENDER_T0 + 100 * MS, now);
        // The output stops taking anything and is replaced by a new one, which counts its
        // own underruns from zero.
        output.refusal = () -> now += 20 * MS;
        play(playback, frame(2), SENDER_T0 + 100 * MS + FRAME_NS, now);
        assertEquals(1, output.reopened);
        output.underrunCount = 2;
        play(playback, frame(3), senderTime(now + 100 * MS), now);
        String counts = stats.report(0);
        assertTrue(counts, counts.contains(" underruns=5 "));
    }

    @Test public void underrunsAnOutputCountedSinceItWasLastLookedAtAreNotLostWithIt()
            throws Exception {
        measureClock();
        AudioPlayback playback = playback(new FakeDecoder());
        output.underrunCount = 3;
        play(playback, frame(1), SENDER_T0 + 100 * MS, now);
        // Two more since that look, then the output stops taking anything and is replaced.
        output.underrunCount = 5;
        output.refusal = () -> now += 20 * MS;
        play(playback, frame(2), SENDER_T0 + 100 * MS + FRAME_NS, now);
        assertEquals(1, output.reopened);
        // The new output counts its own from zero: by its first look, more than the old
        // one had.
        output.underrunCount = 6;
        play(playback, frame(3), senderTime(now + 100 * MS), now);
        assertEquals(11, counted("underruns"));
    }

    @Test public void aNewStreamOfTheSessionAddsToTheUnderrunsOfTheOneBefore() throws Exception {
        measureClock();
        output.underrunCount = 3;
        play(playback(new FakeDecoder()), frame(1), SENDER_T0 + 100 * MS, now);
        // The sender sets up its sound anew within the same session: a new player, on an
        // output of its own.
        FakeOutput second = new FakeOutput();
        second.underrunCount = 2;
        AudioPlayback next = new AudioPlayback(
                new AudioFormat(AudioFormat.Codec.PCM, RATE, 1, FRAME), clock, delay, stats, log,
                new FakeDecoder(), second, () -> now, () -> false, 0);
        play(next, frame(2), SENDER_T0 + 100 * MS, now);
        String counts = stats.report(0);
        assertTrue(counts, counts.contains(" underruns=5 "));
    }

    @Test public void anOutputThatStillTakesNothingOnceOpenedAnewIsGivenUp() throws Exception {
        measureClock();
        AudioPlayback playback = playback(new FakeDecoder());
        output.refusal = () -> now += 20 * MS;
        output.refusesWhenReopened = true;
        try {
            play(playback, frame(1), SENDER_T0 + 100 * MS, now);
            throw new AssertionError("The frame was written to an output that takes nothing");
        } catch (AudioOutputException givenUp) {
            assertEquals(1, output.reopened);
            assertEquals(T0 + 2_040 * MS, now);
        }
    }

    @Test public void theSilenceOfALostFrameComesAfterTheSoundOfTheFramesBeforeIt()
            throws Exception {
        measureClock();
        FakeDecoder decoder = new FakeDecoder();
        decoder.late = true;
        AudioPlayback playback = playback(decoder);
        long first = SENDER_T0 + 100 * MS;
        play(playback, frame(1), first, now);
        play(playback, frame(2), first + FRAME_NS, now);
        // The third frame never arrived, while the sound of the second is still in the
        // decoder: that sound must not be lost with it.
        play(playback, null, first + 2 * FRAME_NS, now);
        play(playback, frame(4), first + 3 * FRAME_NS, now);
        play(playback, frame(5), first + 4 * FRAME_NS, now);
        assertEquals("0x1920 1x480 2x480 0x480 4x480", output.runs());
    }

    @Test public void soundTheDecoderStillHoldsIsPlayedOnceTheStreamHasStopped()
            throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        TwoFramesBehindDecoder decoder = new TwoFramesBehindDecoder();
        AudioPlayback playback = playback(decoder);
        prime(playback);
        long lead = 400 * MS;
        for (int value = 1; value <= 5; value++) {
            tick();
            play(playback, frame(value), senderTime(now + lead), now);
        }
        assertEquals("1 1 1 0 0", framesOfSounds(1, 5));
        // The stream goes on as far as anyone knows: a frame may be 90 ms late on its way.
        for (int i = 0; i < 9; i++) {
            tick();
            playback.idle();
        }
        assertEquals(0, decoder.finished);
        assertEquals("1 1 1 0 0", framesOfSounds(1, 5));
        // A tenth of a second without a frame: the last two are not left in the decoder,
        // and they follow the third as if they had come out in their turn.
        tick();
        playback.idle();
        assertEquals(1, decoder.finished);
        assertEquals("1 1 1 1 1", framesOfSounds(1, 5));
        assertEquals(output.written.indexOf((short) 3) + 2 * FRAME,
                output.written.indexOf((short) 5));
        for (int i = 0; i < 60; i++) {
            tick();
            playback.idle();
        }
        assertEquals("told once for one stop", 1, decoder.finished);
        assertEquals("the fifth frame is heard two frames after the third",
                output.heardAtNs(3) + 2 * FRAME_NS, output.heardAtNs(5));
        // It was a pause: the sound goes on, each frame in its place, and stops again.
        nextPosition += 40 * FRAME;
        for (int value = 6; value <= 8; value++) {
            tick();
            play(playback, frame(value), senderTime(now + lead), now);
        }
        assertEquals("1 0 0", framesOfSounds(6, 8));
        for (int i = 0; i < 10; i++) {
            tick();
            playback.idle();
        }
        assertEquals(2, decoder.finished);
        assertEquals("1 1 1", framesOfSounds(6, 8));
        assertEquals(output.written.indexOf((short) 6) + 2 * FRAME,
                output.written.indexOf((short) 8));
        for (String line : log.lines) assertFalse(line, line.contains("gave no sound"));
    }

    /** How many frames of each value from {@code from} to {@code to} were written, in a line. */
    private String framesOfSounds(int from, int to) {
        StringBuilder counts = new StringBuilder();
        for (int value = from; value <= to; value++) {
            if (value > from) counts.append(' ');
            counts.append(framesOfSound(value));
        }
        return counts.toString();
    }

    @Test public void aDecoderThatHoldsNothingIsNotToldThatTheStreamStopped() throws Exception {
        measureClock();
        FakeDecoder decoder = new FakeDecoder();
        AudioPlayback playback = playback(decoder);
        for (int value = 1; value <= 3; value++) {
            play(playback, frame(value), senderTime(now + 400 * MS), now);
            tick();
        }
        for (int i = 0; i < 50; i++) {
            tick();
            playback.idle();
        }
        assertEquals(0, decoder.finished);
        assertTrue(output.runs(), output.runs().endsWith(" 1x480 2x480 3x480"));
    }

    @Test public void aLostFrameIsFilledAtOnceWhenTheDecoderHoldsNothing() throws Exception {
        measureClock();
        AudioPlayback playback = playback(new FakeDecoder());
        long first = SENDER_T0 + 100 * MS;
        play(playback, frame(1), first, now);
        play(playback, null, first + FRAME_NS, now);
        assertEquals("0x1920 1x480 0x480", output.runs());
        play(playback, null, first + 2 * FRAME_NS, now);
        play(playback, frame(4), first + 3 * FRAME_NS, now);
        assertEquals("0x1920 1x480 0x960 4x480", output.runs());
    }

    @Test public void aFrameTheDecoderGivesNothingForDoesNotHoldBackWhatFollows()
            throws Exception {
        measureClock();
        AudioDecoder swallowsTheFirst = new AudioDecoder() {
            private final FakeDecoder inner = new FakeDecoder();

            @Override public void decode(byte[] frame, long tag, Output output) {
                if (frame[0] != 1) inner.decode(frame, tag, output);
            }

            @Override public void reset() {}
            @Override public void release() {}
        };
        AudioPlayback playback = playback(swallowsTheFirst);
        long first = SENDER_T0 + 100 * MS;
        play(playback, frame(1), first, now);
        play(playback, null, first + FRAME_NS, now);
        assertEquals("", output.runs());
        // The third frame comes out: the first is given up, the silence of the second and
        // the sound of the third follow in their order. The third is due 20 ms after the
        // first would have been: 60 ms from now on a 60 ms output, less the 10 ms of the
        // silence that stands for the second frame.
        play(playback, frame(3), first + 2 * FRAME_NS, now);
        assertEquals("0x2880 3x480", output.runs());
    }

    /**
     * Frames stamped {@code leadNs} ahead are handed over one every ten milliseconds from
     * {@code fromNs} on, and taken as the thread of the player takes them: in their order,
     * each as soon as the one before is dealt with, however long that took.
     *
     * @return how many frames were handed over
     */
    private int playAsTheyCanBeTaken(AudioPlayback playback, long fromNs, long untilNs,
            long leadNs, int value) throws AudioOutputException {
        int taken = 0;
        long deliveredNs = fromNs;
        while (deliveredNs < untilNs) {
            if (deliveredNs > now) {
                now = deliveredNs;
                output.advance(now);
            }
            long nextNs = deliveredNs + FRAME_NS;
            play(playback, frame(value), senderTime(deliveredNs + leadNs), deliveredNs,
                    nextNs < untilNs && nextNs <= now);
            taken++;
            deliveredNs = nextNs;
        }
        return taken;
    }

    private int framesOfSound(int value) {
        int samples = 0;
        for (short sample : output.written) {
            if (sample == value) samples++;
        }
        return samples / FRAME;
    }

    /**
     * A phone that mirrors its screen, on a busy device: sound stamped 160 ms ahead on an
     * output that takes 80 ms, a second of it played, then the player is kept from its
     * frames for {@code stalledNs}, and from then on its decoder takes {@code decodeNs} for
     * each frame of 10 ms. Five seconds of sound, value 9, come during and after the stall.
     */
    private SlowDecoder stallThenDecodeSlowly(long stalledNs, long decodeNs)
            throws AudioOutputException {
        measureClock();
        output.plays(now, 80 * MS);
        SlowDecoder decoder = new SlowDecoder();
        AudioPlayback playback = playback(decoder);
        prime(playback);
        playSteadily(playback, 100, 160 * MS);
        long stalledAtNs = now + FRAME_NS;
        now += stalledNs;
        output.advance(now);
        decoder.costNs = decodeNs;
        decoder.decoded = 0;
        playAsTheyCanBeTaken(playback, stalledAtNs, stalledAtNs + 5_000 * MS, 160 * MS, 9);
        return decoder;
    }

    @Test public void soundTheDecoderTakesAsLongForAsItLastsIsPlayedAgainAfterAStall()
            throws Exception {
        // Half a second of sound waits when the player comes back, every frame of it past
        // its deadline, and decoding a frame takes as long as hearing one. Decoded before
        // they are left out, these frames would cost the half second they are late by, and
        // the frames behind them would then be as late: nothing would be played any more.
        SlowDecoder decoder = stallThenDecodeSlowly(500 * MS, FRAME_NS);
        // The 50 frames of the stall are lost, less the 160 ms they were ahead and more the
        // 80 ms of the output. The others are played, and none was decoded for nothing.
        int played = framesOfSound(9);
        assertTrue("Only " + played + " of 500 frames were played", played >= 450);
        assertTrue(decoder.decoded + " frames decoded for " + played + " played",
                decoder.decoded <= played + 2);
        assertEquals(0, delay.currentNs());
    }

    @Test public void soundIsOnItsDeadlineAgainAfterAStallOnABusyDevice() throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        SlowDecoder decoder = new SlowDecoder();
        AudioPlayback playback = playback(decoder);
        prime(playback);
        playSteadily(playback, 100, 160 * MS);
        long stalledAtNs = now + FRAME_NS;
        now += 1_500 * MS;
        output.advance(now);
        decoder.costNs = 8 * MS;
        long untilNs = stalledAtNs + 4_000 * MS;
        playAsTheyCanBeTaken(playback, stalledAtNs, untilNs, 160 * MS, 9);
        // One frame told apart from the others, four seconds after the stall began.
        play(playback, frame(120), senderTime(untilNs + 160 * MS), untilNs);
        long dueNs = untilNs + 160 * MS;
        playAsTheyCanBeTaken(playback, untilNs + FRAME_NS, untilNs + 500 * MS, 160 * MS, 9);
        assertEquals(0, output.heardAtNs(120) - dueNs, 5 * MS);
    }

    @Test public void aDecoderSlowerThanTheStreamCostsHolesInTheSoundAndNotTheSound()
            throws Exception {
        // 15 ms for each frame of 10 ms: two frames in three is the most that can be
        // decoded, 300 of the 450 that come after the stall. The player falls behind, gives
        // up what came to be too late, and plays on from there, again and again; nearly all
        // it decodes is played, the sound a realignment leaves out included.
        SlowDecoder decoder = stallThenDecodeSlowly(500 * MS, 15 * MS);
        int played = framesOfSound(9);
        assertTrue("Only " + played + " of 500 frames were played", played >= 270);
        assertTrue(decoder.decoded + " frames decoded for " + played + " played",
                decoder.decoded <= played + 30);
    }

    @Test public void soundWhoseFirstFramesWaitedForThePlayerStartsWithTheFirstOnTime()
            throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        SlowDecoder decoder = new SlowDecoder();
        // A little faster than the stream: a frame of 10 ms takes 9 ms to decode.
        decoder.costNs = 9 * MS;
        AudioPlayback playback = playback(decoder);
        // On a busy device the decoder and the output took 600 ms to open, and the first
        // 60 frames of the stream waited for them. Decoded one after the other, they would
        // make up 1 ms each on the half second they are late by: five seconds of silence.
        long firstNs = now;
        now += 600 * MS;
        output.advance(now);
        playAsTheyCanBeTaken(playback, firstNs, firstNs + 3_000 * MS, 160 * MS, 9);
        // Left out undecoded, they cost nothing: the first frame that can be on time is
        // played, and so are those behind it.
        int played = framesOfSound(9);
        assertTrue("Only " + played + " of 300 frames were played", played >= 240);
        assertTrue(decoder.decoded + " frames decoded for " + played + " played",
                decoder.decoded <= played + 5);
    }

    private int framesOfAnySound() {
        return (int) (output.written.stream().filter(sample -> sample != 0).count() / FRAME);
    }

    @Test public void soundThatLeavesLessTimeThanTheOutputTakesIsPlayedAndTheDelayRaised()
            throws Exception {
        measureClock();
        // An output that takes 80 ms, and starts only once it holds 95 ms.
        output.plays(now, 80 * MS);
        output.startsAtFrames = 95 * RATE / 1000;
        // Five seconds of sound from the first instant of the stream, each frame taken as
        // it comes, 30 ms before it is due. None can be on time: the output is not even
        // playing yet. Left out for that, none would ever be written, the output would
        // never start nor tell its latency, and the delay would never be raised: a session
        // without sound. Nothing waits behind these frames, so leaving them out makes up
        // nothing. They are played late, the output starts, and the delay follows.
        playSteadily(playback(new FakeDecoder()), 500, 30 * MS);
        int played = framesOfAnySound();
        assertTrue("Only " + played + " of 500 frames were played", played >= 480);
        assertEquals(90 * MS, delay.currentNs());
    }

    @Test public void lateSoundIsHeardWhileTheDelayWaitsToBeRaised() throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        AudioPlayback playback = playback(new FakeDecoder());
        prime(playback);
        // The stream starts with a few frames at once, so the way it comes is not known
        // from its first frames: the delay is raised only once the need lasted two seconds.
        playHeldUp(playback, 50 * MS, 30 * MS);
        playSteadily(playback, 150, 30 * MS);
        assertEquals(0, delay.currentNs());
        // Until then the sound is late, and it is heard all the same.
        int played = framesOfAnySound();
        assertTrue("Only " + played + " of 150 frames were played", played >= 100);
        playSteadily(playback, 100, 30 * MS);
        assertEquals(90 * MS, delay.currentNs());
    }

    @Test public void soundLeftOutByARealignmentIsNotDecoded() throws Exception {
        measureClock();
        output.plays(now, 100 * MS);
        SlowDecoder decoder = new SlowDecoder();
        AudioPlayback playback = playback(decoder);
        // Placed on a guess of 60 ms for an output that takes 100: the first report shows
        // the sound 40 ms late, four frames of it are left out. The first is the one in
        // hand; the three that follow are left out as they come, undecoded.
        long dueNs = 0;
        for (int i = 1; i <= 100; i++) {
            tick();
            play(playback, frame(i), senderTime(now + 160 * MS), now);
            if (i == 60) dueNs = now + 160 * MS;
        }
        assertEquals(97, decoder.decoded);
        assertEquals(96, output.written.stream().filter(sample -> sample != 0).count() / FRAME);
        assertEquals(0, output.heardAtNs(60) - dueNs, 5 * MS);
    }

    @Test public void aRealignmentLeavesOutTheSoundThatComesNextEvenWhileTheDecoderHoldsIt()
            throws Exception {
        measureClock();
        output.plays(now, 100 * MS);
        FakeDecoder decoder = new FakeDecoder();
        decoder.late = true;
        AudioPlayback playback = playback(decoder);
        // As above, 40 ms of sound to leave out at the first report, with a decoder that
        // gives each frame when the next goes in. The frame it holds comes first: it is
        // the next sound, and it is the one left out, not a frame behind it.
        for (int i = 1; i <= 100; i++) {
            tick();
            play(playback, frame(i), senderTime(now + 160 * MS), now);
        }
        List<Integer> heard = new ArrayList<>();
        for (short sample : output.written) {
            if (sample != 0 && (heard.isEmpty() || heard.get(heard.size() - 1) != sample)) {
                heard.add((int) sample);
            }
        }
        int leftOutAt = 0;
        for (int i = 1; i < heard.size(); i++) {
            if (heard.get(i) != heard.get(i - 1) + 1) {
                assertEquals("Sound was left out in two places: " + heard, 0, leftOutAt);
                leftOutAt = i;
            }
        }
        // Four frames in a row are missing, in one place.
        assertTrue(heard.toString(), leftOutAt > 0);
        assertEquals(heard.toString(), 5, heard.get(leftOutAt) - heard.get(leftOutAt - 1));
    }

    @Test public void soundLeftOutUndecodedIsNotLeftOutAgainForTheFrameTheDecoderHeld()
            throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        FakeDecoder decoder = new FakeDecoder();
        // A decoder that gives each frame when the next goes in: it holds one frame.
        decoder.late = true;
        AudioPlayback playback = playback(decoder);
        prime(playback);
        playSteadily(playback, 100, 160 * MS);
        // The player is kept from its frames for 180 ms. The first of those that waited
        // are too late and are left out undecoded; the frame the decoder held since before
        // the stall comes out behind them, 100 ms late. The output ran dry meanwhile.
        long stalledAtNs = now + FRAME_NS;
        now += 180 * MS;
        output.advance(now);
        output.underrunCount++;
        int soundFrom = output.written.size();
        for (int i = 1; i <= 110; i++) {
            long deliveredNs = stalledAtNs + (i - 1) * FRAME_NS;
            if (deliveredNs > now) {
                now = deliveredNs;
                output.advance(now);
            }
            play(playback, frame(i), senderTime(deliveredNs + 160 * MS), deliveredNs,
                    deliveredNs + FRAME_NS <= now);
        }
        // The sound left out undecoded was that lateness already. What follows it is on
        // time as it comes: none of it is owed to the old frame, and it is heard on its
        // deadline, not ahead of it by the sound taken off twice.
        List<Short> sound = output.written.subList(soundFrom, output.written.size());
        int heard = 0;
        for (int i = 1; i <= 100; i++) {
            int index = sound.indexOf((short) i);
            if (index < 0) continue;
            heard++;
            long dueNs = stalledAtNs + (i - 1) * FRAME_NS + 160 * MS;
            assertEquals("Frame " + i, 0, output.heardAtIndexNs(soundFrom + index) - dueNs,
                    5 * MS);
        }
        assertTrue("Only " + heard + " of 100 frames were heard", heard >= 90);
        // The one line of the log: the sound was handed over in time, the player was late,
        // and the output ran dry for it.
        assertEquals(List.of("Sound is late at the output though it was handed over 80 ms"
                + " sooner than it had to be, and the output ran dry once since the look"
                + " before: this device was late to write it, 1 so far: no delay makes up for"
                + " that"), log.lines);
    }

    @Test public void arrivalsAreCountedInTheirOrderWhateverTheDecoderHolds() throws Exception {
        measureClock();
        output.plays(now, 100 * MS);
        FakeDecoder decoder = new FakeDecoder();
        decoder.late = true;
        AudioPlayback playback = playback(decoder);
        prime(playback);
        // A sender that leaves 30 ms of margin on an output that takes 100. Its first
        // frame is taken as it comes, and stays in the decoder. The player is then held
        // for 35 ms: the second and third frames are late with sound waiting behind them,
        // and left out undecoded; the fourth and fifth are decoded.
        long firstNs = now;
        play(playback, frame(1), senderTime(firstNs + 30 * MS), firstNs);
        now += 35 * MS;
        output.advance(now);
        play(playback, frame(2), senderTime(firstNs + 40 * MS), firstNs + 10 * MS, true);
        play(playback, frame(3), senderTime(firstNs + 50 * MS), firstNs + 20 * MS, true);
        play(playback, frame(4), senderTime(firstNs + 60 * MS), firstNs + 30 * MS);
        now = firstNs + 40 * MS;
        output.advance(now);
        play(playback, frame(5), senderTime(firstNs + 70 * MS), firstNs + 40 * MS);
        // Each of the first four was handed over on its own, 10 ms after the one before:
        // that tells how this sound comes, and the delay is raised at once, -30 + 100 + 40.
        // Counted when its samples come out, behind the frames looked at since, the first
        // frame would seem to have come on the heels of the third, as in a burst, and the
        // delay would wait two seconds more.
        assertEquals(110 * MS, delay.currentNs());
    }

    @Test public void aJumpToSoundThatLeavesNoMarginRaisesTheDelayAsAFirstSoundDoes()
            throws Exception {
        measureClock();
        output.plays(now, 100 * MS);
        AudioPlayback playback = playback(new FakeDecoder());
        prime(playback);
        // Four seconds of sound stamped 160 ms ahead: the delay stays at zero.
        playSteadily(playback, 400, 160 * MS);
        assertEquals(0, delay.currentNs());
        // The sender goes elsewhere in its sound, and from there on its frames come 20 ms
        // after their sender time. They are late and left out undecoded; what the arrivals
        // before the jump told no longer counts, so the fourth frame is enough to tell how
        // this sound comes, as at a start: 20 + 100 + 40 ms.
        nextPosition += 10L * RATE;
        for (int i = 1; i <= 4; i++) {
            tick();
            play(playback, frame(110), senderTime(now - 20 * MS), now);
        }
        assertEquals(160 * MS, delay.currentNs());
    }

    @Test public void aDecoderThatGivesNothingForAStreamIsToldInAFewLines() throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        AudioDecoder givesNothing = new AudioDecoder() {
            @Override public void decode(byte[] frame, long tag, Output output) {}
            @Override public void reset() {}
            @Override public void release() {}
        };
        AudioPlayback playback = playback(givesNothing);
        prime(playback);
        // Five seconds of a stream the decoder takes without a word: sixteen frames may be
        // in a decoder, each one beyond them is given up for good.
        playSteadily(playback, 500, 160 * MS);
        assertEquals(500 - 16, counted("unanswered"));
        String counts = stats.report(0);
        assertTrue(counts, counts.contains("audio played=0 "));
        List<String> told = new ArrayList<>();
        for (String line : log.lines) {
            if (line.contains("gave no sound")) told.add(line);
        }
        assertEquals(told.toString(), 9, told.size());
        assertEquals("The audio decoder gave no sound for frames it took, 1 so far: they are "
                + "not played", told.get(0));
        assertTrue(told.get(8), told.get(8).contains(" 256 so far"));
    }

    @Test public void aDecoderThatAnswersEachFrameLateIsNotToldToGiveNothing() throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        FakeDecoder decoder = new FakeDecoder();
        decoder.late = true;
        AudioPlayback playback = playback(decoder);
        prime(playback);
        playSteadily(playback, 500, 160 * MS);
        String counts = stats.report(0);
        assertTrue(counts, counts.contains("audio played=499 "));
        for (String line : log.lines) assertFalse(line, line.contains("gave no sound"));
    }

    @Test public void soundGivenUpForBeingLateIsToldOnceASecondAtMost() throws Exception {
        stallThenDecodeSlowly(500 * MS, FRAME_NS);
        List<String> told = new ArrayList<>();
        for (String line : log.lines) {
            if (line.contains("too late")) told.add(line);
        }
        assertEquals(told.toString(), 1, told.size());
        assertTrue(told.get(0), told.get(0).matches(
                "4[0-9] audio frames came to be played too late, by up to \\d+ ms .*"));
        assertEquals(Long.parseLong(told.get(0).split(" ")[0]), counted("left_out"));
    }

    // ---- What cut or bent the sound, in the periodic line ------------------------------

    /** Gives the sound of a frame whose first byte is n, and refuses those whose byte is 0. */
    private static final class RefusingDecoder implements AudioDecoder {
        private final FakeDecoder inner = new FakeDecoder();

        @Override public void decode(byte[] frame, long tag, Output output)
                throws AudioDecoderException {
            if (frame[0] == 0) throw new AudioDecoderException("A broken frame", null);
            inner.decode(frame, tag, output);
        }

        @Override public void reset() {}
        @Override public void release() {}
    }

    @Test public void framesTheDecoderRefusesAreCountedEachOne() throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        AudioPlayback playback = playback(new RefusingDecoder());
        prime(playback);
        // Ten seconds of sound, one frame in a hundred of which the decoder refuses: ten
        // holes of 10 ms, heard as silence in their places.
        for (int i = 1; i <= 1000; i++) {
            tick();
            play(playback, frame(i % 100 == 0 ? 0 : 7), senderTime(now + 160 * MS), now);
        }
        assertEquals(10, counted("undecodable"));
        String runs = output.runs();
        assertEquals(runs, 10, runs.split(" 0x480", -1).length - 1);
    }

    @Test public void framesTheDecoderRefusesAreToldAgainAtEachPowerOfTwo() throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        AudioPlayback playback = playback(new RefusingDecoder());
        prime(playback);
        for (int i = 1; i <= 2000; i++) {
            tick();
            play(playback, frame(i % 100 == 0 ? 0 : 7), senderTime(now + 160 * MS), now);
        }
        // Twenty refused: the first five are told, then the eighth and the sixteenth.
        String refused = "An audio frame could not be decoded";
        assertEquals(log.lines.toString(), 7, linesStartingWith(refused));
        assertTrue(log.lines.toString(), log.lines.contains(refused + " (16 so far)"));
    }

    @Test public void jumpsOfTheStreamAreToldAgainAtEachPowerOfTwo() throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        AudioPlayback playback = playback(new FakeDecoder());
        prime(playback);
        playSteadily(playback, 10, 160 * MS);
        for (int jump = 1; jump <= 20; jump++) {
            nextPosition += 10 * FRAME;
            playSteadily(playback, 10, 160 * MS);
        }
        assertEquals(log.lines.toString(), 7, linesStartingWith("Audio jumped by"));
        assertTrue(log.lines.toString(), log.lines.contains("Audio jumped by 4800 samples:"
                + " what follows is placed afresh (16 so far)"));
    }

    @Test public void everyJumpOfTheStreamIsCounted() throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        AudioPlayback playback = playback(new FakeDecoder());
        prime(playback);
        playSteadily(playback, 100, 160 * MS);
        // Eight times the sender goes ten frames further in its sound.
        for (int jump = 1; jump <= 8; jump++) {
            nextPosition += 10 * FRAME;
            playSteadily(playback, 100, 160 * MS);
        }
        assertEquals(8, counted("jumps"));
    }

    @Test public void theSpeedChangesThatKeepADriftingOutputOnTimeAreCounted() throws Exception {
        measureClock();
        // An output whose clock runs a thousandth fast: a millisecond ahead each second.
        output.plays(now, 80 * MS);
        output.ppm = 1000;
        AudioPlayback playback = playback(new FakeDecoder());
        prime(playback);
        playSteadily(playback, 100, 160 * MS);
        int before = output.written.size();
        playSteadily(playback, 3000, 160 * MS);
        // It was played slower now and then, and nothing was cut out of the sound nor
        // put into it.
        long changes = counted("speed_changes");
        assertTrue(changes + " changes of speed", changes >= 4);
        assertEquals(output.speedsSet, changes);
        List<Short> since = output.written.subList(before, output.written.size());
        assertEquals(3000 * FRAME, since.size());
        assertEquals(-1, since.indexOf((short) 0));
        assertEquals(0, counted("realigned"));
        assertEquals(0, counted("cut_ms"));
        assertEquals(0, counted("added_ms"));
    }

    @Test public void soundCutToCatchUpAfterTheOutputStalledIsCounted() throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        AudioPlayback playback = playback(new FakeDecoder());
        prime(playback);
        playSteadily(playback, 300, 160 * MS);
        assertEquals(0, counted("realigned"));
        // The output takes nothing for 150 ms, then plays on: the sound is that much late,
        // and that much of it is left out to be on time again.
        output.stalledUntilNs = now + 150 * MS;
        playSteadily(playback, 300, 160 * MS);
        assertEquals(1, counted("realigned"));
        assertEquals(150, counted("cut_ms"), 10);
        assertEquals(0, counted("added_ms"));
        assertEquals(0, counted("left_out"));
    }

    /**
     * Sound that waits its turn in the queue of the player, as a phone's music does, on an
     * output that holds 80 ms and whose writes wait for room as a track of the platform's do.
     * Four seconds of it, then its writes stall for {@code stalledNs}, then four seconds more.
     *
     * @return when the first frame was handed over
     */
    private long stallUnderQueuedSound(AudioPlayback playback, long fromNs, long stalledNs)
            throws AudioOutputException {
        playAsTheyCanBeTaken(playback, fromNs, fromNs + 4_000 * MS, 500 * MS, 7);
        output.stalledUntilNs = now + stalledNs;
        playAsTheyCanBeTaken(playback, fromNs + 4_000 * MS, fromNs + 8_000 * MS, 500 * MS, 7);
        return fromNs + 8_000 * MS;
    }

    private AudioPlayback onAnOutputThatHolds80Ms() throws AudioOutputException {
        return onAnOutputThatHolds80Ms(new FakeDecoder());
    }

    private AudioPlayback onAnOutputThatHolds80Ms(AudioDecoder decoder)
            throws AudioOutputException {
        return onAnOutputThatHolds80Ms(decoder, 0);
    }

    private AudioPlayback onAnOutputThatHolds80Ms(AudioDecoder decoder, int rampFrames)
            throws AudioOutputException {
        measureClock();
        output.plays(now, 80 * MS);
        output.capacityFrames = 80 * RATE / 1000;
        output.waitForRoom = () -> {
            now += 2 * MS;
            output.advance(now);
        };
        output.roomWaitNs = 2 * MS;
        AudioPlayback playback = playback(decoder, rampFrames);
        prime(playback);
        return playback;
    }

    /**
     * A new decoder of each kind, by what it does: two give the sound of a frame as it goes
     * in, the second in two parts; two give it only once later frames went in, as the decoder
     * of the platform does with AAC-LC.
     */
    private static Map<String, AudioDecoder> decodersOfEveryKind() {
        FakeDecoder oneFrameBehind = new FakeDecoder();
        oneFrameBehind.late = true;
        Map<String, AudioDecoder> decoders = new LinkedHashMap<>();
        decoders.put("at once", new FakeDecoder());
        decoders.put("in halves", new HalvesDecoder());
        decoders.put("one frame behind", oneFrameBehind);
        decoders.put("two frames behind", new TwoFramesBehindDecoder());
        return decoders;
    }

    @Test public void aStallOfTheOutputIsOneRealignmentWhicheverWayTheDecoderGivesItsSound()
            throws Exception {
        for (Map.Entry<String, AudioDecoder> decoder : decodersOfEveryKind().entrySet()) {
            new AudioPlaybackTest().stallOnceUnderQueuedSound(decoder.getKey(),
                    decoder.getValue());
        }
    }

    /**
     * The output stalls 150 ms under queued sound: it is realigned, and the frames that
     * waited are left out for being late. A decoder that held frames gives them after that,
     * and they are placed; what follows them is placed afresh. No sound is played on time in
     * between: it is one incident still, as the log tells it.
     */
    private void stallOnceUnderQueuedSound(String decoderKind, AudioDecoder decoder)
            throws Exception {
        AudioPlayback playback = onAnOutputThatHolds80Ms(decoder);
        stallUnderQueuedSound(playback, now + FRAME_NS, 150 * MS);
        String line = decoderKind + ": " + stats.report(delay.currentNs());
        assertEquals(line, 1, counted("realigned"));
        assertEquals(decoderKind + ": " + log.lines, 1, linesStartingWith("Audio realigned"));
        assertTrue(line, counted("left_out") > 0);
        assertEquals(line, 150, counted("cut_ms"), 10);
    }

    @Test public void networkHoldUpsAreAsManyRealignmentsWhicheverWayTheDecoderGivesItsSound()
            throws Exception {
        for (Map.Entry<String, AudioDecoder> decoder : decodersOfEveryKind().entrySet()) {
            new AudioPlaybackTest().holdUpTenTimes(decoder.getKey(), decoder.getValue());
        }
    }

    /**
     * Ten times the network holds the sound back 210 ms, then hands it all over at once, with
     * half a second played on time between two of them: ten incidents, whichever frames the
     * decoder still held when the late ones were left out.
     */
    private void holdUpTenTimes(String decoderKind, AudioDecoder decoder) throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        AudioPlayback playback = playback(decoder);
        prime(playback);
        playSteadily(playback, 400, 160 * MS);
        for (int i = 0; i < 10; i++) {
            playHeldUp(playback, 210 * MS, 160 * MS);
            playSteadily(playback, 50, 160 * MS);
        }
        playSteadily(playback, 300, 160 * MS);
        String line = decoderKind + ": " + stats.report(delay.currentNs());
        assertEquals(line, 10, counted("realigned"));
        assertEquals(line, 110, counted("left_out"));
    }

    @Test public void soundPlayedOnTimeEndsWhatTheSoundLeftOutBeforeItDid() throws Exception {
        for (Map.Entry<String, AudioDecoder> decoder : decodersOfEveryKind().entrySet()) {
            new AudioPlaybackTest().holdUpThenJumpTwice(decoder.getKey(), decoder.getValue());
        }
    }

    /**
     * The network holds the sound back 210 ms, and half a second is played on time after it.
     * Then the sender goes elsewhere in its sound twice, two frames apart, each time 30 ms
     * later than the output can play it: each jump is placed afresh, and leaves out 30 ms,
     * before any frame is played whole on its deadline. Three incidents: the sound left out
     * for the hold-up does not make the second jump part of the first.
     */
    private void holdUpThenJumpTwice(String decoderKind, AudioDecoder decoder)
            throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        AudioPlayback playback = playback(decoder);
        prime(playback);
        playSteadily(playback, 300, 160 * MS);
        playHeldUp(playback, 210 * MS, 160 * MS);
        playSteadily(playback, 50, 160 * MS);
        nextPosition += 10 * FRAME;
        playSteadily(playback, 2, 130 * MS);
        nextPosition += 10 * FRAME;
        playSteadily(playback, 300, 130 * MS);
        String line = decoderKind + ": " + stats.report(delay.currentNs());
        assertEquals(line, 2, counted("jumps"));
        assertEquals(line, 3, counted("realigned"));
    }

    @Test public void aStallOfTheOutputUnderQueuedSoundIsOneRealignment() throws Exception {
        AudioPlayback playback = onAnOutputThatHolds80Ms();
        // The first measurement after the stall places the sound again, 150 ms late; the
        // frames that waited are then too late to be played and left out, and what follows
        // them is placed afresh: one incident, as the log tells it in one line.
        long nextNs = stallUnderQueuedSound(playback, now + FRAME_NS, 150 * MS);
        String line = stats.report(delay.currentNs());
        assertEquals(line, 1, counted("realigned"));
        assertTrue(line, counted("left_out") > 0);
        assertEquals(log.lines.toString(), 1, linesStartingWith("Audio realigned"));
        // What the stall made the sound late by is what was cut out of it, left out with
        // the frames that waited or by the realignment.
        assertEquals(line, 150, counted("cut_ms"), 10);
        // Once the sound was found on time, a stall again is another incident.
        stallUnderQueuedSound(playback, nextNs, 150 * MS);
        assertEquals(2, counted("realigned"));
        assertEquals(log.lines.toString(), 2, linesStartingWith("Audio realigned"));
    }

    @Test public void networkHoldUpsWithSoundOnTimeBetweenThemAreAsManyRealignments()
            throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        AudioPlayback playback = playback(new FakeDecoder());
        prime(playback);
        playSteadily(playback, 400, 160 * MS);
        // Ten times the network holds the sound back 300 ms, then hands it all over at once:
        // what came too late is left out, and the half second played on time between two
        // of them makes each a cut of its own, though less than a second apart.
        for (int i = 0; i < 10; i++) {
            playHeldUp(playback, 300 * MS, 160 * MS);
            playSteadily(playback, 50, 160 * MS);
        }
        playSteadily(playback, 300, 160 * MS);
        String line = stats.report(delay.currentNs());
        assertEquals(line, 10, counted("realigned"));
        assertEquals(line, 200, counted("left_out"));
        assertEquals(line, 2100, counted("cut_ms"));
    }

    @Test public void soundOfAStreamLateFromItsFirstFrameIsCountedAsCut() throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        AudioPlayback playback = playback(new FakeDecoder());
        prime(playback);
        // Five seconds of sound, every frame of it handed over 740 ms after its deadline:
        // later than any delay is raised to, so all of it is left out as it is placed. It
        // is the start of the sound and no realignment, but nothing of it is heard.
        playSteadily(playback, 500, -740 * MS);
        String line = stats.report(delay.currentNs());
        assertTrue(line, line.contains("audio played=0 "));
        assertEquals(line, 5000, counted("cut_ms"), 20);
        assertEquals(0, counted("realigned"));
        assertEquals(0, counted("added_ms"));
    }

    /** The amplitude of the tone of the tests of joins, a quarter of full scale. */
    private static final int TONE = 8000;
    /** The most a 440 Hz tone of that amplitude moves between two samples at 48 kHz. */
    private static final double TONE_STEP = 2 * TONE * Math.sin(Math.PI * 440 / RATE);
    /** The bend of the app at this rate. */
    private static final int RAMP = JoinRamp.framesAt(RATE);

    /** A frame of the tone: its payload is where it starts in the sender's count of samples. */
    private static byte[] toneFrame(long position) {
        return java.nio.ByteBuffer.allocate(8).putLong(position).array();
    }

    private static short toneAt(long position) {
        return (short) Math.round(TONE * Math.sin(2 * Math.PI * 440 * position / RATE));
    }

    /** Decodes a frame of the tone into the samples of the tone at its place. */
    private static final class ToneDecoder implements AudioDecoder {
        @Override public void decode(byte[] frame, long tag, Output output) {
            long position = java.nio.ByteBuffer.wrap(frame).getLong();
            short[] samples = new short[FRAME];
            for (int i = 0; i < FRAME; i++) samples[i] = toneAt(position + i);
            output.onPcm(tag, samples);
        }

        @Override public void reset() {}
        @Override public void release() {}
    }

    /** The tone, one frame every ten milliseconds, each stamped {@code leadNs} ahead. */
    private void playTone(AudioPlayback playback, int frames, long leadNs)
            throws AudioOutputException {
        for (int i = 0; i < frames; i++) {
            tick();
            play(playback, toneFrame(nextPosition), senderTime(now + leadNs), now);
        }
    }

    /** The largest move between two samples written, the first from the silence before it. */
    private static int largestStep(List<Short> written) {
        int largest = 0;
        int previous = 0;
        for (short sample : written) {
            largest = Math.max(largest, Math.abs(sample - previous));
            previous = sample;
        }
        return largest;
    }

    /** One story of the tone, told to a player whose joins are bent over that many frames. */
    private interface ToneStory {
        void tell(AudioPlaybackTest test, int rampFrames) throws Exception;
    }

    /**
     * Tells a story with and without the bend: without it, the tone jumps at a join; with
     * it, it moves no more than the bend lets it, and the same samples are written in the
     * same places but for the {@code joins} bends.
     */
    private static void bentAtEachJoin(String name, int joins, ToneStory story)
            throws Exception {
        AudioPlaybackTest unbent = new AudioPlaybackTest();
        story.tell(unbent, 0);
        AudioPlaybackTest bent = new AudioPlaybackTest();
        story.tell(bent, RAMP);
        List<Short> without = unbent.output.written;
        List<Short> with = bent.output.written;
        assertTrue(name + ": no join to bend, " + largestStep(without),
                largestStep(without) > 2 * TONE_STEP);
        assertTrue(name + ": " + largestStep(with), largestStep(with) <= 600);
        assertEquals(name, without.size(), with.size());
        int changed = 0;
        for (int i = 0; i < with.size(); i++) {
            if (!with.get(i).equals(without.get(i))) changed++;
        }
        assertTrue(name + ": " + changed + " samples bent", changed <= joins * RAMP);
        // And what the stats tell is the same.
        assertEquals(name, unbent.stats.report(0), bent.stats.report(0));
    }

    @Test public void aStallOfTheOutputUnderMusicIsBentWhereTheSoundWasCut() throws Exception {
        // 77 ms, as on 19 November: frames left out undecoded, then the sound placed again.
        bentAtEachJoin("stall", 3, (test, ramp) -> {
            AudioPlayback playback = test.onAnOutputThatHolds80Ms(new ToneDecoder(), ramp);
            long fromNs = test.now + FRAME_NS;
            test.playToneAsItCanBeTaken(playback, fromNs, fromNs + 4_000 * MS, 500 * MS);
            test.output.stalledUntilNs = test.now + 77 * MS;
            test.playToneAsItCanBeTaken(playback, fromNs + 4_000 * MS, fromNs + 8_000 * MS,
                    500 * MS);
            assertTrue(test.counted("cut_ms") >= 70);
        });
    }

    @Test public void silenceWrittenToPlaceEarlySoundIsBentIntoAndOutOf() throws Exception {
        bentAtEachJoin("early", 3, (test, ramp) -> {
            test.measureClock();
            test.output.plays(test.now, 80 * MS);
            AudioPlayback playback = test.playback(new ToneDecoder(), ramp);
            test.prime(playback);
            test.playTone(playback, 300, 160 * MS);
            // The sender stamps what follows 100 ms later: silence is written before it.
            test.playTone(playback, 300, 260 * MS);
            assertEquals(100, test.counted("added_ms"));
        });
    }

    @Test public void theSilenceOfALostFrameIsBentIntoAndOutOf() throws Exception {
        bentAtEachJoin("lost", 3, (test, ramp) -> {
            test.measureClock();
            test.output.plays(test.now, 80 * MS);
            AudioPlayback playback = test.playback(new ToneDecoder(), ramp);
            test.prime(playback);
            test.playTone(playback, 100, 160 * MS);
            test.tick();
            test.play(playback, null, senderTime(test.now + 160 * MS), test.now);
            test.playTone(playback, 100, 160 * MS);
            assertEquals(1, test.counted("lost"));
        });
    }

    @Test public void aJumpOfTheStreamIsBent() throws Exception {
        bentAtEachJoin("jump", 2, (test, ramp) -> {
            test.measureClock();
            test.output.plays(test.now, 80 * MS);
            AudioPlayback playback = test.playback(new ToneDecoder(), ramp);
            test.prime(playback);
            test.playTone(playback, 100, 160 * MS);
            // A quarter of a period further, due as the frame it replaces.
            test.nextPosition += 27;
            test.playTone(playback, 100, 160 * MS);
            assertEquals(1, test.counted("jumps"));
        });
    }

    @Test public void framesNotPlayedAreBentOver() throws Exception {
        bentAtEachJoin("unanswered", 2, (test, ramp) -> {
            test.measureClock();
            test.output.plays(test.now, 80 * MS);
            ToneDecoder tone = new ToneDecoder();
            long[] swallowed = {Long.MIN_VALUE};
            AudioDecoder decoder = new AudioDecoder() {
                @Override public void decode(byte[] frame, long tag, Output output) {
                    if (java.nio.ByteBuffer.wrap(frame).getLong() != swallowed[0]) {
                        tone.decode(frame, tag, output);
                    }
                }

                @Override public void reset() {}
                @Override public void release() {}
            };
            AudioPlayback playback = test.playback(decoder, ramp);
            test.prime(playback);
            test.playTone(playback, 100, 160 * MS);
            // The decoder gives nothing for the next frame: it is not played.
            swallowed[0] = test.nextPosition;
            test.playTone(playback, 100, 160 * MS);
            assertEquals(1, test.counted("unanswered"));
        });
    }

    @Test public void soundOnAnOutputThatRanDryStartsFromSilence() throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        AudioPlayback playback = playback(new ToneDecoder(), RAMP);
        prime(playback);
        playTone(playback, 100, 160 * MS);
        // The network holds the sound back 300 ms: the output has nothing to play for a
        // while, and plays silence. What is written next starts from there, and not from
        // the last value written, which was heard 200 ms before.
        int before = output.written.size();
        output.underrunCount++;
        playHeldUpTone(playback, 300 * MS, 160 * MS);
        List<Short> after = output.written.subList(before, output.written.size());
        assertTrue(after.toString(), largestStep(after) <= 600);
        assertEquals(1, counted("underruns"));
    }

    @Test public void theFirstSoundAfterADiscardStartsFromSilence() throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        AudioPlayback playback = playback(new ToneDecoder(), RAMP);
        prime(playback);
        // The tone is at its crest when the sender discards it: 440 Hz has its crest at 27.
        nextPosition = 28 - 200L * FRAME;
        playTone(playback, 200, 160 * MS);
        assertEquals(TONE, output.written.get(output.written.size() - 1), 100);
        playback.discard();
        // The output dropped what it held, and plays silence; the next sound, a frame due
        // as it can be heard, is bent from there, and not from the crest no one heard.
        assertEquals(0, output.written.size());
        nextPosition = 28;
        playTone(playback, 10, 79 * MS);
        assertTrue(output.written.toString(), largestStep(output.written) <= 600);
    }

    @Test public void soundOnAnOutputOpenedAnewStartsFromSilence() throws Exception {
        measureClock();
        AudioPlayback playback = playback(new ToneDecoder(), RAMP);
        // The frame being written when the output is lost starts at the crest of the tone.
        nextPosition = 28 - FRAME;
        playTone(playback, 1, 100 * MS - FRAME_NS);
        output.refusal = () -> now += 20 * MS;
        int before = output.written.size();
        playTone(playback, 1, 100 * MS - FRAME_NS - 20 * MS);
        assertEquals(1, output.reopened);
        // The new output plays from silence: what is written to it starts there.
        List<Short> after = output.written.subList(before, output.written.size());
        assertTrue(after.toString(), largestStep(after) <= 600);
    }

    @Test public void soundThatGoesOnIsWrittenToTheBit() throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        AudioPlayback playback = playback(new ToneDecoder(), RAMP);
        prime(playback);
        long first = nextPosition;
        playTone(playback, 500, 160 * MS);
        // Past the bend of the first sound after the silence, the tone as it is.
        List<Short> written = output.written;
        int from = written.size() - 500 * FRAME;
        for (int i = RAMP; i < 500 * FRAME; i++) {
            assertEquals("sample " + i, toneAt(first + i), (short) written.get(from + i));
        }
    }

    @Test public void soundADecoderGivesInPiecesIsWrittenToTheBit() throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        // A decoder that gives the sound of each frame in three pieces under its tag: each
        // piece goes on where the one before ended, and is no join.
        ToneDecoder tone = new ToneDecoder();
        AudioDecoder inThreePieces = new AudioDecoder() {
            @Override public void decode(byte[] frame, long tag, Output pcm) {
                tone.decode(frame, tag, (sameTag, samples) -> {
                    for (int piece = 0; piece < 3; piece++) {
                        pcm.onPcm(sameTag, java.util.Arrays.copyOfRange(samples,
                                piece * FRAME / 3, (piece + 1) * FRAME / 3));
                    }
                });
            }

            @Override public void reset() {}
            @Override public void release() {}
        };
        AudioPlayback playback = playback(inThreePieces, RAMP);
        prime(playback);
        long first = nextPosition;
        playTone(playback, 500, 160 * MS);
        List<Short> written = output.written;
        int from = written.size() - 500 * FRAME;
        for (int i = RAMP; i < 500 * FRAME; i++) {
            assertEquals("sample " + i, toneAt(first + i), (short) written.get(from + i));
        }
    }

    private void playToneAsItCanBeTaken(AudioPlayback playback, long fromNs, long untilNs,
            long leadNs) throws AudioOutputException {
        long deliveredNs = fromNs;
        while (deliveredNs < untilNs) {
            if (deliveredNs > now) {
                now = deliveredNs;
                output.advance(now);
            }
            long nextNs = deliveredNs + FRAME_NS;
            play(playback, toneFrame(nextPosition), senderTime(deliveredNs + leadNs),
                    deliveredNs, nextNs < untilNs && nextNs <= now);
            deliveredNs = nextNs;
        }
    }

    private void playHeldUpTone(AudioPlayback playback, long heldNs, long leadNs)
            throws AudioOutputException {
        long from = now;
        for (long passed = 0; passed < heldNs; passed += FRAME_NS) tick();
        for (long sent = from + FRAME_NS; sent <= now; sent += FRAME_NS) {
            play(playback, toneFrame(nextPosition), senderTime(sent + leadNs), now,
                    sent + FRAME_NS <= now);
        }
    }

    @Test public void aDecoderThatCannotGiveItsLastSoundIsCountedApartFromRefusedFrames()
            throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        AudioDecoder refusesToFinish = new AudioDecoder() {
            private final TwoFramesBehindDecoder inner = new TwoFramesBehindDecoder();

            @Override public void decode(byte[] frame, long tag, Output pcm) {
                inner.decode(frame, tag, pcm);
            }

            @Override public void finish(Output pcm) throws AudioDecoderException {
                throw new AudioDecoderException("No last sound", null);
            }

            @Override public void reset() { inner.reset(); }
            @Override public void release() {}
        };
        AudioPlayback playback = playback(refusesToFinish);
        prime(playback);
        // A second of sound, then the stream pauses: the decoder is told so, and keeps the
        // two frames it holds. No frame was refused and played as silence.
        playSteadily(playback, 100, 160 * MS);
        for (int i = 0; i < 30; i++) {
            tick();
            playback.idle();
        }
        assertEquals(0, counted("undecodable"));
        assertEquals(1, counted("unfinished"));
        assertEquals(log.lines.toString(), 1,
                linesStartingWith("The audio decoder could not give its last sound"));
    }

    @Test public void soundPlacedAfreshAfterTheSenderDiscardedItsSoundIsNoRealignment()
            throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        AudioPlayback playback = playback(new FakeDecoder());
        prime(playback);
        playSteadily(playback, 300, 160 * MS);
        // The sender discards what it sent and goes on elsewhere in its sound: what follows
        // is a start, placed by the silence before it, and not an incident.
        playback.discard();
        nextPosition += 100 * FRAME;
        playSteadily(playback, 300, 160 * MS);
        assertEquals(0, counted("realigned"));
        assertEquals(0, counted("added_ms"));
    }

    @Test public void aCutAfterADiscardInTheMiddleOfARealignmentIsAnIncidentOfItsOwn()
            throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        AudioPlayback playback = playback(new FakeDecoder());
        prime(playback);
        playSteadily(playback, 300, 160 * MS);
        // The output takes nothing for 150 ms: the next measurement finds the sound that late
        // and leaves out the 150 ms that follow.
        output.stalledUntilNs = now + 150 * MS;
        for (int i = 0; i < 200 && linesStartingWith("Audio realigned") == 0; i++) {
            playSteadily(playback, 1, 160 * MS);
        }
        assertEquals(1, counted("realigned"));
        // Before that sound is all left out, the sender discards what it sent and goes on
        // elsewhere, later than the output needs: its start leaves some of it out, and is
        // no realignment.
        playback.discard();
        nextPosition += 50 * FRAME;
        playHeldUp(playback, 30 * MS, 0);
        assertEquals(1, counted("realigned"));
        // The network then holds that sound back: what it cuts belongs to the new sound, not
        // to the realignment the discard ended.
        playHeldUp(playback, 300 * MS, 0);
        assertEquals(2, counted("realigned"));
    }

    /** Gives the sound of each frame in two halves, as a decoder may. */
    private static final class HalvesDecoder implements AudioDecoder {
        private final FakeDecoder inner = new FakeDecoder();

        @Override public void decode(byte[] frame, long tag, Output pcm) {
            inner.decode(frame, tag, (sameTag, samples) -> {
                pcm.onPcm(sameTag, java.util.Arrays.copyOfRange(samples, 0, FRAME / 2));
                pcm.onPcm(sameTag, java.util.Arrays.copyOfRange(samples, FRAME / 2, FRAME));
            });
        }

        @Override public void reset() {}
        @Override public void release() {}
    }

    @Test public void soundARealignmentLeavesOutOfTheRestOfAFrameIsCounted() throws Exception {
        measureClock();
        // Placed on a guess of 60 ms for an output that takes 100: the first report shows
        // the sound 40 ms late. The first half of the frame in hand is left out there, the
        // second half as it comes after it, and three whole frames that follow.
        output.plays(now, 100 * MS);
        AudioPlayback playback = playback(new HalvesDecoder());
        for (int i = 1; i <= 100; i++) {
            tick();
            play(playback, frame(i), senderTime(now + 160 * MS), now);
        }
        assertEquals(1, counted("realigned"));
        assertEquals(40, counted("cut_ms"));
    }

    @Test public void framesWithoutASenderTimeAreCountedAndTold() throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        AudioPlayback playback = playback(new FakeDecoder());
        prime(playback);
        playSteadily(playback, 100, 160 * MS);
        // Three seconds of frames handed over without a sender time, as the receiver of the
        // stream does when too many wait for a synchronisation: none of them is played.
        for (int i = 0; i < 300; i++) {
            tick();
            play(playback, frame(7), Long.MIN_VALUE, now);
        }
        playSteadily(playback, 100, 160 * MS);
        assertEquals(300, counted("untimed"));
        String told = "Audio frames came without a sender time";
        assertEquals(log.lines.toString(), 9, linesStartingWith(told));
        assertTrue(log.lines.toString(), log.lines.contains(told + ", 256 so far: they are not"
                + " played"));
    }

    @Test public void framesDueFurtherAheadThanSoundIsHeldForAreCounted() throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        AudioPlayback playback = playback(new FakeDecoder());
        prime(playback);
        playSteadily(playback, 100, 160 * MS);
        playSteadily(playback, 600, 10_000 * MS);
        playSteadily(playback, 100, 160 * MS);
        assertEquals(600, counted("untimed"));
        assertEquals(log.lines.toString(), 2, linesStartingWith("Audio due 10000 ms ahead"));
    }

    @Test public void framesThatCameBeforeTheSenderClockWasKnownAreCounted() throws Exception {
        output.plays(now, 80 * MS);
        AudioPlayback playback = playback(new FakeDecoder());
        prime(playback);
        playSteadily(playback, 200, 160 * MS);
        assertEquals(200, counted("untimed"));
        assertEquals(List.of("Audio waits for the sender's clock to be known"), log.lines);
    }

    @Test public void silenceThatPlacesTheSoundAgainAfterADelayRaiseIsCounted() throws Exception {
        measureClock();
        output.plays(now, 80 * MS);
        AudioPlayback playback = playback(new FakeDecoder());
        prime(playback);
        playSteadily(playback, 100, 160 * MS);
        // The first placement of the sound is its start, not a realignment.
        assertEquals(0, counted("realigned"));
        assertEquals(0, counted("added_ms"));
        // The pictures need 30 ms more: the sound moves with them by 30 ms of silence.
        delay.requireForVideo(10 * MS);
        playSteadily(playback, 100, 160 * MS);
        assertEquals(1, counted("realigned"));
        assertEquals(30, counted("added_ms"), 2);
    }
}
