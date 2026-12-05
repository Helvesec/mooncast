package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.AudioFrame;
import tv.mooncast.receiver.airplay.SenderClock;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.airplay.VideoFrame;

/** The test sender as it is run: what its command line makes the receiver see arrive. */
public final class FakeSenderMainTest {
    private static final long MS = 1_000_000L;
    /** What a busy machine may add to any arrival of these tests. */
    private static final long SLACK_NS = 50 * MS;

    @Rule public final Timeout limit = Timeout.seconds(60);
    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final ByteArrayOutputStream err = new ByteArrayOutputStream();
    private ReceiverFixture fixture;
    private File clip;

    @Before public void start() throws Exception {
        fixture = new ReceiverFixture();
        clip = folder.newFile("clip.h264");
        try (InputStream in = TestClip.class.getResourceAsStream("testsrc2-640x360-30fps-3s.h264")) {
            Files.write(clip.toPath(), in.readAllBytes());
        }
    }

    @After public void stop() {
        fixture.close();
    }

    @Test public void picturesOfAMacArriveAheadOfTheInstantTheyAreStampedWith() throws Exception {
        assertEquals(text(), 0, run("1.5", "60", "--screen-lead-ms", "100"));

        List<Long> late = picturesLateNs();
        assertEquals(90, late.size());
        assertTrue("latest " + late.get(89), late.get(89) < -100 * MS + SLACK_NS);
        assertTrue("earliest " + late.get(0), late.get(0) >= -101 * MS);
    }

    @Test public void picturesOfAnIphoneOverWifiArriveAfterIt() throws Exception {
        assertEquals(text(), 0, run("1.5", "60", "--screen-lead-ms", "-20",
                "--screen-jitter-ms", "60"));

        // Stamped 20 ms behind their turn and held back by up to 60 ms more.
        List<Long> late = picturesLateNs();
        assertEquals(90, late.size());
        assertTrue("least late " + late.get(0), late.get(0) >= 19 * MS);
        assertTrue("latest " + late.get(89), late.get(89) < 80 * MS + SLACK_NS);
        // Each by a time of its own: the tenth and the ninetieth in a hundred differ.
        assertTrue("from " + late.get(9) + " to " + late.get(80),
                late.get(80) - late.get(9) > 20 * MS);
        // The stamps are those of the turns, a 60th of a second apart, whatever held the
        // pictures back.
        List<VideoFrame> pictures = fixture.sink.videoFrames();
        for (int i = 1; i < pictures.size(); i++) {
            assertEquals("stamp of picture " + i, 1_000 * MS / 60,
                    pictures.get(i).senderTimeNs - pictures.get(i - 1).senderTimeNs, 1_000);
        }
    }

    @Test public void soundHeldBackArrivesCloserToTheInstantItIsDue() throws Exception {
        assertEquals(text(), 0, run("1.5", "60", "--audio-lead-ms", "160",
                "--audio-jitter-ms", "60"));

        List<Long> late = soundLateNs();
        assertTrue(late.size() + " frames timed", late.size() > 150);
        // Due 160 ms after its turn, and held back by up to 60 ms of them.
        assertTrue("earliest " + late.get(0), late.get(0) >= -161 * MS);
        assertTrue("latest " + late.get(late.size() - 1),
                late.get(late.size() - 1) < -100 * MS + SLACK_NS);
        assertTrue("from " + late.get(late.size() / 10) + " to "
                + late.get(late.size() * 9 / 10),
                late.get(late.size() * 9 / 10) - late.get(late.size() / 10) > 20 * MS);
    }

