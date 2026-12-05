package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.List;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** A session directory read back: where each picture is, under which format, and the sound. */
public final class RecordedSessionTest {
    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    private H264Clip portrait;
    private H264Clip landscape;
    private SyntheticRecording recording;
    private File directory;

    @Before public void record() throws Exception {
        portrait = ReplayClips.portrait();
        landscape = ReplayClips.landscape();
        recording = new SyntheticRecording()
                .format(portrait)
                .picture(portrait, 0, 100.25, 88.5)
                .picture(portrait, 1, 133.5, 90)
                .format(landscape)
                .picture(landscape, 0, 400, -3.25)
                .picture(landscape, 1, 433, 85)
                .audioFormat("AAC_ELD 44100 Hz, 2 ch, 480 samples per frame")
                .frame(4_294_967_000L, 90, 170.5, new byte[] {1, 2, 3})
                .frame(4_294_967_480L, 101, 171, null)
                .frame(4_294_967_960L, 112, 170, new byte[] {4, 5, 6, 7});
        directory = folder.newFolder("session-01");
        recording.write(directory);
    }

    @Test public void picturesAreFoundBehindTheFormatsWrittenBetweenThem() throws Exception {
        try (RecordedSession session = RecordedSession.open(directory)) {
            RecordedVideo video = session.video();
            List<RecordedVideo.Picture> pictures = video.pictures();
            assertEquals(4, pictures.size());
            assertEquals(2, video.formatCount());
            for (int i = 0; i < 4; i++) {
                SyntheticRecording.Picture written = recording.pictures.get(i);
                assertEquals(i, pictures.get(i).index);
                assertArrayEquals("picture " + i, written.annexB, video.read(pictures.get(i)));
                assertEquals(written.keyFrame, pictures.get(i).keyFrame);
                assertEquals(written.arrivalMs, pictures.get(i).arrivalMs, 0.0005);
                assertEquals(written.leadMs, pictures.get(i).leadMs, 0.0005);
            }
            assertSame(pictures.get(0).format, pictures.get(1).format);
            assertNotSame(pictures.get(1).format, pictures.get(2).format);
            assertSame(pictures.get(2).format, pictures.get(3).format);
            // The record a sender would announce each format with is the clip's own.
            assertArrayEquals(portrait.decoderConfiguration(),
                    pictures.get(0).format.decoderConfiguration());
            assertArrayEquals(landscape.decoderConfiguration(),
                    pictures.get(2).format.decoderConfiguration());
        }
    }

    @Test public void parameterSetsASenderRepeatsInItsKeyFramesStayInThePicture()
            throws Exception {
        // Announced, then repeated at the head of the key frame; later a key frame with its
        // sets and no announcement; and at the turn, two announcements in a row.
        SyntheticRecording repeating = new SyntheticRecording()
                .format(portrait)
                .pictureWithItsSets(portrait, 0, 100, 85)
                .picture(portrait, 1, 133, 85)
                .picture(portrait, 2, 166, 85)
                .pictureWithItsSets(portrait, 0, 200, 85)
                .picture(portrait, 1, 233, 85)
                .format(portrait)
                .format(landscape)
                .pictureWithItsSets(landscape, 0, 400, 85)
                .picture(landscape, 1, 433, 85)
                .format(landscape)
                .pictureWithItsSets(landscape, 0, 466, 85);
        File sets = folder.newFolder("session-02");
        repeating.write(sets);
        try (RecordedSession session = RecordedSession.open(sets)) {
            RecordedVideo video = session.video();
            List<RecordedVideo.Picture> pictures = video.pictures();
            assertEquals(8, pictures.size());
            for (int i = 0; i < 8; i++) {
                assertArrayEquals("picture " + i, repeating.pictures.get(i).annexB,
                        video.read(pictures.get(i)));
            }
            // Four announcements, two of them in a row in front of picture 5.
            assertEquals(4, video.formatCount());
            int[] announcedBefore = {1, 0, 0, 0, 0, 2, 0, 1};
            for (int i = 0; i < 8; i++) {
                assertEquals("announcements before picture " + i, announcedBefore[i],
                        pictures.get(i).announcements.size());
            }
            assertArrayEquals(portrait.decoderConfiguration(),
                    pictures.get(5).announcements.get(0).decoderConfiguration());
            assertSame(pictures.get(5).format, pictures.get(5).announcements.get(1));
            assertSame(pictures.get(0).format, pictures.get(4).format);
            assertNotSame(pictures.get(4).format, pictures.get(5).format);
            assertNotSame(pictures.get(6).format, pictures.get(7).format);
            assertArrayEquals(portrait.decoderConfiguration(),
                    pictures.get(3).format.decoderConfiguration());
            assertArrayEquals(landscape.decoderConfiguration(),
                    pictures.get(5).format.decoderConfiguration());
            assertArrayEquals(landscape.decoderConfiguration(),
                    pictures.get(7).format.decoderConfiguration());
        }
    }

