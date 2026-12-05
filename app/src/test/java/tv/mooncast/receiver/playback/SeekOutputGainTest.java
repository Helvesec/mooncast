package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.TrackProgress;

public final class SeekOutputGainTest {
    @Test public void receivedFrontierIsMonotonicAcrossWrapAndLeavesTheUnreceivedBurstSilent()
            throws Exception {
        for (int rate : new int[] {44_100, 48_000}) {
            Rig r = new Rig(rate, 1);
            Object gesture = new Object(); r.control.mute(gesture);
            r.write(rate / 50, 0xffff0000L);
            SeekOutputGain.Input input = r.control.input(rate, 352);
            input.received(0xfffffff0L);
            input.received(32);
            input.received(0xfffffff8L); // Retransmission cannot move the frontier back.
            r.control.at(gesture, new TrackProgress(70_000, 240_000, 0, 0xffffe000L, rate));
            int from = r.pcm.samples.size();
            r.write(1500, 0);
            int boundary = 32 + 3 * 352;
            for (int i = 0; i < boundary; i++) assertEquals(0, (int) r.pcm.samples.get(from + i));
            assertTrue(r.pcm.samples.get(from + boundary) > 0);
        }
    }

    @Test public void capturedConfirmationDoesNotFollowTheNetworkWhileWaitingToArm() throws Exception {
        Rig r = new Rig(48_000, 1);
        Object gesture = new Object(); r.control.mute(gesture); r.write(1000, 0);
        SeekOutputGain.Input input = r.control.input(48_000, 480);
        input.received(2000);
        SeekOutputGain.Anchor anchor = r.control.capture(
                new TrackProgress(70_000, 240_000, 0, 0, 48_000));
        input.received(90_000);
        r.control.arm(gesture, anchor);
        int from = r.pcm.samples.size(); r.write(4000, 1000);
        assertEquals(0, (int) r.pcm.samples.get(from + 2439));
        assertTrue(r.pcm.samples.get(from + 2440) > 0);
    }

    @Test public void retiredNetworkAndConfirmationCannotArmANewStream() throws Exception {
        Rig r = new Rig(48_000, 1);
        Object gesture = new Object(); r.control.mute(gesture);
        SeekOutputGain.Input retired = r.control.input(48_000, 480);
        retired.received(90_000);
        SeekOutputGain.Anchor old = r.control.capture(
                new TrackProgress(70_000, 240_000, 0, 0, 48_000));
        r.control.streamOpened(0);
        SeekOutputGain.Output next = r.control.output(48_000, 1);
        r.control.input(48_000, 480).received(2000);
        retired.received(190_000);
        r.control.arm(gesture, old);
        short[] samples = new short[4000]; Arrays.fill(samples, (short) 12000);
        next.write(r.pcm, samples, 0, 1000, 1000, 0, false);
        for (short sample : r.pcm.samples) assertEquals(0, sample);
        r.control.at(gesture, new TrackProgress(70_000, 240_000, 0, 0, 48_000));
        next.write(r.pcm, samples, 0, 4000, 2000, 0, false);
        assertEquals(0, (int) r.pcm.samples.get(2439));
        assertTrue(r.pcm.samples.get(2440) > 0);
    }

    @Test public void bothRampsAreContinuousBoundedAndStereoLinked() throws Exception {
        for (int rate : new int[] {44_100, 48_000}) {
            Rig r = new Rig(rate, 2);
            Object gesture = new Object();
            r.control.mute(gesture);
            r.write(rate / 50, 0);
            int fade = rate / 100;
            for (int frame = 0; frame < fade; frame++) {
                int before = frame == 0 ? 12000 : r.pcm.samples.get((frame - 1) * 2);
                int value = r.pcm.samples.get(frame * 2);
                assertTrue(before >= value);
                assertTrue(before - value <= Math.ceil(12000.0 / fade));
                assertEquals(value, (int) r.pcm.samples.get(frame * 2 + 1));
            }
            assertEquals(0, (int) r.pcm.samples.get(fade * 2));
            r.control.release(gesture);
            int start = r.pcm.samples.size();
            r.write(rate / 50, rate / 50);
            for (int frame = 0; frame < fade; frame++) {
                int previous = frame == 0 ? 0 : r.pcm.samples.get(start + (frame - 1) * 2);
                int value = r.pcm.samples.get(start + frame * 2);
                assertTrue(value >= previous);
                assertTrue(value - previous <= Math.ceil(12000.0 / fade));
            }
            assertEquals(12000, (int) r.pcm.samples.get(start + fade * 2));
        }
    }