    @Test public void aLateSpellHoldsBackThePicturesAndTheSoundOfItsTimeOnly() throws Exception {
        assertEquals(text(), 0, run("1.5", "60", "--screen-lead-ms", "100", "--audio-lead-ms",
                "160", "--late-ms", "150", "--late-from", "0.5", "--late-for", "0.5"));

        // Half a second of pictures, thirty, arrive 50 ms after their stamp where the
        // others are 100 ms ahead; the first after the spell leaves behind the last of it.
        List<Long> late = picturesLateNs();
        assertEquals(90, late.size());
        int afterTheirStamp = 0;
        for (long lateNs : late) if (lateNs > 20 * MS) afterTheirStamp++;
        assertTrue(afterTheirStamp + " pictures late", afterTheirStamp >= 30
                && afterTheirStamp <= 36);
        assertTrue("latest " + late.get(89), late.get(89) < 50 * MS + SLACK_NS);
        // The sound of that half second comes 10 ms before it is due, and not 160.
        int close = 0;
        List<Long> sound = soundLateNs();
        for (long lateNs : sound) if (lateNs > -40 * MS) close++;
        assertTrue(close + " audio frames of " + sound.size() + " close to their deadline",
                close >= 55 && close <= 75);
    }

    @Test public void aLateSpellComesAgainWhenAsked() throws Exception {
        assertEquals(text(), 0, run("1.5", "60", "--no-audio", "--screen-lead-ms", "100",
                "--late-ms", "150", "--late-from", "0.25", "--late-for", "0.25",
                "--late-every", "0.5"));

        // Three spells of a quarter of a second in a second and a half: 45 of the 90
        // pictures arrive 50 ms after their stamp, the others 100 ms ahead or, right after
        // a spell, behind the last picture of it.
        List<VideoFrame> pictures = fixture.sink.videoFrames();
        assertEquals(90, pictures.size());
        SenderClock clock = fixture.sink.sessions().get(0).clock;
        int[] latePerSpell = new int[3];
        long firstNs = pictures.get(0).senderTimeNs;
        for (VideoFrame picture : pictures) {
            long lateNs = picture.arrivalNanoTime - clock.toLocalNanoTime(picture.senderTimeNs);
            double turn = (picture.senderTimeNs - firstNs) / 1e9;
            int spell = (int) (turn / 0.5);
            if (lateNs >= 49 * MS && spell < 3) latePerSpell[spell]++;
        }
        for (int late : latePerSpell) assertEquals(15, late, 1);
    }

    @Test public void aStallLetsNothingLeaveAndThenEverythingAtOnce() throws Exception {
        ScreenSchedule schedule = new ScreenSchedule();
        String[] senderArgs = args("1.5", "60", "--no-audio", "--screen-lead-ms", "100",
                "--stall-at", "0.5", "--stall-ms", "400");
        int status = FakeSenderMain.run(senderArgs, new PrintStream(out, true),
                new PrintStream(err, true), schedule::start);
        assertEquals(text(), 0, status);
        schedule.recordDepartures();

        List<VideoFrame> pictures = fixture.sink.videoFrames();
        assertEquals(90, pictures.size());
        assertEquals(90, schedule.departures.size());
        for (int i = 0; i < pictures.size(); i++) {
            long turnNs = i * 1_000 * MS / 60;
            // The 24 pictures due from 500 ms until 900 ms all leave when the stall ends.
            long expectedDepartureNs = i >= 30 && i < 54 ? 900 * MS : turnNs;
            assertEquals("departure of picture " + i, expectedDepartureNs,
                    schedule.departures.get(i).longValue());
            // Each stamp still names its original turn plus the lead. NTP rounds down.
            long expectedStampNs = schedule.senderStartNs + turnNs + 100 * MS;
            long stampErrorNs = expectedStampNs - pictures.get(i).senderTimeNs;
            assertTrue("stamp of picture " + i + " differs by " + stampErrorNs + " ns",
                    stampErrorNs == 0 || stampErrorNs == 1);
        }
    }

    @Test public void aSenderOfMusicSaysWhatItPlays() throws Exception {
        askingForTheTrack();
        File cover = folder.newFile("cover.jpg");
        byte[] jpeg = {(byte) 0xff, (byte) 0xd8, (byte) 0xff, (byte) 0xe0, 0, 16, 'J', 'F'};
        Files.write(cover.toPath(), jpeg);

        assertEquals(text(), 0, run("1", "60", "--no-screen", "--alac", "--audio-mode",
                "default", "--title", "Étude n° 3", "--artist", "Une artiste", "--album",
                "Un album", "--artwork", cover.getPath(), "--track-length", "200",
                "--track-position", "30"));

        assertEquals(text(), List.of(new TrackInfo("Étude n° 3", "Une artiste", "Un album")),
                fixture.sink.tracks());
        assertEquals(1, fixture.sink.artworks().size());
        assertArrayEquals(jpeg, fixture.sink.artworks().get(0));
        TrackProgress progress = fixture.sink.progresses().get(0);
        assertEquals(30_000, progress.positionMs);
        assertEquals(200_000, progress.durationMs);
        assertTrue(text(), fixture.log().contains("POST /audioMode (application/"
                + "x-apple-binary-plist, 64 bytes): {audioMode=default}"));
    }

