package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.VideoFormat;
import tv.mooncast.receiver.airplay.VideoFrame;

/**
 * The synthetic session the test matrix replays ({@code bench/matrix/make_recording.py}) is
 * one the harness reads and replays: its pictures where the index says, a format announced
 * in front of each part, its sound in the encoding it names.
 *
 * <p>The script is run as the matrix runs it. A machine without Python skips these tests.
 */
public final class MatrixRecordingTest {
    private static final String[] PYTHONS = {"/opt/homebrew/bin/python3", "/usr/bin/python3"};

    @Rule public final Timeout limit = Timeout.seconds(60);
    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    @Test public void aSessionOfTwoSizesIsReadWhereItsIndexSays() throws Exception {
        File directory = make("--pcm-tone", "--fps", "30",
                clip("replay-landscape-360x166-30fps-1s.h264") + ":0.5",
                clip("replay-portrait-166x360-30fps-1s.h264") + ":1.2",
                clip("replay-landscape-360x166-30fps-1s.h264") + ":0.3");

        H264Clip landscape = ReplayClips.landscape();
        H264Clip portrait = ReplayClips.portrait();
        try (RecordedSession session = RecordedSession.open(directory)) {
            List<RecordedVideo.Picture> pictures = session.video().pictures();
            assertEquals(15 + 36 + 9, pictures.size());
            assertEquals(3, session.video().formatCount());
            for (int i = 0; i < pictures.size(); i++) {
                RecordedVideo.Picture picture = pictures.get(i);
                // A format in front of the first picture of each part, and nowhere else.
                assertEquals("announcements at picture " + i,
                        i == 0 || i == 15 || i == 51 ? 1 : 0, picture.announcements.size());
                // The clip of the second part runs out after 30 pictures and starts again.
                assertEquals("key frame at picture " + i,
                        i == 0 || i == 15 || i == 45 || i == 51, picture.keyFrame);
                assertEquals(i * 1000.0 / 30, picture.arrivalMs, 0.001);
                assertEquals(100, picture.leadMs, 0.001);
                H264Clip source = i >= 15 && i < 51 ? portrait : landscape;
                int unit = i < 15 ? i : i < 51 ? (i - 15) % 30 : i - 51;
                assertArrayEquals("picture " + i, source.accessUnits().get(unit).annexB(),
                        session.video().read(picture));
                assertArrayEquals(source.decoderConfiguration(),
                        picture.format.decoderConfiguration());
            }
            RecordedAudio audio = session.audio();
            assertEquals("PCM", audio.codec());
            assertEquals(352, audio.samplesPerFrame());
            // Two seconds of sound, as long as the pictures.
            assertEquals(2 * 44_100 / 352, audio.frames().size());
            for (int i = 0; i < audio.frames().size(); i++) {
                RecordedAudio.Frame frame = audio.frames().get(i);
                assertEquals(i * 352L, frame.position);
                assertEquals(160, frame.leadMs, 0.001);
                // The tone of the test sender, so that what plays it measures the same sound.
                assertArrayEquals("frame " + i, AudioTone.frame(frame.position),
                        audio.read(frame));
            }
        }
    }

    @Test public void theReplayerSendsItAndTheReceiverGetsBothSizesInOrder() throws Exception {
        File directory = make("--pcm-tone", "--fps", "30",
                clip("replay-landscape-360x166-30fps-1s.h264") + ":0.5",
                clip("replay-portrait-166x360-30fps-1s.h264") + ":0.5",
                clip("replay-landscape-360x166-30fps-1s.h264") + ":0.5");
        try (ReceiverFixture fixture = new ReceiverFixture()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ByteArrayOutputStream err = new ByteArrayOutputStream();
            int status = ReplaySenderMain.run(new String[] {fixture.host(),
                    Integer.toString(fixture.receiver.port()), directory.getPath()},
                    new PrintStream(out, true, "UTF-8"), new PrintStream(err, true, "UTF-8"));
            assertEquals(out + "\n" + err, 0, status);

            assertEquals(45, fixture.sink.videoFrameCount());
            List<String> sizes = new ArrayList<>();
            for (VideoFormat format : fixture.sink.videoFormats()) {
                sizes.add(format.width + "x" + format.height);
            }
            assertEquals(List.of("360x166", "166x360", "360x166"), sizes);
            List<VideoFrame> pictures = fixture.sink.videoFrames();
            for (int i = 0; i < 45; i++) {
                assertEquals("key frame at picture " + i, i % 15 == 0, pictures.get(i).keyFrame);
            }
            assertTrue(fixture.sink.saw("audioFormat PCM 44100 352"));
            assertEquals(187, fixture.sink.audioFrameCount());
            assertTrue(out.toString("UTF-8"), out.toString("UTF-8")
                    .contains("Sent 45 pictures behind 3 announcements of a format"));
        }
    }

