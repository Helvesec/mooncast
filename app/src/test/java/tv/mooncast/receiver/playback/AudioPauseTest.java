package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.AudioFormat;
import tv.mooncast.receiver.airplay.AudioFrame;
import tv.mooncast.receiver.airplay.AudioPauseSession;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderClock;
import tv.mooncast.receiver.airplay.SessionInfo;
import tv.mooncast.receiver.airplay.TestSessions;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.airplay.VideoFormat;
import tv.mooncast.receiver.airplay.VideoFrame;

/** The real player thread and its queues, with a controlled decoder and PCM device. */
public class AudioPauseTest {
    private static final int SAMPLES = 352;
    private static final AudioFormat FORMAT = new AudioFormat(AudioFormat.Codec.ALAC,
            44_100, 2, SAMPLES);
    @Rule public final Timeout limit = Timeout.seconds(20);

    private static final class Decoder implements AudioDecoder {
        final List<Integer> decoded = new ArrayList<>();
        int resets;
        short[] held;
        long heldTag;

        @Override public synchronized void decode(byte[] frame, long tag, Output output) {
            int marker = frame[0];
            decoded.add(marker);
            if (held != null) {
                output.onPcm(heldTag, held);
                held = null;
            }
            short[] pcm = new short[SAMPLES * 2];
            Arrays.fill(pcm, (short) (marker * 1000));
            output.onPcm(tag, pcm);
            if (marker == 2) {
                output.onPcm(tag, pcm); // A decoded chunk behind the write in progress.
                // More output still in the decoder when the write of this frame pauses.
                held = pcm;
                heldTag = tag;
            }
        }

        @Override public synchronized void reset() { held = null; resets++; }
        @Override public void release() {}
        synchronized List<Integer> decoded() { return new ArrayList<>(decoded); }
        synchronized int resets() { return resets; }
    }

    private static final class Output implements PcmOutput {
        final CountDownLatch writing = new CountDownLatch(1);
        final CountDownLatch releaseWrite = new CountDownLatch(1);
        final CountDownLatch discarded = new CountDownLatch(1);
        private final List<Short> buffered = new ArrayList<>();
        private final List<Integer> sounds = new ArrayList<>();
        volatile int holdMarker;
        int discards;
        private int soundWrites;
        private float gain;
        private long writtenFrames;
        private long firstSoundFrame = -1;
        private long reportedFrame = -1;
        private long reportedNs;
        private long observations;

        @Override public int write(short[] samples, int offset, int count) {
            boolean sound = false;
            boolean held = false;
            int marker = holdMarker;
            for (int i = offset; i < offset + count; i++) {
                sound |= samples[i] != 0;
                held |= marker != 0 && samples[i] == marker * 1000;
            }
            if (held) {
                writing.countDown();
                try {
                    assertTrue("the test released the write", releaseWrite.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException closing) {
                    Thread.currentThread().interrupt();
                    return 0;
                }
            }
            synchronized (this) {
                if (sound) {
                    if (firstSoundFrame < 0) firstSoundFrame = writtenFrames;
                    soundWrites++;
                    int peak = 0;
                    for (int i = offset; i < offset + count; i++) peak = Math.max(peak, samples[i]);
                    sounds.add(peak / 1000);
                }
                for (int i = offset; i < offset + count; i++) buffered.add(samples[i]);
                writtenFrames += count / 2;
                notifyAll();
            }
            return count;
        }

        synchronized void awaitSound(int marker) throws InterruptedException {
            long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (!buffered.contains((short) (marker * 1000))) {
                long left = until - System.nanoTime();
                assertTrue("sound " + marker + " reached the PCM output", left > 0);
                TimeUnit.NANOSECONDS.timedWait(this, left);
            }
        }

        synchronized int soundWrites() { return soundWrites; }
        synchronized boolean empty() { return sounds.isEmpty(); }
        synchronized boolean contains(int marker) {
            return sounds.contains(marker);
        }
        synchronized int discards() { return discards; }
        synchronized void awaitDiscards(int wanted) throws InterruptedException {
            long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (discards < wanted) {
                long left = until - System.nanoTime();
                assertTrue("PCM output discarded " + wanted + " times", left > 0);
                TimeUnit.NANOSECONDS.timedWait(this, left);
            }
        }
        synchronized void awaitWorker() throws InterruptedException {
            long wanted = observations + 2;
            long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (observations < wanted) {
                long left = until - System.nanoTime();
                assertTrue("the audio worker observed its output", left > 0);
                TimeUnit.NANOSECONDS.timedWait(this, left);
            }
        }
        @Override public synchronized void discard() {
            buffered.clear();
            sounds.clear();
            writtenFrames = 0;
            firstSoundFrame = -1;
            reportedFrame = -1;
            discards++;
            discarded.countDown();
            notifyAll();
        }
        @Override public long consumedFrames() { return 0; }
        synchronized void reportSoundPlayed(int frames) {
            assertTrue(firstSoundFrame >= 0);
            reportedFrame = firstSoundFrame + frames;
            reportedNs = System.nanoTime();
        }
        @Override public synchronized boolean presentation(Presentation into) {
            observations++;
            notifyAll();
            if (reportedFrame < 0) return false;
            into.frame = reportedFrame;
            into.nanoTime = reportedNs;
            return true;
        }
        @Override public boolean setSpeed(double factor) { return true; }
        @Override public synchronized void setGain(float value) { gain = value; }
        synchronized float gain() { return gain; }
        @Override public int underruns() { return 0; }
        @Override public void reopen() { throw new AssertionError("unexpected reopen"); }
        @Override public void release() {}
    }