    @Test public void aConfirmedFutureRtpAnchorOpensAtItsSampleWithinTenMs() throws Exception {
        for (int rate : new int[] {44_100, 48_000}) {
            Rig r = new Rig(rate, 1);
            Object gesture = new Object();
            r.control.mute(gesture);
            r.write(rate / 50, 10_000);
            long start = 10_000 + rate / 50;
            long anchor = start + rate * 175 / 100;
            r.control.at(gesture, new TrackProgress(90_012, 240_000, 123, anchor, rate));
            int from = r.pcm.samples.size();
            r.write(rate * 2, start);
            int offset = (int) (anchor - start);
            assertEquals(0, (int) r.pcm.samples.get(from + offset - 1));
            assertTrue(r.pcm.samples.get(from + offset) > 0);
            assertEquals(12000, (int) r.pcm.samples.get(from + offset + rate / 100));
            assertTrue(r.control.reached(gesture));
        }
    }

    @Test public void rtpWrapIsUnwrappedOnlyAsADifference() throws Exception {
        Rig r = new Rig(48_000, 1);
        Object gesture = new Object();
        r.control.mute(gesture);
        r.write(1000, 0xffff0000L);
        long source = 0xfffffff0L;
        r.control.at(gesture, new TrackProgress(90_000, 240_000, 0, 16, 48_000));
        int from = r.pcm.samples.size();
        r.write(100, source);
        assertEquals(0, (int) r.pcm.samples.get(from + 31));
        assertTrue(r.pcm.samples.get(from + 32) > 0);
    }

    @Test public void unknownPositionWrongRateAndUnanchoredProgressNeverUnmute() throws Exception {
        Rig r = new Rig(48_000, 1);
        Object gesture = new Object();
        r.control.mute(gesture);
        r.write(1000, 0);
        r.control.at(gesture, new TrackProgress(90_000, 240_000, 0, 1000, 44_100));
        r.write(100, 1000);
        r.control.at(gesture, new TrackProgress(90_000, 240_000, 0, -1, 0));
        r.write(100, 2000);
        r.control.at(gesture, new TrackProgress(90_000, 240_000, 0, 0, 48_000));
        r.feed.writeSilence(100);
        assertFalse(r.control.reached(gesture));
        for (int i = 1000; i < r.pcm.samples.size(); i++) assertEquals(0, (int) r.pcm.samples.get(i));
    }

    @Test public void refusedAndPartialWritesDoNotAdvanceTheGainAheadOfAcceptedSamples() throws Exception {
        Rig whole = new Rig(48_000, 1);
        Rig partial = new Rig(48_000, 1);
        whole.control.mute(new Object());
        partial.control.mute(new Object());
        partial.pcm.maximum = 7;
        partial.pcm.refusals = 3;
        whole.write(1000, 1_000);
        partial.write(1000, 1_000);
        assertEquals(whole.pcm.samples, partial.pcm.samples);
        assertEquals(1000, partial.pcm.samples.size());
    }

    @Test public void partialStereoFramesKeepBothChannelsAndTheAnchorSampleAligned() throws Exception {
        Rig whole = new Rig(48_000, 2), partial = new Rig(48_000, 2);
        Object first = new Object(), second = new Object();
        whole.control.mute(first); partial.control.mute(second);
        partial.pcm.maximum = 7; partial.pcm.refusals = 3;
        whole.write(1000, 1000); partial.write(1000, 1000);
        whole.control.at(first, new TrackProgress(70_000, 240_000, 0, 2237, 48_000));
        partial.control.at(second, new TrackProgress(70_000, 240_000, 0, 2237, 48_000));
        whole.write(1000, 2000); partial.write(1000, 2000);
        assertEquals(4000, partial.pcm.samples.size());
        for (int i = 0; i < partial.pcm.samples.size(); i++)
            assertEquals("sample " + i, whole.pcm.samples.get(i), partial.pcm.samples.get(i));
        for (int i = 0; i < partial.pcm.samples.size(); i += 2)
            assertEquals(partial.pcm.samples.get(i), partial.pcm.samples.get(i + 1));
        assertTrue(partial.control.reached(second));
    }

