package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.AudioFrame;
import tv.mooncast.receiver.airplay.VideoFrame;

/** The replayer as it is run: its command line, what it sends for it, and how it ends. */
public final class ReplaySenderMainTest {
    private static final int PICTURES_PER_FORMAT = 12;
    private static final int AUDIO_FRAMES = 100;
    private static final double PICTURE_MS = 1000.0 / 30;
    private static final double AUDIO_FRAME_MS = 480 * 1000.0 / 44_100;
    private static final double OPENED_MS = 150;

    @Rule public final Timeout limit = Timeout.seconds(30);
    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final ByteArrayOutputStream err = new ByteArrayOutputStream();
    private ReceiverFixture fixture;
    private SyntheticRecording recording;
    private File directory;

    @Before public void start() throws Exception {
        fixture = new ReceiverFixture();
        // A phone upright for 0.4 s, then on its side, with a second of sound.
        H264Clip portrait = ReplayClips.portrait();
        H264Clip landscape = ReplayClips.landscape();
        recording = new SyntheticRecording().format(portrait);
        for (int i = 0; i < PICTURES_PER_FORMAT; i++) {
            recording.picture(portrait, i, OPENED_MS + i * PICTURE_MS, 85);
        }
        recording.format(landscape);
        for (int i = 0; i < PICTURES_PER_FORMAT; i++) {
            recording.picture(landscape, i, OPENED_MS + (PICTURES_PER_FORMAT + i) * PICTURE_MS, 85);
        }
        recording.audioFormat("AAC_ELD 44100 Hz, 2 ch, 480 samples per frame");
        for (int i = 0; i < AUDIO_FRAMES; i++) {
            recording.frame(48_000 + i * 480L, OPENED_MS + i * AUDIO_FRAME_MS, 170,
                    new byte[] {(byte) i, 1, 2, 3});
        }
        directory = folder.newFolder("session-01");
        recording.write(directory);
    }

    @After public void stop() {
        fixture.close();
    }

    @Test public void partAskedForIsReplayedAndTheSessionClosed() throws Exception {
        // From 0.3 s, for half a second: behind the key frame of the upright phone, across
        // the turn, short of the end.
        assertEquals(out() + err(), 0, run("--start", "0.3", "--duration", "0.5"));

        int first = picturesBefore(300);
        int end = picturesBefore(800);
        assertTrue(first > 2 && first < PICTURES_PER_FORMAT && end > PICTURES_PER_FORMAT + 2
                && end < 2 * PICTURES_PER_FORMAT);
        // The pictures since the key frame lead up to the window; the sound starts with it.
        assertEquals(end, fixture.sink.videoFrameCount());
        List<VideoFrame> pictures = fixture.sink.videoFrames();
        assertTrue(pictures.get(0).keyFrame);
        assertTrue(pictures.get(PICTURES_PER_FORMAT).keyFrame);
        assertEquals(2, fixture.sink.videoFormats().size());
        int firstFrame = framesBefore(300);
        int endFrame = framesBefore(800);
        List<AudioFrame> audio = fixture.sink.audioFrames();
        assertEquals(endFrame - firstFrame, audio.size());
        assertEquals(recording.frames.get(firstFrame).position, audio.get(0).samplePosition);
        assertEquals(recording.frames.get(endFrame - 1).position,
                audio.get(audio.size() - 1).samplePosition);
        assertTrue(fixture.sink.saw("audioFormat AAC_ELD 44100 480"));
        assertTrue("the session is closed\n" + fixture.sink.events(),
                fixture.sink.awaitEvent("closed Replay Sender", 5_000));
        assertTrue(out(), out().contains("pictures " + first + " to " + (end - 1)));
        assertTrue(out(), out().contains("Sent " + end + " pictures behind 2 announcements of a "
                + "format (" + first
                + " ahead of the window"));
        assertTrue(out(), out().contains(", " + (endFrame - firstFrame) + " audio frames"));
    }

    @Test public void screenAloneIsReplayedWhateverTheSoundIs() throws Exception {
        // The sound is not even read: an index nobody could read does not matter.
        Files.write(new File(directory, "audio-frames.csv").toPath(),
                "not an index\n".getBytes(StandardCharsets.US_ASCII));
        assertEquals(out() + err(), 0, run("--no-audio", "--name", "Screen Only"));
        assertEquals(2 * PICTURES_PER_FORMAT, fixture.sink.videoFrameCount());
        assertEquals(0, fixture.sink.audioFrameCount());
        assertFalse(fixture.sink.events().toString().contains("audioFormat"));
        assertTrue(fixture.sink.awaitEvent("closed Screen Only", 5_000));

        // With its sound the same directory is refused, and nothing is sent.
        assertEquals(1, run());
        assertTrue(err(), err().contains("audio-frames.csv"));
        assertEquals(1, fixture.sink.sessions().size());
    }