    private static final class Devices implements AudioPlayer.Devices {
        final Decoder decoder = new Decoder();
        final Output output = new Output();
        @Override public AudioDecoder decoder(AudioFormat format) { return decoder; }
        @Override public PcmOutput output(AudioFormat format, ReceiverLog log) { return output; }
    }

    private static final class Rig implements AutoCloseable {
        final LinkedBlockingQueue<Devices> opened = new LinkedBlockingQueue<>();
        final PlaybackSink sink;
        final AudioRenderer renderer;
        final SessionInfo session;
        Devices device;
        long position;
        Supplier<AudioPosition.Snapshot> audioPosition;

        AudioPauseSession realSession;

        Rig() throws Exception { this(false); }

        Rig(boolean actualSession) throws Exception {
            this(actualSession, true);
        }

        Rig(boolean actualSession, boolean withSound) throws Exception {
            PlaybackDelay delay = new PlaybackDelay();
            PlaybackStats stats = new PlaybackStats(false);
            renderer = new AudioRenderer(delay, stats, ReceiverLog.NONE,
                    new AudioPlayer.Devices() {
                        private Devices current;
                        @Override public AudioDecoder decoder(AudioFormat format) {
                            current = new Devices();
                            return current.decoder;
                        }
                        @Override public PcmOutput output(AudioFormat format, ReceiverLog log) {
                            opened.add(current);
                            return current.output;
                        }
                    });
            sink = new PlaybackSink(new PlaybackSink.Pictures() {
                @Override public void onSessionOpened(SenderClock clock) {}
                @Override public void onFormat(VideoFormat format) {}
                @Override public void onFrame(VideoFrame frame) {}
                @Override public void onClosed() {}
                @Override public void onSessionClosed() {}
                @Override public void setCovered(boolean covered) {}
            }, renderer, delay, stats, new PlaybackSink.Host() {
                @Override public void onAudioPosition(Supplier<AudioPosition.Snapshot> source) {
                    audioPosition = source;
                }
                @Override public void onSessionOpened(SessionInfo info) {}
                @Override public void onSessionClosed() {}
            });
            if (actualSession) {
                realSession = new AudioPauseSession(sink, withSound);
                session = realSession.info();
                if (withSound) awaitDevice();
            } else {
                SenderClock clock = new SenderClock();
                clock.onExchange(0, 0, 0, 0);
                session = TestSessions.of("Phone", clock);
                sink.onSessionOpened(session);
                openStream();
            }
        }

        void openStream() throws Exception {
            sink.onAudioFormat(FORMAT);
            awaitDevice();
        }