    @Test public void outsideTheCutPcmAndOutputDatesStayBitIdentical() throws Exception {
        Rig plain = new Rig(48_000, 2, false);
        Rig enabled = new Rig(48_000, 2);
        short[] input = new short[1920];
        for (int i = 0; i < input.length; i++) input[i] = (short) (i * 71 - 32000);
        plain.feed.writeSound(input, 0, input.length, true, 9000);
        enabled.feed.writeSound(input, 0, input.length, true, 9000);
        assertEquals(plain.pcm.samples, enabled.pcm.samples);
        for (Rig r : new Rig[] {plain, enabled}) {
            r.pcm.reportFrame = 900;
            r.pcm.reportNs = 123456789;
            r.feed.observePosition();
        }
        assertEquals(plain.feed.position().snapshot().samplePosition,
                enabled.feed.position().snapshot().samplePosition);
        assertEquals(123456789, enabled.feed.position().snapshot().atNanoTime);
        assertEquals(plain.feed.buffered(0), enabled.feed.buffered(0));
    }

    @Test public void retainedSoundKeepsOriginalPcmEvenWhileOutputIsMuted() throws Exception {
        Rig r = new Rig(48_000, 1);
        Object gesture = new Object();
        r.control.mute(gesture);
        r.write(2000, 10_000);
        List<SoundPiece> unheard = r.feed.unheard();
        assertFalse(unheard.isEmpty());
        for (SoundPiece piece : unheard)
            for (short sample : piece.samples) assertEquals(12000, sample);
        assertEquals(0, (int) r.pcm.samples.get(1999));
        assertEquals(2000, r.pcm.samples.size());
    }

    @Test public void oldCompletionsCannotReleaseANewerGesture() throws Exception {
        Rig r = new Rig(48_000, 1);
        Object old = new Object(), current = new Object();
        r.control.mute(old);
        r.control.mute(current);
        r.control.release(old);
        r.control.at(old, new TrackProgress(70_000, 240_000, 0, 0, 48_000));
        r.write(1000, 0);
        assertEquals(0, (int) r.pcm.samples.get(999));
        assertFalse(r.control.reached(old));
        assertFalse(r.control.reached(current));
        r.control.clear();
        r.write(1000, 1000);
        assertEquals(12000, (int) r.pcm.samples.get(1999));
    }

    @Test public void aNewGesturePublishedDuringAnOldWriteCannotBeOverwritten() throws Exception {
        Rig r = new Rig(48_000, 1);
        Object old = new Object(), current = new Object();
        r.control.mute(old);
        r.write(1000, 0);
        r.control.at(old, new TrackProgress(70_000, 240_000, 0, 1000, 48_000));
        r.pcm.onWrite = () -> r.control.mute(current);
        r.write(100, 1000);
        assertFalse(r.control.reached(old));
        r.write(1000, 1100);
        assertEquals(0, (int) r.pcm.samples.get(r.pcm.samples.size() - 1));
        assertFalse(r.control.reached(current));
    }

    @Test public void reopeningAfterConfirmationUsesTheFirstPositionedSampleOfTheCurrentStream()
            throws Exception {
        SeekOutputGain gain = new SeekOutputGain();
        Object gesture = new Object();
        gain.mute(gesture);
        SeekOutputGain.Output first = gain.output(48_000, 1);
        Pcm pcm = new Pcm();
        short[] samples = new short[1000]; Arrays.fill(samples, (short) 12000);
        first.write(pcm, samples, 0, samples.length, 0, 0, false);
        gain.at(gesture, new TrackProgress(70_000, 240_000, 0, 400_000, 48_000));
        gain.streamOpened(0);
        first.write(pcm, samples, 0, samples.length, 400_000, 0, false);
        // Another SETUP can replace the new clock before it starts playing.
        gain.streamOpened(0);
        SeekOutputGain.Output next = gain.output(48_000, 1);
        next.write(pcm, samples, 0, samples.length, AudioPosition.NO_POSITION, 0, false);
        for (short sample : pcm.samples) assertEquals(0, sample);
        assertFalse(gain.reached(gesture));
        int from = pcm.samples.size();
        next.write(pcm, samples, 0, samples.length, 1000, 1_000_000_000L, false);
        assertTrue(pcm.samples.get(from) > 0);
        assertEquals(12000, (int) pcm.samples.get(pcm.samples.size() - 1));
        assertEquals("anchor", gain.completed(gesture, 1010));
    }