    /**
     * An iPhone said nothing of its track to a receiver that did not announce the bits of
     * it (15 November 2026): neither does the test sender.
     */
    @Test public void aSenderOfMusicSaysNothingOfItsTrackToAReceiverThatDoesNotAsk()
            throws Exception {
        File cover = folder.newFile("cover.jpg");
        Files.write(cover.toPath(), new byte[] {(byte) 0xff, (byte) 0xd8, (byte) 0xff});

        assertEquals(text(), 0, run("1", "60", "--no-screen", "--alac", "--title", "Étude",
                "--artist", "Une artiste", "--artwork", cover.getPath(), "--track-length",
                "200"));

        assertEquals(text(), List.of(), fixture.sink.tracks());
        assertEquals(text(), List.of(), fixture.sink.artworks());
        assertEquals(text(), List.of(), fixture.sink.progresses());
        assertTrue(text(), out.toString().contains("The receiver does not ask for the title,"
                + " the cover, the progress of the track"));
    }

    @Test public void aNetworkThatLosesFramesAndFirstRequestsCanBePlayed() throws Exception {
        assertEquals(text(), 0, run("1.5", "60", "--no-screen", "--audio-lead-ms", "1740",
                "--audio-drop-every", "10", "--resend-on-second-request"));

        // One and a half seconds of frames of 352 samples at 44100 Hz, one in ten withheld
        // and sent the second time it was asked for.
        assertTrue(text(), out.toString().contains("188 audio frames (18 withheld, "));
        assertEquals(188, fixture.sink.audioFrameCount());
        for (AudioFrame frame : fixture.sink.audioFrames()) {
            assertTrue("the frame at " + frame.samplePosition + " is missing", !frame.lost());
        }
        assertTrue(text(), fixture.log().contains("188 frames, 18 recovered, 0 lost; "
                + "18 recovered after more than one request, "));
    }

    @Test public void aTrackWithoutSoundIsRefused() throws Exception {
        assertEquals(2, run("1", "60", "--no-audio", "--title", "Title"));
        assertEquals(List.of(), fixture.sink.sessions());
    }

    @Test public void aSpellOrAStallThatIsNotSaidWholeIsRefused() throws Exception {
        String[][] wrong = {
            {"--late-from", "3"},
            {"--late-for", "3"},
            {"--late-every", "30"},
            {"--late-ms", "150", "--late-every", "30"},
            {"--late-ms", "150", "--late-for", "3", "--late-every", "3"},
            {"--stall-at", "3"},
            {"--stall-ms", "300"},
            {"--screen-jiter-ms", "60"},
        };
        for (String[] options : wrong) {
            List<String> args = new ArrayList<>(List.of("1.5", "60"));
            Collections.addAll(args, options);
            assertEquals(String.join(" ", options), 2, run(args.toArray(new String[0])));
        }
        assertTrue(text(), err.toString().contains("--stall-at with --stall-ms"));
        assertEquals(List.of(), fixture.sink.sessions());
    }

    @Test public void soundIsAnnouncedAndPacedAtTheRateAsked() throws Exception {
        assertEquals(text(), 0, run("1.5", "60", "--no-screen", "--audio-rate", "48000"));

        assertTrue(text(), fixture.sink.saw("audioFormat PCM 48000 352"));
        // One and a half seconds of frames of 352 samples at 48000 Hz.
        assertEquals(205, fixture.sink.audioFrameCount());
        List<AudioFrame> frames = fixture.sink.audioFrames();
        assertEquals("frames due " + (frames.get(204).senderTimeNs
                        - frames.get(104).senderTimeNs) + " ns apart", 100 * 352 * 1e9 / 48_000,
                frames.get(204).senderTimeNs - frames.get(104).senderTimeNs, 2 * MS);
    }