        void awaitDevice() throws Exception {
            device = opened.poll(5, TimeUnit.SECONDS);
            assertNotNull("player opened its device", device);
        }

        void send(int marker) throws Exception {
            Constructor<AudioFrame> made = AudioFrame.class.getDeclaredConstructor(byte[].class,
                    long.class, long.class, long.class);
            made.setAccessible(true);
            sink.onAudioFrame(made.newInstance(new byte[] {(byte) marker}, position,
                    System.nanoTime() + 2_000_000_000L, 0L));
            position += SAMPLES;
        }

        void pause(TrackPlaybackState state) throws Exception {
            sink.onTrackPlaybackState(state);
            assertTrue("PCM output discarded", device.output.discarded.await(5, TimeUnit.SECONDS));
        }

        @Override public void close() {
            if (device != null) device.output.releaseWrite.countDown();
            if (realSession != null) realSession.close();
            else sink.onSessionClosed(session);
        }
    }

    @Test public void theHostObservesPlayedSamplesRatherThanReceivedOrWrittenFrames() throws Exception {
        try (Rig rig = new Rig()) {
            assertNotNull("the sink connected the output source", rig.audioPosition);
            assertNull(rig.audioPosition.get());
            rig.send(1);
            rig.device.output.awaitSound(1);
            assertNull("writing ahead does not mean it was heard", rig.audioPosition.get());
            rig.device.output.reportSoundPlayed(SAMPLES / 2);
            awaitPosition(rig.audioPosition, SAMPLES / 2);
            assertEquals(44_100, rig.audioPosition.get().sampleRate);
            rig.sink.onAudioFlush();
            assertTrue(rig.device.output.discarded.await(5, TimeUnit.SECONDS));
            awaitPosition(rig.audioPosition, -1);
            rig.send(3);
            rig.device.output.awaitSound(3);
            rig.device.output.reportSoundPlayed(SAMPLES / 2);
            awaitPosition(rig.audioPosition, SAMPLES + SAMPLES / 2);
            rig.sink.onAudioClosed();
            assertNull("closing the stream clears its output observation", rig.audioPosition.get());
        }
    }

    private static void awaitPosition(Supplier<AudioPosition.Snapshot> source, long wanted)
            throws InterruptedException {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (true) {
            AudioPosition.Snapshot heard = source.get();
            if (wanted < 0 ? heard == null : heard != null && heard.samplePosition == wanted) return;
            assertTrue("played sample " + wanted + " reached the host", System.nanoTime() < until);
            Thread.sleep(1);
        }
    }

    @Test public void pauseDiscardsOldSoundOnceAndRejectsFramesUntilPlaying() throws Exception {
        for (TrackPlaybackState state : new TrackPlaybackState[] {
                TrackPlaybackState.PAUSED, TrackPlaybackState.STOPPED}) {
            try (Rig rig = new Rig()) {
                rig.sink.onTrackPlaybackState(TrackPlaybackState.PLAYING);
                rig.send(1);
                rig.device.output.awaitSound(1);
                rig.device.output.holdMarker = 2;
                rig.send(2);
                assertTrue(rig.device.output.writing.await(5, TimeUnit.SECONDS));
                rig.send(3); // Compressed frame waiting behind the write in progress.
                rig.sink.onTrackPlaybackState(state);
                rig.send(4); // Arrives after the pause, before the purge runs.
                rig.device.output.holdMarker = 0;
                rig.device.output.releaseWrite.countDown();
                assertTrue(rig.device.output.discarded.await(5, TimeUnit.SECONDS));
                rig.device.output.awaitWorker();
                assertFalse("old output is gone", rig.device.output.contains(1));
                assertFalse("decoded sound waiting behind the old write is gone",
                        rig.device.output.contains(2));
                assertEquals(1, rig.device.decoder.resets());
                rig.sink.onTrackPlaybackState(state);
                rig.sink.onTrackPlaybackState(TrackPlaybackState.STOPPED);
                rig.send(5);
                rig.device.output.awaitWorker();
                assertTrue("the paused output stays empty", rig.device.output.empty());
                assertTrue(rig.sink.soundPaused());
                assertTrue(rig.renderer.trackPaused());
                assertFalse(rig.sink.soundArrives(TimeUnit.SECONDS.toNanos(5)));
                assertEquals(List.of(1, 2), rig.device.decoder.decoded());
                assertEquals(1, rig.device.output.discards());
                rig.sink.onTrackPlaybackState(TrackPlaybackState.PLAYING);
                assertFalse(rig.sink.soundPaused());
                rig.send(6);
                rig.device.output.awaitSound(6);
                assertEquals("frames received during pause are not replayed",
                        List.of(1, 2, 6), rig.device.decoder.decoded());
            }
        }
    }