    @Test public void framesEncodedElsewhereAreAnnouncedAsAacEld() throws Exception {
        // Frames in the layout of audio.frames, as the AAC encoder of the bench writes them.
        ByteArrayOutputStream frames = new ByteArrayOutputStream();
        for (int i = 0; i < 60; i++) {
            byte[] frame = new byte[20 + i];
            frame[0] = (byte) i;
            frames.write(new byte[] {0, 0, 0, (byte) frame.length});
            frames.write(frame);
        }
        File encoded = folder.newFile("tone.frames");
        Files.write(encoded.toPath(), frames.toByteArray());
        File directory = make("--aac-eld", encoded.getPath(), "--fps", "30",
                clip("replay-landscape-360x166-30fps-1s.h264") + ":0.5");

        try (RecordedSession session = RecordedSession.open(directory)) {
            RecordedAudio audio = session.audio();
            assertEquals("AAC_ELD", audio.codec());
            assertEquals(480, audio.samplesPerFrame());
            // Half a second of frames of 480 samples; the frames left over are not written.
            assertEquals(45, audio.frames().size());
            for (int i = 0; i < 45; i++) {
                byte[] frame = audio.read(audio.frames().get(i));
                assertEquals(20 + i, frame.length);
                assertEquals(i, frame[0]);
                assertEquals(i * 480L, audio.frames().get(i).position);
            }
        }
    }

    @Test public void aClipThatCannotStartAgainIsRefused() throws Exception {
        // Two key frames: starting it again in the middle of a part would not be a restart.
        byte[] once = ReplayClips.landscape().accessUnits().get(0).annexB();
        ByteArrayOutputStream twice = new ByteArrayOutputStream();
        twice.write(ReplayClips.landscape().spsAnnexB());
        twice.write(ReplayClips.landscape().ppsAnnexB());
        twice.write(once);
        twice.write(once);
        File clip = folder.newFile("two-keys.h264");
        Files.write(clip.toPath(), twice.toByteArray());
        File directory = new File(folder.getRoot(), "refused");

        Process process = start(directory, clip.getPath() + ":1");
        assertTrue(process.waitFor(30, TimeUnit.SECONDS));
        assertEquals(1, process.exitValue());
        String said = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(said, said.contains("more than one key frame"));
        assertFalse(new File(directory, "video.h264").exists());
    }

    /** Runs the script into a new directory and returns it. */
    private File make(String... arguments) throws Exception {
        File directory = new File(folder.getRoot(), "session");
        Process process = start(directory, arguments);
        assertTrue(process.waitFor(30, TimeUnit.SECONDS));
        String said = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(said, 0, process.exitValue());
        return directory;
    }

    private static Process start(File directory, String... arguments) throws Exception {
        String python = null;
        for (String candidate : PYTHONS) {
            if (python == null && new File(candidate).canExecute()) python = candidate;
        }
        assumeTrue("No Python on this machine", python != null);
        // Gradle runs the tests of a module from the module's directory.
        File script = new File("../bench/matrix/make_recording.py").getCanonicalFile();
        assertTrue(script + " is missing", script.isFile());
        List<String> command = new ArrayList<>(List.of(python, script.getPath(),
                directory.getPath()));
        command.addAll(List.of(arguments));
        return new ProcessBuilder(command).redirectErrorStream(true).start();
    }

    /** A clip of the test resources as a file the script can read. */
    private String clip(String name) throws Exception {
        File file = new File(folder.getRoot(), name);
        if (!file.exists()) {
            try (InputStream in = MatrixRecordingTest.class.getResourceAsStream(name)) {
                Files.copy(in, file.toPath());
            }
        }
        return file.getPath();
    }
}