    @Test public void outputDeadlineUsesPresentationTimeAndNeedsNoMainThreadTick() throws Exception {
        SeekOutputGain gain = new SeekOutputGain();
        Object gesture = new Object();
        gain.mute(gesture);
        gain.deadline(gesture, 4000);
        SeekOutputGain.Output envelope = gain.output(48_000, 1);
        Pcm pcm = new Pcm();
        short[] samples = new short[48_000]; Arrays.fill(samples, (short) 12000);
        envelope.write(pcm, samples, 0, samples.length, 0, 3_500_000_000L, false);
        int opens = 48_000 * 490 / 1000;
        assertEquals(0, (int) pcm.samples.get(opens - 1));
        assertTrue(pcm.samples.get(opens) > 0);
        assertEquals(12000, (int) pcm.samples.get(24_000));
        assertNull(gain.completed(gesture, 3999));
        assertEquals("release_timeout", gain.completed(gesture, 4000));
    }

    @Test public void anchorCompletionIsNotToldUntilItsOutputPresentationDate() throws Exception {
        SeekOutputGain gain = new SeekOutputGain();
        Object gesture = new Object();
        gain.mute(gesture);
        SeekOutputGain.Output envelope = gain.output(48_000, 1);
        gain.at(gesture, new TrackProgress(70_000, 240_000, 0, 1000, 48_000));
        Pcm pcm = new Pcm();
        short[] samples = new short[1000]; Arrays.fill(samples, (short) 12000);
        envelope.write(pcm, samples, 0, samples.length, 1000, 2_000_000_000L, false);
        assertTrue(gain.reached(gesture));
        assertNull(gain.completed(gesture, 2000));
        assertEquals("anchor", gain.completed(gesture, 2010));
    }

    @Test public void aRetiredOutputCannotUseTheNewStreamsAnchor() throws Exception {
        SeekOutputGain gain = new SeekOutputGain();
        Object gesture = new Object(); gain.mute(gesture);
        SeekOutputGain.Output old = gain.output(48_000, 1);
        gain.streamOpened(0);
        gain.at(gesture, new TrackProgress(70_000, 240_000, 0, 200_000, 48_000));
        Pcm pcm = new Pcm();
        short[] samples = new short[1000]; Arrays.fill(samples, (short) 12000);
        old.write(pcm, samples, 0, samples.length, 200_000, 0, false);
        for (short sample : pcm.samples) assertEquals(0, sample);
        assertFalse(gain.reached(gesture));
    }

    @Test public void aRefusedAnchorWriteCannotPublishCompletionOrAdvanceTheEnvelope() throws Exception {
        SeekOutputGain gain = new SeekOutputGain();
        Object gesture = new Object(); gain.mute(gesture);
        SeekOutputGain.Output envelope = gain.output(48_000, 1);
        gain.at(gesture, new TrackProgress(70_000, 240_000, 0, 1000, 48_000));
        Pcm pcm = new Pcm(); pcm.refusals = 1;
        short[] samples = new short[1000]; Arrays.fill(samples, (short) 12000);
        assertEquals(0, envelope.write(pcm, samples, 0, samples.length, 1000, 0, false));
        assertFalse(gain.reached(gesture));
        envelope.write(pcm, samples, 0, samples.length, 1000, 0, false);
        assertEquals(25, (int) pcm.samples.get(0));
    }

    @Test public void heldJoinMeasurementsRemainIdenticalUnderLocalAttenuation() throws Exception {
        Rig plain = new Rig(1000, 1, false), muted = new Rig(1000, 1);
        muted.control.mute(new Object());
        for (Rig r : new Rig[] {plain, muted}) {
            r.feed.reserveHeldDiagnostic(List.of());
            r.feed.sourceHeld(true, AudioPosition.NO_POSITION);
            r.write(800, 10_000);
            r.feed.sourceHeld(false, AudioPosition.NO_POSITION);
            r.write(400, 10_800);
            r.feed.closeDiagnostic();
            MusicJoinLog.awaitAllForTest(r.log);
        }
        assertEquals(1, plain.journal.stream().filter(s -> s.startsWith("Music join:")).count());
        assertEquals(plain.journal, muted.journal);
        assertEquals(0, (int) muted.pcm.samples.get(1199));
        assertEquals(12000, (int) plain.pcm.samples.get(1199));
    }