    @Test public void playingStateDoesNotCutTheWriteOrQueuedSound() throws Exception {
        try (Rig rig = new Rig()) {
            rig.device.output.holdMarker = 1;
            rig.send(1);
            assertTrue(rig.device.output.writing.await(5, TimeUnit.SECONDS));
            rig.send(3);
            rig.sink.onTrackPlaybackState(TrackPlaybackState.PLAYING);
            rig.device.output.holdMarker = 0;
            rig.device.output.releaseWrite.countDown();
            rig.device.output.awaitSound(3);
            assertEquals(List.of(1, 3), rig.device.decoder.decoded());
            assertEquals(0, rig.device.output.discards());
            assertEquals(0, rig.device.decoder.resets());
        }
    }

    @Test public void initialPauseAfterFlushArtworkAndProgressDiscardsSoundAndBlocksFrames()
            throws Exception {
        for (int state : new int[] {2, 3}) {
            try (Rig rig = new Rig(true)) {
                rig.sink.onAudioFlush();
                assertTrue(rig.device.output.discarded.await(5, TimeUnit.SECONDS));
                rig.sink.onTrackArtwork(new byte[] {1, 2, 3});
                rig.sink.onTrackProgress(new TrackProgress(1000, 60_000, 0));
                rig.device.output.holdMarker = 1;
                rig.send(1);
                assertTrue(rig.device.output.writing.await(5, TimeUnit.SECONDS));
                rig.send(3);
                rig.realSession.caps(state); // No prior playing state in this stream.
                assertTrue(rig.sink.soundPaused());
                rig.send(4);
                rig.device.output.holdMarker = 0;
                rig.device.output.releaseWrite.countDown();
                rig.device.output.awaitDiscards(2);
                rig.device.output.awaitWorker();
                assertTrue("an initial pause clears old sound", rig.device.output.empty());
                assertEquals(List.of(1), rig.device.decoder.decoded());
                rig.realSession.caps(1);
                rig.send(5);
                rig.device.output.awaitSound(5);
                assertEquals(List.of(1, 5), rig.device.decoder.decoded());
                assertEquals(2, rig.device.output.discards());
            }
        }
    }

    @Test public void capsOneAndFourResumePausedSoundWithoutProgressOrFlush() throws Exception {
        for (int playing : new int[] {1, 4}) {
            int paused = playing == 1 ? 2 : 3;
            try (Rig rig = new Rig(true)) {
                rig.realSession.caps(playing);
                assertFalse(rig.sink.soundPaused());
                rig.send(1);
                rig.device.output.awaitSound(1);
                rig.realSession.caps(paused);
                assertTrue(rig.sink.soundPaused());
                assertTrue(rig.device.output.discarded.await(5, TimeUnit.SECONDS));
                rig.send(2);
                rig.realSession.caps(playing);
                assertFalse(rig.sink.soundPaused());
                rig.send(3);
                rig.device.output.awaitSound(3);
                rig.device.output.holdMarker = 4;
                rig.send(4);
                assertTrue(rig.device.output.writing.await(5, TimeUnit.SECONDS));
                rig.send(5);
                rig.realSession.caps(paused);
                rig.device.output.holdMarker = 0;
                rig.device.output.releaseWrite.countDown();
                rig.send(6);
                rig.device.output.awaitDiscards(2);
                rig.device.output.awaitWorker();
                assertTrue(rig.device.output.empty());
                rig.realSession.caps(playing);
                rig.send(7);
                rig.device.output.awaitSound(7);
                assertEquals(List.of(1, 3, 4, 7), rig.device.decoder.decoded());
                assertFalse(rig.device.output.contains(3));
                assertEquals(2, rig.device.output.discards());
            }
        }
    }