    /**
     * The length and the place of a track are said in samples of the stream: at 48000 Hz
     * a track said with the samples of 44100 Hz came out 183.75 s long, not 200.
     */
    @Test public void aTrackIsAsLongAsSaidAtTheRateAskedToo() throws Exception {
        askingForTheTrack();
        assertEquals(text(), 0, run("1", "60", "--no-screen", "--audio-rate", "48000",
                "--title", "Title", "--track-length", "200", "--track-position", "30"));

        TrackProgress progress = fixture.sink.progresses().get(0);
        assertEquals(30_000, progress.positionMs);
        assertEquals(200_000, progress.durationMs);
    }

    @Test public void rateTheSenderCannotAnnounceIsRefusedOnTheCommandLine() throws Exception {
        assertEquals(2, run("1.5", "60", "--audio-rate", "32000"));
        assertTrue(err.toString(), err.toString().contains("--audio-rate is 44100 or 48000"));
        assertEquals(List.of(), fixture.sink.events());
    }

    /**
     * The volume keys pressed while the sender mirrors or plays its music: a volume set once
     * streaming, then one a second from the second asked for on, each said as it is set.
     */
    @Test public void aSenderChangesItsVolumeWhileItStreams() throws Exception {
        assertEquals(text(), 0, run("3", "30", "--volume", "-15", "--volumes", "-16.875,-144",
                "--volumes-after", "1"));

        assertEquals(List.of(-15.0, -16.875, -144.0), fixture.sink.volumes());
        assertTrue(text(), out.toString().contains("t+1 s: volume -16.875 dB set on the session"));
        assertTrue(text(), out.toString().contains("t+2 s: volume -144.0 dB set on the session"));
        assertTrue(text(), !out.toString().contains("were not set"));
    }

    /**
     * A Mac that plays its music, as the matrix plays it (sound-only): its FLUSH at the start
     * goes, and is answered, before the first burst, and names its first frame. Sent after the
     * burst, as it once was, it named the frame after it one time in six on the bench and asked
     * to discard the 16 frames of the burst. The receiver, which took nothing before it, tells
     * its listener of it once, ahead of any sound; sent after the burst, it came behind frames
     * the receiver had taken, which it then kept without a word or let go.
     */
    @Test public void aFlushAtTheStartOfTheMusicOfAMacDiscardsNothing() throws Exception {
        assertEquals(text(), 0, run("2", "60", "--no-screen", "--alac", "--audio-burst", "16",
                "--audio-first-sync", "125", "--flush-after", "0"));

        assertEquals(text(), List.of(0), fixture.sink.audioFramesBeforeFlushes());
        java.util.regex.Matcher sent = java.util.regex.Pattern
                .compile("Sent (\\d+) audio frames \\(0 withheld").matcher(out.toString());
        assertTrue(text(), sent.find());
        List<AudioFrame> frames = fixture.sink.audioFrames();
        assertEquals(text(), Integer.parseInt(sent.group(1)), frames.size());
        for (int i = 1; i < frames.size(); i++) {
            assertEquals("frame " + i, frames.get(0).samplePosition + i * 352L,
                    frames.get(i).samplePosition);
        }
    }

    @Test public void soundSentWithoutSynchronisationIsTimedByItsArrival() throws Exception {
        assertEquals(text(), 0, run("3", "60", "--no-screen", "--alac", "--audio-lead-ms",
                "1740", "--audio-no-sync"));
        assertTrue(text(), fixture.log().contains("the sound is timed by its arrival, 1740 ms"));
    }

    /**
     * The volumes due while the sender waits to send its FLUSH come after it, still one a
     * second: not all at once, faster than a key held on an iPhone.
     */
    @Test public void volumesDueBeforeAFlushComeAfterItOneASecond() throws Exception {
        assertEquals(text(), 0, run("4", "30", "--flush-after", "2", "--volumes",
                "-1.875,-3.75", "--volumes-after", "1"));

        assertEquals(List.of(-1.875, -3.75), fixture.sink.volumes());
        assertTrue(text(), out.toString().contains("t+2 s: volume -1.875 dB set on the session"));
        assertTrue(text(), out.toString().contains("t+3 s: volume -3.75 dB set on the session"));
    }