    @Test public void pictureGoesBackToTheFormASenderPutsOnTheWire() throws Exception {
        for (H264Clip.AccessUnit unit : portrait.accessUnits()) {
            assertArrayEquals(unit.lengthPrefixed(), AnnexB.toLengthPrefixed(unit.annexB()));
        }
    }

    @Test public void soundIsReadWithItsPositionsAndTheFrameThatNeverCame() throws Exception {
        try (RecordedSession session = RecordedSession.open(directory)) {
            RecordedAudio audio = session.audio();
            assertEquals("AAC_ELD", audio.codec());
            assertEquals(44_100, audio.sampleRate());
            assertEquals(480, audio.samplesPerFrame());
            List<RecordedAudio.Frame> frames = audio.frames();
            assertEquals(3, frames.size());
            assertEquals(4_294_967_000L, frames.get(0).position);
            assertEquals(90, frames.get(0).arrivalMs, 0.0005);
            assertEquals(170.5, frames.get(0).leadMs, 0.0005);
            assertTrue(frames.get(0).timed);
            assertArrayEquals(new byte[] {1, 2, 3}, audio.read(frames.get(0)));
            assertTrue(frames.get(1).lost());
            assertFalse(frames.get(2).lost());
            assertArrayEquals(new byte[] {4, 5, 6, 7}, audio.read(frames.get(2)));
        }
    }

    @Test public void frameWithoutADueTimeIsReadAsUntimed() throws Exception {
        File index = new File(directory, "audio-frames.csv");
        List<String> lines = Files.readAllLines(index.toPath(), StandardCharsets.US_ASCII);
        lines.set(2, "4294967000,90.000,,,3");
        Files.write(index.toPath(), lines, StandardCharsets.US_ASCII);
        try (RecordedSession session = RecordedSession.open(directory)) {
            assertFalse(session.audio().frames().get(0).timed);
            assertTrue(session.audio().frames().get(2).timed);
        }
    }

    @Test public void recordingCutShortIsReadUpToItsLastWholePicture() throws Exception {
        // The harness was stopped in the middle of a session: the last picture is not all
        // there, and the last line of each index is half written.
        try (RandomAccessFile stream = new RandomAccessFile(new File(directory, "video.h264"), "rw")) {
            stream.setLength(stream.length() - 10);
        }
        Files.write(new File(directory, "video-frames.csv").toPath(),
                "4,466.0".getBytes(StandardCharsets.US_ASCII), StandardOpenOption.APPEND);
        Files.write(new File(directory, "audio-frames.csv").toPath(),
                "4294968440,12".getBytes(StandardCharsets.US_ASCII), StandardOpenOption.APPEND);
        try (RecordedSession session = RecordedSession.open(directory)) {
            assertEquals(3, session.video().pictures().size());
            assertEquals(3, session.audio().frames().size());
        }
    }