    @Test public void reopenedStreamHonorsItsOwnInitialPause() throws Exception {
        try (Rig rig = new Rig()) {
            rig.sink.onTrackPlaybackState(TrackPlaybackState.PLAYING);
            rig.sink.onAudioClosed();
            rig.openStream();
            rig.send(1);
            rig.device.output.awaitSound(1);
            rig.sink.onTrackPlaybackState(TrackPlaybackState.PAUSED);
            rig.send(3);
            rig.device.output.awaitDiscards(1);
            rig.device.output.awaitWorker();
            assertTrue(rig.device.output.empty());
            rig.sink.onTrackPlaybackState(TrackPlaybackState.PLAYING);
            rig.send(4);
            rig.device.output.awaitSound(4);
            assertEquals(List.of(1, 4), rig.device.decoder.decoded());
            assertEquals(1, rig.device.output.discards());
        }
    }

    @Test public void progressAndFlushCannotResumeAnExplicitPause() throws Exception {
        try (Rig rig = new Rig(true)) {
            rig.realSession.caps(1);
            rig.send(1);
            rig.device.output.awaitSound(1);
            rig.realSession.caps(2);
            rig.device.output.awaitDiscards(1);
            rig.sink.onTrackProgress(new TrackProgress(1000, 60_000, 0));
            rig.send(3);
            rig.sink.onAudioFlush();
            rig.device.output.awaitDiscards(2);
            rig.send(4);
            rig.device.output.awaitWorker();
            assertTrue(rig.device.output.empty());
            assertEquals(List.of(1), rig.device.decoder.decoded());
            assertFalse(rig.sink.soundArrives(TimeUnit.SECONDS.toNanos(5)));
            assertTrue(rig.sink.soundPaused());
            rig.realSession.caps(1);
            rig.send(5);
            rig.device.output.awaitSound(5);
            assertEquals(List.of(1, 5), rig.device.decoder.decoded());
        }
    }

    @Test public void aSenderWithoutPlayerStatesKeepsPlayingAcrossProgressAndFlush()
            throws Exception {
        try (Rig rig = new Rig(true)) {
            rig.send(1);
            rig.device.output.awaitSound(1);
            rig.sink.onTrackProgress(new TrackProgress(1000, 60_000, 0));
            rig.send(3);
            rig.device.output.awaitSound(3);
            rig.sink.onAudioFlush();
            rig.device.output.awaitDiscards(1);
            rig.send(4);
            rig.device.output.awaitSound(4);
            assertEquals(List.of(1, 3, 4), rig.device.decoder.decoded());
            assertEquals(1, rig.device.output.discards());
            assertTrue(rig.sink.soundArrives(TimeUnit.SECONDS.toNanos(5)));
            assertFalse(rig.sink.soundPaused());
        }
    }

    @Test public void aPauseBeforeTheFirstFormatWaitsForAnExplicitPlayingState() throws Exception {
        for (int state : new int[] {2, 3}) {
            try (Rig rig = new Rig(true, false)) {
                rig.realSession.caps(state);
                assertTrue("a pause is effective before the output exists", rig.sink.soundPaused());
                rig.realSession.audioSetup();
                rig.awaitDevice();
                rig.device.output.awaitDiscards(1);
                rig.send(1);
                rig.device.output.awaitWorker();
                assertTrue(rig.device.output.empty());
                assertEquals(List.of(), rig.device.decoder.decoded());
                rig.realSession.caps(1);
                assertFalse(rig.sink.soundPaused());
                rig.send(3);
                rig.device.output.awaitSound(3);
                assertEquals(List.of(3), rig.device.decoder.decoded());
                assertEquals(1, rig.device.output.discards());
            }
        }
    }

