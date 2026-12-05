package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.locks.LockSupport;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.AirPlayReceiver;
import tv.mooncast.receiver.airplay.AudioFrame;
import tv.mooncast.receiver.airplay.ReceiverConfig;
import tv.mooncast.receiver.airplay.ReceiverIdentity;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.VideoFormat;
import tv.mooncast.receiver.airplay.VideoFrame;

/**
 * The round trip the replayer exists for: a session the harness itself recorded, with the
 * sink a real sender is recorded with, is replayed to a second receiver, which gets what
 * the first one got.
 */
public final class RecordAndReplayTest {
    private static final int PICTURES_PER_FORMAT = 6;
    private static final int AUDIO_FRAMES = 40;
    private static final long FIRST_POSITION = 2_665_286_576L;

    @Rule public final Timeout limit = Timeout.seconds(30);
    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    private final List<String> recorderLog = new ArrayList<>();
    private AirPlayReceiver recorder;
    private ReceiverFixture fixture;

    @Before public void start() throws Exception {
        ReceiverLog log = new ReceiverLog() {
            @Override public void info(String message) { remember(message); }
            @Override public void warn(String message, Throwable cause) {
                remember("! " + message + (cause == null ? "" : ": " + cause));
            }
        };
        recorder = new AirPlayReceiver(ReceiverConfig
                .builder("Recorder", ReceiverIdentity.generate())
                .bindAddress(InetAddress.getLoopbackAddress())
                .controlPort(0)
                .log(log)
                .build(), new RecordingSink(folder.getRoot(), log));
        recorder.start();
        fixture = new ReceiverFixture();
    }

    @After public void stop() {
        recorder.close();
        fixture.close();
    }

    @Test public void sessionTheHarnessRecordedIsReplayedAsItWas() throws Exception {
        H264Clip portrait = ReplayClips.portrait();
        H264Clip landscape = ReplayClips.landscape();
        List<byte[]> sentAudio = recordPhoneTurnedOnItsSide(portrait, landscape);

        try (RecordedSession session = RecordedSession.open(new File(folder.getRoot(), "session-01"))) {
            List<RecordedVideo.Picture> recorded = session.video().pictures();
            assertEquals("pictures recorded\n" + recorderLog(), 2 * PICTURES_PER_FORMAT,
                    recorded.size());
            assertEquals(2, session.video().formatCount());
            assertEquals(AUDIO_FRAMES, session.audio().frames().size());

            ReplayWindow window = ReplayWindow.of(session, 0, Double.POSITIVE_INFINITY, true);
            SessionReplay replay = new SessionReplay(session, window, 1);
            FakeSender sender = fixture.sender(replay.options(new FakeSender.Options()));
            replay.open(sender);
            replay.start(sender);
            assertTrue("replay finished", replay.awaitFinished(20_000));
            assertNull(replay.failure());
            assertTrue("all pictures received\n" + fixture.log(), fixture.sink.await(
                    () -> fixture.sink.videoFrameCount() == 2 * PICTURES_PER_FORMAT, 10_000));
            assertTrue("all audio frames received\n" + fixture.log(), fixture.sink.await(
                    () -> fixture.sink.audioFrameCount() == AUDIO_FRAMES, 10_000));

            List<VideoFormat> formats = fixture.sink.videoFormats();
            assertEquals(2, formats.size());
            assertArrayEquals(portrait.spsAnnexB(), formats.get(0).sps);
            assertArrayEquals(portrait.ppsAnnexB(), formats.get(0).pps);
            assertArrayEquals(landscape.spsAnnexB(), formats.get(1).sps);
            assertArrayEquals(landscape.ppsAnnexB(), formats.get(1).pps);
            assertTrue(fixture.sink.saw("audioFormat AAC_ELD 44100 480"));

            List<VideoFrame> frames = fixture.sink.videoFrames();
            for (int i = 0; i < 2 * PICTURES_PER_FORMAT; i++) {
                H264Clip clip = i < PICTURES_PER_FORMAT ? portrait : landscape;
                assertArrayEquals("picture " + i,
                        clip.accessUnits().get(i % PICTURES_PER_FORMAT).annexB(),
                        frames.get(i).annexB);
                // Stamped as far after the first picture as its sender stamped it, to what
                // the index rounds away.
                double recordedMs = recorded.get(i).senderMs - recorded.get(0).senderMs;
                long stampNs = frames.get(i).senderTimeNs - frames.get(0).senderTimeNs;
                assertTrue("picture " + i + " stamped " + stampNs + " ns after the first, recorded "
                        + recordedMs + " ms", Math.abs(stampNs - recordedMs * 1e6) <= 3_000);
            }
            assertTrue(frames.get(0).keyFrame);
            assertTrue(frames.get(PICTURES_PER_FORMAT).keyFrame);

            List<AudioFrame> audio = fixture.sink.audioFrames();
            for (int i = 0; i < AUDIO_FRAMES; i++) {
                assertEquals("position of audio frame " + i, FIRST_POSITION + i * 480L,
                        audio.get(i).samplePosition);
                assertArrayEquals("audio frame " + i, sentAudio.get(i), audio.get(i).payload);
            }
        }
    }