    /**
     * A FLUSH at a fraction of a second: the first volume due comes after it, at 2.9 s, and
     * the next a whole second later, not at 3.0 s as the second of the clock turns. Counted
     * in whole seconds of the stream, two came 100 ms apart, faster than a key held on an
     * iPhone. The third, due at 4.9 s, comes after the
     * stream of 4.5 s.
     */
    @Test public void volumesAfterAFlushAtAFractionOfASecondComeASecondApart() throws Exception {
        assertEquals(text(), 0, run("4.5", "30", "--flush-after", "2.9", "--volumes",
                "-1.875,-3.75,-5.625", "--volumes-after", "1"));

        assertEquals(text(), List.of(-1.875, -3.75), fixture.sink.volumes());
        assertTrue(text(), out.toString().contains("1 of the volumes were not set"));
    }

    /** A volume due after the stream ended is not set, and the sender says so. */
    @Test public void aVolumeDueAfterTheStreamIsNotSet() throws Exception {
        assertEquals(text(), 0, run("1", "30", "--volumes", "-1.875,-3.75", "--volumes-after",
                "5"));

        assertEquals(List.of(), fixture.sink.volumes());
        assertTrue(text(), out.toString().contains("2 of the volumes were not set"));
    }

    /** Replaces the receiver by one that asks senders of music for their track. */
    private void askingForTheTrack() throws Exception {
        fixture.close();
        fixture = new ReceiverFixture(builder -> builder.trackInfo(true));
    }

    private int run(String... options) throws Exception {
        return FakeSenderMain.run(args(options), new PrintStream(out, true),
                new PrintStream(err, true));
    }

    private String[] args(String... options) {
        List<String> args = new ArrayList<>(List.of(fixture.host(),
                String.valueOf(fixture.receiver.port()), clip.getPath()));
        Collections.addAll(args, options);
        return args.toArray(new String[0]);
    }

    private String text() { return out + "\n" + err + "\n" + fixture.log(); }

    /** Tracks completed socket writes at each instant of the sender's pacing clock. */
    private static final class ScreenSchedule implements ScreenSender.Pacing {
        private final List<Long> departures = new ArrayList<>();
        private ScreenSender screen;
        private long startNs;
        private long nowNs;
        private long senderStartNs;

        ScreenSender.Pacing start(FakeSender sender) {
            screen = sender.screen();
            startNs = System.nanoTime();
            nowNs = startNs;
            senderStartNs = sender.clock().at(startNs);
            return this;
        }

        @Override public long nanoTime() { return nowNs; }

        @Override public void parkNanos(long waitNs) {
            recordDepartures();
            nowNs += waitNs;
        }

        void recordDepartures() {
            long sent = screen.framesSent();
            while (departures.size() < sent) departures.add(nowNs - startNs);
        }
    }

    /**
     * How long after the instant it is stamped with each picture arrived, by the clock the
     * receiver measured the sender's with; negative when ahead of it. In rising order.
     */
    private List<Long> picturesLateNs() {
        SenderClock clock = fixture.sink.sessions().get(0).clock;
        List<Long> late = new ArrayList<>();
        for (VideoFrame picture : fixture.sink.videoFrames()) {
            late.add(picture.arrivalNanoTime - clock.toLocalNanoTime(picture.senderTimeNs));
        }
        Collections.sort(late);
        return late;
    }

    /** The same for the audio frames that came with the instant they are due. */
    private List<Long> soundLateNs() {
        SenderClock clock = fixture.sink.sessions().get(0).clock;
        List<Long> late = new ArrayList<>();
        for (AudioFrame frame : fixture.sink.audioFrames()) {
            if (frame.senderTimeNs == Long.MIN_VALUE || frame.lost()) continue;
            late.add(frame.arrivalNanoTime - clock.toLocalNanoTime(frame.senderTimeNs));
        }
        Collections.sort(late);
        return late;
    }
}