    @Test public void aPauseClearsThePlayedPositionUntilResumedSoundIsPresented() throws Exception {
        try (Rig rig = new Rig(true)) {
            rig.realSession.caps(1);
            rig.send(1);
            rig.device.output.awaitSound(1);
            rig.device.output.reportSoundPlayed(SAMPLES / 2);
            awaitPosition(rig.audioPosition, SAMPLES / 2);
            Object generation = rig.audioPosition.get().generation;
            rig.realSession.caps(2);
            rig.device.output.awaitDiscards(1);
            awaitPosition(rig.audioPosition, -1);
            rig.send(3);
            rig.device.output.awaitWorker();
            assertNull(rig.audioPosition.get());
            rig.realSession.caps(1);
            rig.send(4);
            rig.device.output.awaitSound(4);
            assertNull("resumed writes are still not presentation", rig.audioPosition.get());
            rig.device.output.reportSoundPlayed(SAMPLES / 2);
            awaitPosition(rig.audioPosition, 2 * SAMPLES + SAMPLES / 2);
            assertFalse("discard starts a new observation generation",
                    generation == rig.audioPosition.get().generation);
        }
    }

    @Test public void screenSetupBeforeTheAudioFormatCancelsItsPendingPause() throws Exception {
        try (Rig rig = new Rig(true, false)) {
            rig.realSession.caps(2);
            assertTrue(rig.sink.soundPaused());
            rig.realSession.screenSetup();
            assertFalse(rig.sink.soundPaused());
            rig.realSession.audioSetup();
            rig.awaitDevice();
            rig.realSession.caps(3);
            rig.send(1);
            rig.device.output.awaitSound(1);
            assertFalse(rig.sink.soundPaused());
            assertTrue(rig.sink.soundArrives(TimeUnit.SECONDS.toNanos(5)));
            assertEquals(0, rig.device.output.discards());
        }
    }

    @Test public void aNewSessionDoesNotInheritAPauseReceivedBeforeItsAudioFormat() throws Exception {
        try (Rig rig = new Rig(true, false)) {
            rig.realSession.caps(2);
            assertTrue(rig.sink.soundPaused());
            rig.sink.onSessionOpened(rig.session);
            assertFalse(rig.sink.soundPaused());
            rig.realSession.audioSetup();
            rig.awaitDevice();
            rig.send(1);
            rig.device.output.awaitSound(1);
            assertEquals(0, rig.device.output.discards());
        }
    }

    @Test public void replacingTheAudioFormatDoesNotInheritItsPause() throws Exception {
        try (Rig rig = new Rig()) {
            rig.send(1);
            rig.device.output.awaitSound(1);
            rig.pause(TrackPlaybackState.PAUSED);
            assertTrue(rig.sink.soundPaused());
            rig.openStream();
            assertFalse(rig.sink.soundPaused());
            rig.send(3);
            rig.device.output.awaitSound(3);
            assertEquals(List.of(3), rig.device.decoder.decoded());
            assertEquals(0, rig.device.output.discards());
        }
    }

    @Test public void playerStatesDoNotPauseTheSoundOfAMirroredScreen() throws Exception {
        try (Rig rig = new Rig()) {
            rig.sink.onTrackPlaybackState(TrackPlaybackState.PLAYING);
            rig.sink.onVideoFormat(null);
            rig.send(1);
            rig.device.output.awaitSound(1);
            rig.sink.onTrackPlaybackState(TrackPlaybackState.PAUSED);
            rig.sink.onTrackPlaybackState(TrackPlaybackState.STOPPED);
            rig.sink.onVideoClosed();
            rig.send(3);
            rig.device.output.awaitSound(3);
            assertEquals(0, rig.device.output.discards());
        }
    }

    @Test public void picturesStartingAfterPausedMusicRestoreTheirSound() throws Exception {
        try (Rig rig = new Rig()) {
            rig.sink.onTrackPlaybackState(TrackPlaybackState.PLAYING);
            rig.send(1);
            rig.device.output.awaitSound(1);
            rig.pause(TrackPlaybackState.PAUSED);
            rig.sink.onVideoFormat(null);
            rig.send(3);
            rig.device.output.awaitSound(3);
        }
    }