    /**
     * Plays a short session to the recording receiver: pictures upright, a pause, pictures
     * on the side, stamped 100 ms ahead, with AAC-ELD frames due 170 ms after they leave.
     * Returns the audio frames sent.
     */
    private List<byte[]> recordPhoneTurnedOnItsSide(H264Clip portrait, H264Clip landscape)
            throws Exception {
        List<byte[]> sentAudio = new ArrayList<>();
        try (FakeSender sender = new FakeSender(InetAddress.getLoopbackAddress().getHostAddress(),
                recorder.port(), new FakeSender.Options().audioFormat(SenderAudioFormat.AAC_ELD))) {
            sender.connect();
            sender.info();
            sender.pair();
            sender.setupSession();
            sender.setupScreen();
            sender.setupAudio();
            sender.record();
            sender.audio().sendSync(FIRST_POSITION, sender.clock().nowNs() + 170_000_000L, true);
            int audioFrame = 0;
            for (int i = 0; i < 2 * PICTURES_PER_FORMAT; i++) {
                H264Clip clip = i < PICTURES_PER_FORMAT ? portrait : landscape;
                if (i % PICTURES_PER_FORMAT == 0) {
                    if (i > 0) LockSupport.parkNanos(150_000_000L);
                    sender.screen().sendConfiguration(clip.decoderConfiguration());
                }
                sender.screen().sendPicture(
                        clip.accessUnits().get(i % PICTURES_PER_FORMAT).lengthPrefixed(),
                        sender.clock().nowNs() + 100_000_000L);
                for (int burst = 0; burst < 3; burst++, audioFrame++) {
                    byte[] payload = new byte[50 + audioFrame];
                    java.util.Arrays.fill(payload, (byte) (audioFrame + 1));
                    sentAudio.add(payload);
                    sender.audio().sendFrame(audioFrame, FIRST_POSITION + audioFrame * 480L,
                            payload, audioFrame == 0);
                    LockSupport.parkNanos(7_000_000L);
                }
            }
            for (; audioFrame < AUDIO_FRAMES; audioFrame++) {
                byte[] payload = new byte[50 + audioFrame];
                java.util.Arrays.fill(payload, (byte) (audioFrame + 1));
                sentAudio.add(payload);
                sender.audio().sendFrame(audioFrame, FIRST_POSITION + audioFrame * 480L, payload,
                        false);
            }
            // The recorder closes its files when the session ends.
            LockSupport.parkNanos(100_000_000L);
            sender.teardownStreams();
            assertTrue("recorder closed the session", sender.teardownSession(5_000));
        }
        return sentAudio;
    }

    private synchronized void remember(String line) { recorderLog.add(line); }

    private synchronized String recorderLog() { return String.join("\n", recorderLog); }
}