    @Test public void indexCutAnywhereInItsLastLineIsReadUpToTheLineBefore() throws Exception {
        // The sink writes its index through a buffer: a harness still running, or stopped,
        // leaves one that ends in the middle of a line, and some of those ends look like a
        // line: a size short of its last digits, a key frame flag not yet written.
        SyntheticRecording longer = new SyntheticRecording().format(portrait);
        for (int i = 0; i < 6; i++) longer.picture(portrait, i, 100 + i * 33.4, 85);
        longer.audioFormat("AAC_ELD 44100 Hz, 2 ch, 480 samples per frame");
        for (int i = 0; i < 6; i++) longer.frame(1_000 + i * 480L, 90 + i * 10.9, 170, new byte[300 + i]);
        File whole = folder.newFolder("session-02");
        longer.write(whole);
        for (String name : new String[] {"video-frames.csv", "audio-frames.csv"}) {
            File index = new File(whole, name);
            byte[] bytes = Files.readAllBytes(index.toPath());
            int lastLine = new String(bytes, StandardCharsets.US_ASCII)
                    .lastIndexOf('\n', bytes.length - 2) + 1;
            for (int cut = lastLine; cut < bytes.length; cut++) {
                Files.write(index.toPath(), Arrays.copyOf(bytes, cut));
                try (RecordedSession session = RecordedSession.open(whole)) {
                    assertEquals(name + " cut at byte " + cut, 5, name.startsWith("video")
                            ? session.video().pictures().size() : session.audio().frames().size());
                    // What is read can be sent: each frame is where the index says.
                    for (RecordedAudio.Frame frame : session.audio().frames()) {
                        assertEquals(frame.bytes, session.audio().read(frame).length);
                    }
                }
            }
            Files.write(index.toPath(), bytes);
            try (RecordedSession session = RecordedSession.open(whole)) {
                assertEquals(6, session.video().pictures().size());
                assertEquals(6, session.audio().frames().size());
            }
        }
    }

    @Test public void wholeLineThatIsNotAPictureIsRefused() throws Exception {
        File index = new File(directory, "video-frames.csv");
        List<String> lines = Files.readAllLines(index.toPath(), StandardCharsets.US_ASCII);
        lines.set(lines.size() - 1, "3,433.000,83005698.180");
        Files.write(index.toPath(), lines, StandardCharsets.US_ASCII);
        try {
            RecordedSession.open(directory).close();
            fail("read an index whose last whole line is not a picture");
        } catch (RecordingFormatException refused) {
            assertTrue(refused.getMessage(), refused.getMessage().contains("line 5"));
        }
    }

    @Test public void soundThatCannotBeReadLeavesThePicturesToReplay() throws Exception {
        Files.write(new File(directory, "audio-frames.csv").toPath(),
                "not an index\n".getBytes(StandardCharsets.US_ASCII));
        try {
            RecordedSession.open(directory).close();
            fail("read sound whose index names no format");
        } catch (RecordingFormatException refused) {
            assertTrue(refused.getMessage(), refused.getMessage().contains("audio-frames.csv"));
        }
        // Asked for the screen only, the reader does not look at the sound.
        try (RecordedSession session = RecordedSession.open(directory, false)) {
            assertNull(session.audio());
            ReplayWindow window = ReplayWindow.of(session, 0, Double.POSITIVE_INFINITY, false);
            assertEquals(4, window.pictures.size());
        }
    }