    @Test public void screenSetupProtectsAudioBeforeItsFirstConfiguration() throws Exception {
        for (TrackPlaybackState state : new TrackPlaybackState[] {
                TrackPlaybackState.PAUSED, TrackPlaybackState.STOPPED}) {
            try (Rig rig = new Rig(true)) {
                rig.sink.onTrackPlaybackState(TrackPlaybackState.PLAYING);
                rig.realSession.screenSetup();
                rig.send(1);
                rig.device.output.awaitSound(1);
                rig.realSession.state(state);
                rig.send(3);
                rig.device.output.awaitSound(3);
                assertFalse(rig.sink.soundPaused());
                assertTrue(rig.sink.soundArrives(TimeUnit.SECONDS.toNanos(5)));
                assertEquals("screen audio was never discarded", 0, rig.device.output.discards());
            }
        }
    }

    @Test public void screenSetupResumesPausedMusicBeforeItsFirstConfiguration() throws Exception {
        try (Rig rig = new Rig(true)) {
            rig.sink.onTrackPlaybackState(TrackPlaybackState.PLAYING);
            rig.send(1);
            rig.device.output.awaitSound(1);
            rig.pause(TrackPlaybackState.PAUSED);
            assertTrue(rig.sink.soundPaused());
            rig.realSession.screenSetup();
            assertFalse(rig.sink.soundPaused());
            rig.send(3);
            rig.device.output.awaitSound(3);
            assertTrue(rig.sink.soundArrives(TimeUnit.SECONDS.toNanos(5)));
        }
    }

    @Test public void aNewMusicSessionDoesNotKeepThePreviousScreenProtection() throws Exception {
        try (Rig rig = new Rig()) {
            rig.sink.onVideoOpened();
            rig.sink.onSessionClosed(rig.session);
            rig.sink.onSessionOpened(rig.session);
            rig.openStream();
            rig.sink.onTrackPlaybackState(TrackPlaybackState.PLAYING);
            rig.send(1);
            rig.device.output.awaitSound(1);
            rig.pause(TrackPlaybackState.PAUSED);
            assertTrue(rig.device.output.empty());
        }
    }

    @Test public void reopeningAloneResumesSoundWithoutFlushProgressOrPlayingState() throws Exception {
        try (Rig rig = new Rig()) {
            rig.sink.onTrackPlaybackState(TrackPlaybackState.PLAYING);
            rig.send(1);
            rig.device.output.awaitSound(1);
            rig.pause(TrackPlaybackState.PAUSED);
            rig.send(2);
            assertTrue(rig.sink.soundPaused());
            rig.sink.onAudioClosed();
            rig.openStream();
            assertFalse(rig.sink.soundPaused());
            rig.send(3);
            rig.device.output.awaitSound(3);
            assertEquals(List.of(3), rig.device.decoder.decoded());
            assertEquals("the new stream needed no flush", 0, rig.device.output.discards());
        }
    }

    @Test public void pauseAndResumeKeepTheReducedVolumeAndLocalSilence() throws Exception {
        for (boolean silenced : new boolean[] {false, true}) {
            try (Rig rig = new Rig()) {
                rig.sink.onVolume(-15);
                rig.renderer.setSilenced(silenced);
                rig.renderer.setFocusAudible(rig.session.clock, true);
                float expected = silenced ? 0 : VolumeGain.fromDecibels(-15);
                assertTrue(expected < 1);
                rig.sink.onTrackPlaybackState(TrackPlaybackState.PLAYING);
                rig.send(1);
                rig.device.output.awaitSound(1);
                assertEquals(expected, rig.device.output.gain(), 0.0001f);
                rig.pause(TrackPlaybackState.PAUSED);
                rig.sink.onTrackPlaybackState(TrackPlaybackState.PLAYING);
                rig.send(3);
                rig.device.output.awaitSound(3);
                assertEquals("pause did not reset the gain", expected,
                        rig.device.output.gain(), 0.0001f);
                rig.renderer.setSilenced(false);
                rig.send(4);
                rig.device.output.awaitSound(4);
                assertEquals("unmuting restores the sender's reduced volume",
                        VolumeGain.fromDecibels(-15), rig.device.output.gain(), 0.0001f);
            }
        }
    }
}