    @Test public void fasterReplayWithItsSoundTakesThatMuchLess() throws Exception {
        assertEquals(out() + err(), 0, run("--speed", "4"));
        assertEquals(2 * PICTURES_PER_FORMAT, fixture.sink.videoFrameCount());
        List<AudioFrame> audio = fixture.sink.audioFrames();
        assertEquals(AUDIO_FRAMES, audio.size());
        for (int i = 0; i < AUDIO_FRAMES; i++) {
            assertEquals(recording.frames.get(i).position, audio.get(i).samplePosition);
        }
        // A quarter of the recorded second, give or take a thread held up.
        double recordedMs = recording.frames.get(AUDIO_FRAMES - 1).arrivalMs
                - recording.frames.get(0).arrivalMs;
        double heardMs = (audio.get(AUDIO_FRAMES - 1).arrivalNanoTime
                - audio.get(0).arrivalNanoTime) / 1e6;
        assertTrue("sound of " + recordedMs + " ms heard in " + heardMs + " ms",
                Math.abs(heardMs - recordedMs / 4) < 100);
        assertTrue(out(), out().contains("at 4.00x"));
    }

    @Test public void partPastTheEndOfTheRecordingIsRefused() throws Exception {
        assertEquals(1, run("--start", "60"));
        assertTrue(err(), err().contains("Nothing to replay"));
        assertTrue(err(), err().contains("the recording ends at 1.2"));
        assertTrue("no session is opened", fixture.sink.sessions().isEmpty());
    }

    @Test public void commandLineThatCannotBeReadIsRefusedWithItsUsage() throws Exception {
        String host = fixture.host();
        String port = Integer.toString(fixture.receiver.port());
        String[][] unreadable = {
                {host, port},
                {host, "port", directory.getPath()},
                {host, port, directory.getPath(), "--fast"},
                {host, port, directory.getPath(), "--start"},
                {host, port, directory.getPath(), "--start", "soon"},
                {host, port, directory.getPath(), "--start", "-1"},
                {host, port, directory.getPath(), "--duration", "0"},
                {host, port, directory.getPath(), "--speed", "0"},
                {host, port, directory.getPath(), "--speed", "NaN"},
        };
        for (String[] args : unreadable) {
            err.reset();
            assertEquals(String.join(" ", args), 2, ReplaySenderMain.run(args, stream(out),
                    stream(err)));
            assertTrue(err(), err().contains("Usage: ReplaySenderMain"));
        }
        assertTrue("no session is opened", fixture.sink.sessions().isEmpty());
    }

    @Test public void receiverThatIsNotThereEndsTheReplayWithAnError() throws Exception {
        int nobody;
        try (ServerSocket taken = new ServerSocket(0)) {
            nobody = taken.getLocalPort();
        }
        assertEquals(1, ReplaySenderMain.run(new String[] {fixture.host(),
                Integer.toString(nobody), directory.getPath()}, stream(out), stream(err)));
        assertTrue(err(), err().contains("Cannot replay"));
    }

    private int run(String... options) throws Exception {
        String[] args = new String[3 + options.length];
        args[0] = fixture.host();
        args[1] = Integer.toString(fixture.receiver.port());
        args[2] = directory.getPath();
        System.arraycopy(options, 0, args, 3, options.length);
        return ReplaySenderMain.run(args, stream(out), stream(err));
    }

    private int picturesBefore(double arrivalMs) {
        int count = 0;
        for (SyntheticRecording.Picture picture : recording.pictures) {
            if (picture.arrivalMs < arrivalMs) count++;
        }
        return count;
    }

    private int framesBefore(double arrivalMs) {
        int count = 0;
        for (SyntheticRecording.Frame frame : recording.frames) {
            if (frame.arrivalMs < arrivalMs) count++;
        }
        return count;
    }

    private static PrintStream stream(ByteArrayOutputStream bytes) {
        return new PrintStream(bytes, true);
    }

    private String out() { return out.toString(); }

    private String err() { return err.toString(); }
}