    @Test public void setupBeforeAnAcceptedAnchorIsAudibleStillUsesTheNewStreamsFirstSound()
            throws Exception {
        SeekOutputGain gain = new SeekOutputGain();
        Object gesture = new Object(); gain.mute(gesture); gain.deadline(gesture, 4000);
        SeekOutputGain.Output first = gain.output(48_000, 1);
        gain.at(gesture, new TrackProgress(70_000, 240_000, 0, 1000, 48_000));
        Pcm old = new Pcm();
        short[] samples = new short[1000]; Arrays.fill(samples, (short) 12000);
        first.write(old, samples, 0, samples.length, 1000, 2_000_000_000L, false);
        assertTrue(gain.reached(gesture));
        assertNull(gain.completed(gesture, 1500));
        gain.streamOpened(0);
        Pcm fresh = new Pcm();
        SeekOutputGain.Output next = gain.output(48_000, 1);
        next.write(fresh, samples, 0, samples.length, AudioPosition.NO_POSITION, 1_500_000_000L, false);
        for (short sample : fresh.samples) assertEquals(0, sample);
        assertFalse(gain.reached(gesture));
        fresh.samples.clear();
        next.write(fresh, samples, 0, samples.length, 200_000, 2_500_000_000L, false);
        assertEquals(25, (int) fresh.samples.get(0));
        assertEquals("anchor", gain.completed(gesture, 2510));
    }

    @Test public void theReleaseDeadlineSurvivesReopeningWhenNoPositionedSoundArrives()
            throws Exception {
        SeekOutputGain gain = new SeekOutputGain();
        Object gesture = new Object(); gain.mute(gesture); gain.deadline(gesture, 4000);
        gain.at(gesture, new TrackProgress(70_000, 240_000, 0, 1000, 48_000));
        gain.streamOpened(0);
        Pcm fresh = new Pcm();
        short[] samples = new short[1000]; Arrays.fill(samples, (short) 12000);
        gain.output(48_000, 1).write(fresh, samples, 0, samples.length, AudioPosition.NO_POSITION,
                3_990_000_000L, false);
        assertEquals(12000, (int) fresh.samples.get(480));
        assertEquals("release_timeout", gain.completed(gesture, 4000));
    }

    @Test public void aCancelledGestureIsNotMutedAgainWhenItsOutputReopens() throws Exception {
        SeekOutputGain gain = new SeekOutputGain();
        Object gesture = new Object(); gain.mute(gesture); gain.release(gesture);
        gain.streamOpened(0);
        Pcm fresh = new Pcm();
        short[] samples = new short[1000]; Arrays.fill(samples, (short) 12000);
        gain.output(48_000, 1).write(fresh, samples, 0, samples.length, 0, 0, false);
        for (short sample : fresh.samples) assertEquals(12000, sample);
    }

    @Test public void setupAfterTheAnchorWasHeardDoesNotStartAnotherCutBeforeMainPolls()
            throws Exception {
        SeekOutputGain gain = new SeekOutputGain();
        Object gesture = new Object(); gain.mute(gesture);
        SeekOutputGain.Output first = gain.output(48_000, 1);
        gain.at(gesture, new TrackProgress(70_000, 240_000, 0, 1000, 48_000));
        short[] samples = new short[1000]; Arrays.fill(samples, (short) 12000);
        first.write(new Pcm(), samples, 0, samples.length, 1000, 2_000_000_000L, false);
        gain.streamOpened(2_020_000_000L);
        Pcm fresh = new Pcm();
        gain.output(48_000, 1).write(fresh, samples, 0, samples.length, 200_000, 2_020_000_000L, false);
        for (short sample : fresh.samples) assertEquals(12000, sample);
        assertEquals("anchor", gain.completed(gesture, 2020));
    }