    @Test public void indexNotYetWrittenIsAStreamWithNothingYet() throws Exception {
        // The sink's buffer holds the first three seconds of pictures and the first two of
        // sound: until then the index of a session in progress is empty, or half a header.
        File audioIndex = new File(directory, "audio-frames.csv");
        File videoIndex = new File(directory, "video-frames.csv");
        byte[] audioLines = Files.readAllBytes(audioIndex.toPath());
        String[] audioStarts = {"", "# AAC_ELD 44100 Hz, 2 ch", "# AAC_ELD 44100 Hz, 2 ch, 480 "
                + "samples per frame\n", "# AAC_ELD 44100 Hz, 2 ch, 480 samples per frame\nposition,"
                + "arrival_ms,due_ms,lead_ms,bytes\n"};
        for (String start : audioStarts) {
            Files.write(audioIndex.toPath(), start.getBytes(StandardCharsets.US_ASCII));
            try (RecordedSession session = RecordedSession.open(directory)) {
                assertTrue("index of " + start.length() + " bytes",
                        session.audio().frames().isEmpty());
                assertEquals(4, session.video().pictures().size());
                assertEquals(4, ReplayWindow.of(session, 0, Double.POSITIVE_INFINITY, true)
                        .pictures.size());
            }
        }
        Files.write(audioIndex.toPath(), audioLines);
        for (String start : new String[] {"", "frame,arrival_ms,sen"}) {
            Files.write(videoIndex.toPath(), start.getBytes(StandardCharsets.US_ASCII));
            try (RecordedSession session = RecordedSession.open(directory)) {
                assertTrue("index of " + start.length() + " bytes",
                        session.video().pictures().isEmpty());
                ReplayWindow window = ReplayWindow.of(session, 0, Double.POSITIVE_INFINITY, true);
                assertTrue(window.pictures.isEmpty());
                assertEquals(3, window.audioFrames.size());
            }
        }
    }

    @Test public void indexThatDoesNotMatchTheStreamIsRefused() throws Exception {
        File index = new File(directory, "video-frames.csv");
        List<String> lines = Files.readAllLines(index.toPath(), StandardCharsets.US_ASCII);
        String[] fields = lines.get(2).split(",");
        fields[4] = Integer.toString(Integer.parseInt(fields[4]) - 7);
        lines.set(2, String.join(",", fields));
        Files.write(index.toPath(), lines, StandardCharsets.US_ASCII);
        try {
            RecordedSession.open(directory).close();
            fail("read a recording whose index gives another size than the stream");
        } catch (RecordingFormatException refused) {
            assertTrue(refused.getMessage(), refused.getMessage().contains("picture 2"));
        }
    }

    @Test public void sessionOfSoundAloneHasNoScreenStream() throws Exception {
        assertTrue(new File(directory, "video.h264").delete());
        try (RecordedSession session = RecordedSession.open(directory)) {
            assertNull(session.video());
            assertEquals(3, session.audio().frames().size());
            ReplayWindow window = ReplayWindow.of(session, 0, Double.POSITIVE_INFINITY, true);
            assertTrue(window.pictures.isEmpty());
            assertEquals(90, window.originMs, 0.0005);
        }
    }

    @Test public void windowOfARecordingWithoutAKeyFrameAtItsHeadOpensOnTheFirstOne()
            throws Exception {
        // Nothing can be decoded before the first key frame: no primer leads up to it.
        File headless = folder.newFolder("session-02");
        new SyntheticRecording()
                .format(portrait)
                .picture(portrait, 1, 100, 85)
                .picture(portrait, 2, 133, 85)
                .format(landscape)
                .picture(landscape, 0, 400, 85)
                .picture(landscape, 1, 433, 85)
                .write(headless);
        try (RecordedSession session = RecordedSession.open(headless)) {
            ReplayWindow window = ReplayWindow.of(session, 0, Double.POSITIVE_INFINITY, true);
            assertTrue(window.primer.isEmpty());
            assertEquals(2, window.pictures.size());
            assertTrue(window.pictures.get(0).keyFrame);
            assertEquals(400, window.originMs, 0.0005);
        }
    }

    @Test public void directoryThatHoldsNoSessionIsRefused() throws Exception {
        try {
            RecordedSession.open(folder.newFolder("empty")).close();
            fail("read a session from an empty directory");
        } catch (RecordingFormatException refused) {
            assertTrue(refused.getMessage().contains("video.h264"));
        }
    }
}
