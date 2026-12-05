package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.PrintStream;
import java.net.InetAddress;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.AirPlayReceiver;
import tv.mooncast.receiver.airplay.ReceiverConfig;
import tv.mooncast.receiver.airplay.ReceiverIdentity;
import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * The senders of the command line, as a bench runs them to see a session mirrored under the
 * video of its own sender: one that mirrors and hands over a video at the same time, and
 * one that hands over as another device.
 */
public final class MirroredHandOverTest {
    private static final String MOVIE = "http://192.0.2.10:8642/clip.mp4";

    @Rule public final Timeout limit = Timeout.seconds(60);
    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final ByteArrayOutputStream err = new ByteArrayOutputStream();
    private ReceiverFixture fixture;
    private AirPlayReceiver recorder;
    private File clip;

    @Before public void start() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        fixture.sink.keepSessionsUnder(true);
        clip = folder.newFile("clip.h264");
        try (InputStream in = TestClip.class.getResourceAsStream("testsrc2-640x360-30fps-3s.h264")) {
            Files.write(clip.toPath(), in.readAllBytes());
        }
    }

    @After public void stop() {
        fixture.close();
        if (recorder != null) recorder.close();
    }

    private int mirror(int port, String... options) throws Exception {
        List<String> args = new ArrayList<>(List.of(fixture.host(), String.valueOf(port),
                clip.getPath()));
        args.addAll(List.of(options));
        return FakeSenderMain.run(args.toArray(new String[0]), new PrintStream(out, true),
                new PrintStream(err, true));
    }

    private String text() { return out + "\n" + err + "\n" + fixture.log(); }

    @Test public void aSenderThatMirrorsHandsOverAVideoUnderItsSession() throws Exception {
        assertEquals(text(), 0, mirror(fixture.receiver.port(), "3", "30", "--name", "Phone",
                "--hand-over", MOVIE, "--hand-over-after", "0.5", "--hand-over-for", "1",
                "--hand-over-start", "7"));

        assertEquals(text(), 7.0, fixture.playback.requests().get(0).startSeconds, 0);
        List<String> events = fixture.sink.events();
        int covered = events.indexOf("covered Phone with its sound");
        assertTrue(text(), covered > 0);
        assertEquals(text(), "playback play " + MOVIE, events.get(covered + 1));
        int stopped = events.indexOf("playback stop");
        assertTrue(text(), stopped > covered);
        assertEquals(text(), "uncovered Phone", events.get(stopped + 1));
        // The session went on to its own end, every picture of it received, some of them
        // under the video.
        assertEquals(text(), "closed Phone", events.get(events.size() - 1));
        assertEquals(text(), 90, fixture.sink.videoFrameCount());
        assertTrue(text(), fixture.sink.videoFramesUnder() > 0);
        assertTrue(text(), out.toString().contains("hand-over: " + MOVIE + " handed over"));
        assertTrue(text(), out.toString().contains("hand-over: stopped by its sender"));
    }

    @Test public void aSenderThatHandsOverAsAnotherDeviceClosesTheSession() throws Exception {
        FakeSender phone = fixture.streamingSender(new FakeSender.Options().name("Phone")
                .device(MirroredHandOver.DEFAULT_DEVICE));
        phone.startScreen(TestClip.load(), 60, 100_000);
        assertTrue(fixture.sink.await(() -> fixture.sink.videoFrameCount() >= 10, 5_000));

        PrintStream console = System.out;
        System.setOut(new PrintStream(out, true, "UTF-8"));
        try {
            PlaybackSenderMain.main(new String[] {fixture.host(),
                    String.valueOf(fixture.receiver.port()), "play", MOVIE, "--for", "0",
                    "--device", "02:00:00:00:0B:02"});
        } finally {
            System.setOut(console);
        }

        assertTrue(text(), fixture.sink.saw("closed Phone"));
        assertFalse(text(), fixture.sink.saw("covered Phone with its sound"));
        assertTrue(phone.awaitClosedByReceiver(5_000));
    }

    @Test public void theReceiverOfTheBenchRecordsOnUnderTheVideoAndSaysSo() throws Exception {
        List<String> lines = new ArrayList<>();
        ReceiverLog log = new ReceiverLog() {
            @Override public void info(String message) {
                synchronized (lines) {
                    lines.add(message);
                }
            }
            @Override public void warn(String message, Throwable cause) { info("! " + message); }
        };
        recorder = new AirPlayReceiver(ReceiverConfig
                .builder("Recorder", ReceiverIdentity.generate())
                .bindAddress(InetAddress.getLoopbackAddress()).controlPort(0)
                .mediaPlayback(true).log(log).build(),
                new RecordingSink(folder.getRoot(), log),
                new CollectingPlaybackSink(new CollectingSink()));
        recorder.start();

        assertEquals(out + "\n" + lines, 0, mirror(recorder.port(), "3", "30", "--name", "Phone",
                "--hand-over", MOVIE, "--hand-over-after", "0.5", "--hand-over-for", "1"));

        synchronized (lines) {
            int covered = lines.indexOf("Mirror sink: the session is under a video of its own"
                    + " sender, its streams are recorded on");
            assertTrue(lines.toString(), covered > 0);
            int back = lines.indexOf("Mirror sink: the screen is the session's again");
            assertTrue(lines.toString(), back > covered);
            assertTrue(lines.toString(), lines.stream().anyMatch(
                    line -> line.startsWith("Session lasted") && line.contains(": 90 video frames")));
        }
    }
}