    @Test public void soundHeldAcrossSetupCannotOpenTheNewStreamsEnvelope() throws Exception {
        SeekOutputGain gain = new SeekOutputGain();
        Object gesture = new Object(); gain.mute(gesture);
        gain.at(gesture, new TrackProgress(70_000, 240_000, 0, 1000, 48_000));
        gain.streamOpened(0);
        Rig r = new Rig(48_000, 1, false);
        r.feed.seekGain(gain);
        r.feed.sourceHeld(true, AudioPosition.NO_POSITION);
        r.write(1000, 200_000);
        for (short sample : r.pcm.samples) assertEquals(0, sample);
        assertFalse(gain.reached(gesture));
        r.feed.sourceHeld(false, AudioPosition.NO_POSITION);
        r.write(1000, 201_000);
        assertEquals(25, (int) r.pcm.samples.get(1000));
        assertTrue(gain.reached(gesture));
    }

    @Test public void setupDuringAnOldWriteCannotPublishThatWritesCompletionIntoTheNewStream()
            throws Exception {
        SeekOutputGain gain = new SeekOutputGain();
        Object gesture = new Object(); gain.mute(gesture);
        SeekOutputGain.Output first = gain.output(48_000, 1);
        gain.at(gesture, new TrackProgress(70_000, 240_000, 0, 1000, 48_000));
        short[] samples = new short[1000]; Arrays.fill(samples, (short) 12000);
        Pcm old = new Pcm(); old.onWrite = () -> gain.streamOpened(1_500_000_000L);
        first.write(old, samples, 0, samples.length, 1000, 2_000_000_000L, false);
        assertFalse(gain.reached(gesture));
        assertNull(gain.completed(gesture, 2500));
        Pcm fresh = new Pcm();
        gain.output(48_000, 1).write(fresh, samples, 0, samples.length, 200_000, 2_500_000_000L, false);
        assertEquals(25, (int) fresh.samples.get(0));
        assertEquals("anchor", gain.completed(gesture, 2510));
    }

    private static final class Rig {
        final Pcm pcm = new Pcm();
        final SeekOutputGain control = new SeekOutputGain();
        final List<String> journal = new ArrayList<>();
        final ReceiverLog log;
        final AudioOutputFeed feed;
        final int channels;
        Rig(int rate, int channels) { this(rate, channels, true); }
        Rig(int rate, int channels, boolean install) {
            this.channels = channels;
            pcm.channels = channels;
            log = new ReceiverLog() {
                public void info(String line) { journal.add(line); }
                public void warn(String line, Throwable failure) { journal.add(line); }
            };
            feed = new AudioOutputFeed(pcm, new AudioOutputTimeline(rate), new AudioSteering(rate),
                    new AudioIncidents(new PlaybackStats(false), ReceiverLog.NONE, rate, 480),
                    log, () -> 1_000_000_000L, () -> false, channels, rate, 0, true, 480);
            if (install) {
                try {
                    var installGain = AudioOutputFeed.class.getDeclaredMethod("seekGain", SeekOutputGain.class);
                    installGain.setAccessible(true);
                    installGain.invoke(feed, control);
                } catch (NoSuchMethodException absentBeforeTheFix) {
                    // The same behavioral probe runs against the previous output pipeline.
                } catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
            }
        }
        void write(int frames, long source) throws Exception {
            short[] samples = new short[frames * channels];
            Arrays.fill(samples, (short) 12000);
            feed.writeSound(samples, 0, samples.length, true, source);
            for (short sample : samples) assertEquals("input is immutable", 12000, sample);
        }
    }

    private static final class Pcm implements PcmOutput {
        final List<Short> samples = new ArrayList<>();
        int channels, refusals, maximum = Integer.MAX_VALUE;
        long reportFrame, reportNs;
        Runnable onWrite;
        public int write(short[] source, int offset, int count) {
            if (onWrite != null) { Runnable once = onWrite; onWrite = null; once.run(); }
            if (refusals-- > 0) return 0;
            int taken = Math.min(count, maximum);
            for (int i = 0; i < taken; i++) samples.add(source[offset + i]);
            return taken;
        }
        public void reopen() {}
        public long consumedFrames() { return 0; }
        public boolean presentation(Presentation into) {
            into.frame = reportFrame; into.nanoTime = reportNs; return true;
        }
        public boolean setSpeed(double speed) { return true; }
        public void setGain(float gain) {}
        public void discard() {}
        public int underruns() { return 0; }
        public void release() {}
    }
}
