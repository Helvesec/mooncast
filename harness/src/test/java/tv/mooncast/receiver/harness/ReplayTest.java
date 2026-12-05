package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.AudioFrame;
import tv.mooncast.receiver.airplay.VideoFormat;
import tv.mooncast.receiver.airplay.VideoFrame;

/**
 * A recorded session replayed to the receiver: a phone held upright, then turned on its
 * side, with the sound of its screen.
 */
public final class ReplayTest {
    private static final int PICTURES_PER_FORMAT = 12;
    private static final double PICTURE_PERIOD_MS = 1000.0 / 30;
    /** The screen did not move for this long before the phone was turned. */
    private static final double PAUSE_MS = 250;
    private static final int AUDIO_FRAMES = 110;
    private static final int LOST_AUDIO_FRAME = 40;
    /** From this frame on the sound is due half a millisecond later than its samples say. */
    private static final int SHIFTED_AUDIO_FRAME = 70;
    private static final double AUDIO_FRAME_MS = 480 * 1000.0 / 44_100;
    /** The phone set its clock back by this much as it was turned. */
    private static final double CLOCK_STEP_MS = -667.185;
    /** What the index rounds away, and the binary fraction a stamp travels as. */
    private static final long STAMP_SLACK_NS = 3_000;
    /** A synchronisation packet is sent again only past a 20 µs disagreement. */
    private static final long DUE_SLACK_NS = 30_000;
    /**
     * Several times what the machine now and then holds a thread up for, and less than the
     * primer of a replay from half a second in took to arrive when it was recorded.
     */
    private static final long STALL_SLACK_NS = 150_000_000;
    /**
     * How long after its instant the replayer hands a picture to the connection, on a time
     * made only of the waits it asks for: a turn of the last stretch of a wait, and nothing
     * of the machine's. On the machine's time a picture leaves as late as the machine lets
     * the thread run again, which a machine that runs other things does not bound.
     */
    private static final double HANDOVER_MS = 1;
    /**
     * The machine's time a replay on the replayer's own time may take, when none of its waits
     * is really made: ten times the longest seen, 4.6 ms on one processor of a busy machine
     * and 18 ms with the compiler off. A replayer that held its pictures back by that much in
     * its own work, an announcement or a heartbeat that waits, fails.
     */
    private static final long OWN_WORK_LIMIT_NS = 50_000_000L;

    @Rule public final Timeout limit = Timeout.seconds(30);
    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    private ReceiverFixture fixture;
    private SyntheticRecording recording;
    private RecordedSession session;
    private final List<Integer> formatsBeforePicture =
            Collections.synchronizedList(new ArrayList<>());
    /** The window of the last replay, and the instant it was started at on the time it waited on. */
    private ReplayWindow replayed;
    private long startedNs;
    /** True when that time was made only of the waits the replayer asked for. */
    private boolean onItsOwnTime;

    @Before public void start() throws Exception {
        fixture = new ReceiverFixture();
        fixture.sink.videoHook((index, frame) ->
                formatsBeforePicture.add(fixture.sink.videoFormats().size()));
        recording = phoneTurnedOnItsSide();
        File directory = folder.newFolder("session-01");
        recording.write(directory);
        session = RecordedSession.open(directory);
    }

    @After public void stop() throws Exception {
        session.close();
        fixture.close();
    }

    @Test public void wholeSessionArrivesAsItWasRecorded() throws Exception {
        FakeSender sender = replay(ReplayWindow.of(session, 0, Double.POSITIVE_INFINITY, true), 1);
        int pictures = recording.pictures.size();
        assertTrue("all pictures received\n" + fixture.log(),
                fixture.sink.await(() -> fixture.sink.videoFrameCount() == pictures, 10_000));
        assertTrue("all audio frames received\n" + fixture.log(), fixture.sink.await(
                () -> fixture.sink.audioFrameCount() == AUDIO_FRAMES, 10_000));

        assertTrue("sound announced as it was recorded",
                fixture.sink.saw("audioFormat AAC_ELD 44100 480"));

        // Two formats, in the order the phone took them.
        List<VideoFormat> formats = fixture.sink.videoFormats();
        assertEquals(2, formats.size());
        assertEquals(ReplayClips.SHORT_SIDE, formats.get(0).width);
        assertEquals(ReplayClips.LONG_SIDE, formats.get(0).height);
        assertArrayEquals(ReplayClips.portrait().spsAnnexB(), formats.get(0).sps);
        assertArrayEquals(ReplayClips.portrait().ppsAnnexB(), formats.get(0).pps);
        assertEquals(ReplayClips.LONG_SIDE, formats.get(1).width);
        assertEquals(ReplayClips.SHORT_SIDE, formats.get(1).height);
        assertArrayEquals(ReplayClips.landscape().spsAnnexB(), formats.get(1).sps);
        assertArrayEquals(ReplayClips.landscape().ppsAnnexB(), formats.get(1).pps);

        // Every picture byte for byte, behind the format it was recorded behind, and a key
        // frame first behind each format.
        List<VideoFrame> frames = fixture.sink.videoFrames();
        for (int i = 0; i < pictures; i++) {
            SyntheticRecording.Picture recorded = recording.pictures.get(i);
            assertArrayEquals("picture " + i, recorded.annexB, frames.get(i).annexB);
            assertEquals("key frame flag of picture " + i, recorded.keyFrame, frames.get(i).keyFrame);
            assertEquals("formats announced before picture " + i, recorded.formatsBefore,
                    (int) formatsBeforePicture.get(i));
        }
        assertTrue(frames.get(0).keyFrame);
        assertTrue(frames.get(PICTURES_PER_FORMAT).keyFrame);
        assertEquals(1, (int) formatsBeforePicture.get(PICTURES_PER_FORMAT - 1));
        assertEquals(2, (int) formatsBeforePicture.get(PICTURES_PER_FORMAT));

        assertPicturesKeepTheirTimes(frames, recording.pictures, sender, 1);

        // The sound: same bytes at the same sample positions, the lost frame still lost.
        List<AudioFrame> audio = fixture.sink.audioFrames();
        for (int i = 0; i < AUDIO_FRAMES; i++) {
            SyntheticRecording.Frame recorded = recording.frames.get(i);
            assertEquals("position of audio frame " + i, recorded.position,
                    audio.get(i).samplePosition);
            if (recorded.payload == null) {
                assertTrue("audio frame " + i + " is still lost", audio.get(i).lost());
            } else {
                assertArrayEquals("audio frame " + i, recorded.payload, audio.get(i).payload);
            }
        }
        assertTrue(audio.get(LOST_AUDIO_FRAME).lost());
        assertSoundKeepsItsTimes(audio, frames.get(0), sender);
    }

    @Test public void replayFromLaterIsPrimedFromTheLastKeyFrame() throws Exception {
        // Half a second in, the phone is upright and has sent no key frame since its first
        // picture: the pictures since that one go first, at once, and the window follows.
        double startSeconds = 0.5;
        ReplayWindow window = ReplayWindow.of(session, startSeconds, Double.POSITIVE_INFINITY, true);
        int firstPicture = firstPictureFrom(startSeconds * 1000);
        assertTrue("the window opens between two key frames",
                firstPicture > 2 && firstPicture < PICTURES_PER_FORMAT);
        assertEquals(firstPicture, window.primer.size());
        assertTrue(window.primer.get(0).keyFrame);
        assertEquals(recording.pictures.size() - firstPicture, window.pictures.size());
        assertEquals(recording.pictures.get(firstPicture).arrivalMs, window.originMs, 0.0005);

        FakeSender sender = replay(window, 1);
        int pictures = recording.pictures.size();
        assertTrue("every picture since the key frame received\n" + fixture.log(),
                fixture.sink.await(() -> fixture.sink.videoFrameCount() == pictures, 10_000));
        int firstAudio = firstAudioFrameFrom(startSeconds * 1000);
        assertTrue("audio frames received\n" + fixture.log(), fixture.sink.await(
                () -> fixture.sink.audioFrameCount() == AUDIO_FRAMES - firstAudio, 10_000));

        // Nothing is left out on the way to the window: a decoder needs every picture.
        List<VideoFrame> frames = fixture.sink.videoFrames();
        assertEquals(2, fixture.sink.videoFormats().size());
        assertTrue(frames.get(0).keyFrame);
        for (int i = 0; i < pictures; i++) {
            assertArrayEquals("picture " + i, recording.pictures.get(i).annexB, frames.get(i).annexB);
            assertEquals("formats announced before picture " + i,
                    recording.pictures.get(i).formatsBefore, (int) formatsBeforePicture.get(i));
        }

        // The primer comes in one go, not at the pace it was recorded at, and each of its
        // pictures is stamped as long before the window as it was recorded, or longer by
        // what the receiver took to read them all.
        SyntheticRecording.Picture opening = recording.pictures.get(firstPicture);
        long burstNs = frames.get(firstPicture - 1).arrivalNanoTime - frames.get(0).arrivalNanoTime;
        assertTrue("primer received in " + burstNs + " ns", burstNs < STALL_SLACK_NS);
        for (int i = 0; i < firstPicture; i++) {
            SyntheticRecording.Picture primer = recording.pictures.get(i);
            double recordedMs = primer.arrivalMs + primer.leadMs - opening.arrivalMs - opening.leadMs;
            long stampNs = frames.get(i).senderTimeNs - frames.get(firstPicture).senderTimeNs;
            assertTrue("primer picture " + i + " stamped " + stampNs + " ns from the window's "
                    + "first, recorded " + recordedMs + " ms", stampNs <= recordedMs * 1e6
                    + STAMP_SLACK_NS && stampNs > recordedMs * 1e6 - STALL_SLACK_NS);
        }

        // From its first picture on, the window is the recording.
        assertPicturesKeepTheirTimes(frames.subList(firstPicture, pictures),
                recording.pictures.subList(firstPicture, pictures), sender, 1);
        List<AudioFrame> audio = fixture.sink.audioFrames();
        assertEquals(recording.frames.get(firstAudio).position, audio.get(0).samplePosition);
        double recordedGapMs = recording.frames.get(firstAudio).arrivalMs - opening.arrivalMs;
        long gapNs = audio.get(0).arrivalNanoTime - frames.get(firstPicture).arrivalNanoTime;
        assertTrue("first sound " + gapNs + " ns after the window's first picture, recorded "
                + recordedGapMs + " ms", Math.abs(gapNs - recordedGapMs * 1e6) < STALL_SLACK_NS);
    }

    @Test public void partBehindTheLastKeyFrameCanBeReplayed() throws Exception {
        // A phone sends no key frame after the one of its last turn: whatever follows is
        // reached through the pictures since that one.
        double startSeconds = 1.0;
        ReplayWindow window = ReplayWindow.of(session, startSeconds, Double.POSITIVE_INFINITY, false);
        int firstPicture = firstPictureFrom(startSeconds * 1000);
        int pictures = recording.pictures.size();
        assertTrue("the window opens behind the last key frame",
                firstPicture > PICTURES_PER_FORMAT + 2 && firstPicture < pictures - 2);
        assertEquals(firstPicture - PICTURES_PER_FORMAT, window.primer.size());
        assertEquals(pictures - firstPicture, window.pictures.size());

        FakeSender sender = replayOnItsOwnTime(window, 1);
        assertTrue("every picture since the key frame received\n" + fixture.log(), fixture.sink
                .await(() -> fixture.sink.videoFrameCount() == PICTURES_PER_FORMAT, 10_000));
        List<VideoFormat> formats = fixture.sink.videoFormats();
        assertEquals(1, formats.size());
        assertEquals(ReplayClips.LONG_SIDE, formats.get(0).width);
        List<VideoFrame> frames = fixture.sink.videoFrames();
        assertTrue(frames.get(0).keyFrame);
        for (int i = 0; i < PICTURES_PER_FORMAT; i++) {
            assertArrayEquals("picture " + i,
                    recording.pictures.get(PICTURES_PER_FORMAT + i).annexB, frames.get(i).annexB);
        }
        int primed = firstPicture - PICTURES_PER_FORMAT;
        assertPicturesKeepTheirTimes(frames.subList(primed, PICTURES_PER_FORMAT),
                recording.pictures.subList(firstPicture, pictures), sender, 1);
    }

    @Test public void formatAnnouncedSeveralTimesInARowIsAnnouncedAsOften() throws Exception {
        // A phone that wakes up announces the format it already had, three times, and goes
        // on without a key frame: the replay does the same, it does not know better.
        H264Clip portrait = ReplayClips.portrait();
        SyntheticRecording woken = new SyntheticRecording().format(portrait);
        for (int i = 0; i < 4; i++) woken.picture(portrait, i, 100 + i * PICTURE_PERIOD_MS, 85);
        woken.format(portrait).format(portrait).format(portrait);
        for (int i = 4; i < 8; i++) woken.picture(portrait, i, 400 + i * PICTURE_PERIOD_MS, 85);
        File directory = folder.newFolder("session-02");
        woken.write(directory);
        try (RecordedSession asleep = RecordedSession.open(directory)) {
            ReplayWindow window = ReplayWindow.of(asleep, 0, Double.POSITIVE_INFINITY, true);
            SessionReplay replay = new SessionReplay(asleep, window, 1);
            FakeSender sender = fixture.sender(replay.options(new FakeSender.Options()));
            replay.open(sender);
            replay.start(sender);
            assertTrue("replay finished", replay.awaitFinished(20_000));
            assertNull(replay.failure());
            assertTrue("all pictures received\n" + fixture.log(),
                    fixture.sink.await(() -> fixture.sink.videoFrameCount() == 8, 10_000));
            assertEquals(4, replay.formatsSent());
            assertEquals(4, fixture.sink.videoFormats().size());
            List<VideoFrame> frames = fixture.sink.videoFrames();
            for (int i = 0; i < 8; i++) {
                assertArrayEquals("picture " + i, woken.pictures.get(i).annexB, frames.get(i).annexB);
                assertEquals("formats announced before picture " + i, i < 4 ? 1 : 4,
                        (int) formatsBeforePicture.get(i));
            }
            assertFalse(frames.get(4).keyFrame);
        }
    }

    @Test public void partPastTheEndOfTheRecordingIsEmpty() throws Exception {
        ReplayWindow window = ReplayWindow.of(session, 60, Double.POSITIVE_INFINITY, true);
        assertTrue(window.isEmpty());
        assertTrue(window.primer.isEmpty());
    }

    @Test public void durationCutsTheReplayShort() throws Exception {
        // The duration is one of the recording, counted from where the replay was asked to
        // start, not from the first picture found there; it ends the sound as well.
        double seconds = 0.4;
        FakeSender sender = replay(ReplayWindow.of(session, 0, seconds, true), 1);
        int expected = 0;
        for (SyntheticRecording.Picture picture : recording.pictures) {
            if (picture.arrivalMs < seconds * 1000) expected++;
        }
        int pictures = expected;
        assertTrue("some pictures are left out", pictures > 0 && pictures < PICTURES_PER_FORMAT);
        int audioFrames = firstAudioFrameFrom(seconds * 1000);
        assertTrue("some sound is left out",
                audioFrames > 5 && audioFrames < LOST_AUDIO_FRAME);
        assertTrue("pictures of the window received\n" + fixture.log(),
                fixture.sink.await(() -> fixture.sink.videoFrameCount() == pictures, 10_000));
        assertTrue("sound of the window received\n" + fixture.log(),
                fixture.sink.await(() -> fixture.sink.audioFrameCount() == audioFrames, 10_000));
        assertEquals(pictures, sender.screen().framesSent());
        assertEquals(audioFrames, sender.audio().framesSent());
        List<AudioFrame> audio = fixture.sink.audioFrames();
        assertEquals(recording.frames.get(audioFrames - 1).position,
                audio.get(audioFrames - 1).samplePosition);
    }

    @Test public void fasterReplayShortensTheGapsAndKeepsTheAdvance() throws Exception {
        FakeSender sender = replayOnItsOwnTime(
                ReplayWindow.of(session, 0, Double.POSITIVE_INFINITY, false), 4);
        int pictures = recording.pictures.size();
        assertTrue("all pictures received\n" + fixture.log(),
                fixture.sink.await(() -> fixture.sink.videoFrameCount() == pictures, 10_000));
        assertPicturesKeepTheirTimes(fixture.sink.videoFrames(), recording.pictures, sender, 4);
        // Without the sound, no audio stream is opened at all.
        assertNull(sender.audio());
        assertFalse(fixture.sink.events().toString().contains("audioFormat"));
    }

    @Test public void noPictureWaitsForAnythingButItsInstant() throws Exception {
        // The pictures of the whole session on the replayer's own time: it waits through
        // the pause, writes on the way the payload-less packet a sender writes each second,
        // and announces the format of the turned phone, and none of it holds a picture back.
        FakeSender sender = replayOnItsOwnTime(
                ReplayWindow.of(session, 0, Double.POSITIVE_INFINITY, false), 1);
        int pictures = recording.pictures.size();
        assertTrue("all pictures received\n" + fixture.log(),
                fixture.sink.await(() -> fixture.sink.videoFrameCount() == pictures, 10_000));
        assertEquals("packets that show the sender alive", 1, sender.screen().heartbeatsSent());
        assertPicturesKeepTheirTimes(fixture.sink.videoFrames(), recording.pictures, sender, 1);
    }

    @Test public void soundAloneInAppleLosslessIsReplayedInItsEncoding() throws Exception {
        // A phone that plays its music: no screen stream, frames of 352 samples.
        SyntheticRecording music = new SyntheticRecording()
                .audioFormat("ALAC 44100 Hz, 2 ch, 352 samples per frame");
        long firstPosition = 123_456_789L;
        for (int i = 0; i < 50; i++) {
            long position = firstPosition + i * 352L;
            music.frame(position, 500 + i * 352 * 1000.0 / 44_100, 1_740,
                    AlacFrame.uncompressed(AudioTone.frame(position)));
        }
        File directory = folder.newFolder("session-02");
        music.write(directory);
        try (RecordedSession alone = RecordedSession.open(directory)) {
            ReplayWindow window = ReplayWindow.of(alone, 0, Double.POSITIVE_INFINITY, true);
            SessionReplay replay = new SessionReplay(alone, window, 1);
            FakeSender sender = fixture.sender(replay.options(new FakeSender.Options()));
            replay.open(sender);
            long started = System.nanoTime();
            replay.start(sender);
            assertTrue("replay finished", replay.awaitFinished(20_000));
            assertNull(replay.failure());
            assertTrue("all audio frames received\n" + fixture.log(),
                    fixture.sink.await(() -> fixture.sink.audioFrameCount() == 50, 10_000));

            assertTrue(fixture.sink.saw("audioFormat ALAC 44100 352"));
            assertNull("no screen stream is opened", sender.screen());
            assertTrue(fixture.sink.videoFormats().isEmpty());
            List<AudioFrame> audio = fixture.sink.audioFrames();
            for (int i = 0; i < 50; i++) {
                SyntheticRecording.Frame recorded = music.frames.get(i);
                assertEquals("position of audio frame " + i, recorded.position,
                        audio.get(i).samplePosition);
                assertArrayEquals("audio frame " + i, recorded.payload, audio.get(i).payload);
                long turnNs = started + Math.round((recorded.arrivalMs - window.originMs) * 1e6);
                assertDueAfterItsTurn("audio frame " + i, audio.get(i).senderTimeNs, 1_740,
                        turnNs, audio.get(i).arrivalNanoTime, sender, DUE_SLACK_NS);
            }
        }
    }

    @Test public void soundTheTestSenderCannotAnnounceIsRefused() throws Exception {
        SyntheticRecording other = new SyntheticRecording()
                .audioFormat("AAC_ELD 32000 Hz, 2 ch, 480 samples per frame")
                .frame(0, 10, 170, new byte[] {1});
        File directory = folder.newFolder("session-03");
        other.write(directory);
        try (RecordedSession unsupported = RecordedSession.open(directory)) {
            ReplayWindow window = ReplayWindow.of(unsupported, 0, Double.POSITIVE_INFINITY, true);
            try {
                new SessionReplay(unsupported, window, 1);
                fail("accepted sound at 32000 Hz");
            } catch (RecordingFormatException refused) {
                assertTrue(refused.getMessage(), refused.getMessage().contains("32000"));
            }
            // Without its sound the same session has nothing left to refuse.
            assertTrue(ReplayWindow.of(unsupported, 0, Double.POSITIVE_INFINITY, false).isEmpty());
        }
    }

    /**
     * Each picture is stamped as far from the first as it was due from the first, exactly,
     * and as far ahead of its turn as it was of its arrival. On the replayer's own time its
     * turn is the instant the replay was started plus its distance from the origin of the
     * window. On the machine's time it lies between that and the arrival of the picture:
     * how much later than its turn a picture arrives is up to the machine's threads.
     */
    private void assertPicturesKeepTheirTimes(List<VideoFrame> frames,
            List<SyntheticRecording.Picture> recorded, FakeSender sender, double speed) {
        VideoFrame first = frames.get(0);
        SyntheticRecording.Picture firstRecorded = recorded.get(0);
        for (int i = 0; i < recorded.size(); i++) {
            SyntheticRecording.Picture picture = recorded.get(i);
            double sinceFirstMs = (picture.arrivalMs - firstRecorded.arrivalMs) / speed;
            long stampNs = frames.get(i).senderTimeNs - first.senderTimeNs;
            double recordedStampMs = sinceFirstMs + picture.leadMs - firstRecorded.leadMs;
            assertTrue("picture " + i + " stamped " + stampNs + " ns after the first, recorded "
                    + recordedStampMs + " ms",
                    Math.abs(stampNs - recordedStampMs * 1e6) <= STAMP_SLACK_NS);
            long turnNs = startedNs
                    + Math.round((picture.arrivalMs - replayed.originMs) * 1e6 / speed);
            assertDueAfterItsTurn("picture " + i, frames.get(i).senderTimeNs, picture.leadMs,
                    turnNs, onItsOwnTime ? turnNs : frames.get(i).arrivalNanoTime, sender,
                    STAMP_SLACK_NS);
        }
    }

    /**
     * On a time made only of the waits it asks for, the replayer hands every picture of the
     * window to the connection at its instant: none of them waited for anything else, be
     * it the primer, a heartbeat or an announcement.
     */
    private static void assertHandedOverOnTime(double[] lateMs) {
        for (int i = 0; i < lateMs.length; i++) {
            // Never before its instant either: on that time nothing can make it early.
            assertTrue("picture " + i + " of the window left " + lateMs[i] + " ms after its "
                    + "instant, on the replayer's own time",
                    lateMs[i] >= 0 && lateMs[i] < HANDOVER_MS);
        }
    }

    /**
     * Each frame is due as far from the first picture's stamp as it was recorded, which is
     * what keeps the sound on the picture, and as far after its turn as it was after its
     * arrival, its turn coming no later than its arrival.
     */
    private void assertSoundKeepsItsTimes(List<AudioFrame> audio, VideoFrame firstPicture,
            FakeSender sender) {
        SyntheticRecording.Picture firstRecorded = recording.pictures.get(0);
        for (int i = 0; i < AUDIO_FRAMES; i++) {
            SyntheticRecording.Frame frame = recording.frames.get(i);
            assertTrue("audio frame " + i + " has a due time",
                    audio.get(i).senderTimeNs != Long.MIN_VALUE);
            long dueNs = audio.get(i).senderTimeNs - firstPicture.senderTimeNs;
            double recordedDueMs = frame.arrivalMs + frame.leadMs
                    - firstRecorded.arrivalMs - firstRecorded.leadMs;
            // The receiver reads frames and synchronisation packets on two threads: around
            // the frame where the due times move, one held up for a moment gives a frame
            // the due time of the other side of the move, half a millisecond away.
            boolean aroundTheShift = i >= SHIFTED_AUDIO_FRAME - 2 && i <= SHIFTED_AUDIO_FRAME + 3;
            long slackNs = DUE_SLACK_NS + (aroundTheShift ? 500_000 : 0);
            assertTrue("audio frame " + i + " due " + dueNs + " ns after the first picture's "
                    + "stamp, recorded " + recordedDueMs + " ms",
                    Math.abs(dueNs - recordedDueMs * 1e6) <= slackNs);
            if (frame.payload == null) continue;
            long turnNs = startedNs + Math.round((frame.arrivalMs - replayed.originMs) * 1e6);
            assertDueAfterItsTurn("audio frame " + i, audio.get(i).senderTimeNs, frame.leadMs,
                    turnNs, audio.get(i).arrivalNanoTime, sender, slackNs);
        }
    }

    /**
     * {@code dueNs}, on the sender's clock, is {@code leadMs} after the turn of what it
     * stamps: an instant no earlier than {@code earliestNs}, when the replay could have
     * sent it at the soonest, and no later than {@code latestNs}, give or take
     * {@code slackNs}. A replayer that sends early, or that stamps an advance the
     * recording did not have, puts it outside; a machine that runs the threads late does not.
     */
    private static void assertDueAfterItsTurn(String what, long dueNs, double leadMs,
            long earliestNs, long latestNs, FakeSender sender, long slackNs) {
        long leadNs = Math.round(leadMs * 1e6);
        long fromNs = sender.clock().at(earliestNs) + leadNs;
        long toNs = sender.clock().at(latestNs) + leadNs;
        assertTrue(what + " due " + (dueNs - fromNs) + " ns after its earliest turn plus its "
                + "advance of " + leadMs + " ms, the latest being " + (toNs - fromNs) + " ns "
                + "after it", dueNs >= fromNs - slackNs && dueNs <= toNs + slackNs);
    }

    /** Replays {@code window} on the machine's time, as a replay to a receiver is made. */
    private FakeSender replay(ReplayWindow window, double speed) throws Exception {
        return replay(window, speed, ReplayTimeline.Time.MACHINE);
    }

    /**
     * Replays {@code window}, which holds pictures and no sound, on a time made only of the
     * waits the replayer asks for. The pictures reach the receiver at once, stamped with the
     * instants of that time, and how late each one leaves is the replayer's own doing,
     * whatever the machine does meanwhile with its threads.
     */
    private FakeSender replayOnItsOwnTime(ReplayWindow window, double speed) throws Exception {
        assertTrue("one stream, for a time that serves one waiting thread",
                window.audioFrames.isEmpty());
        return replay(window, speed, new WaitsAskedFor());
    }

    private FakeSender replay(ReplayWindow window, double speed, ReplayTimeline.Time time)
            throws Exception {
        SessionReplay replay = new SessionReplay(session, window, speed, time);
        FakeSender sender = fixture.sender(replay.options(new FakeSender.Options()));
        replay.open(sender);
        replayed = window;
        onItsOwnTime = time != ReplayTimeline.Time.MACHINE;
        startedNs = time.nanoTime();
        long machineStartedNs = System.nanoTime();
        replay.start(sender);
        assertTrue("replay finished", replay.awaitFinished(20_000));
        long tookNs = System.nanoTime() - machineStartedNs;
        assertNull(replay.failure());
        assertEquals(window.primer.size() + window.pictures.size(), replay.picturesSent());
        assertEquals(window.primer.size(), replay.picturesPrimed());
        // On the machine's time a picture leaves as late as the machine runs the thread.
        if (onItsOwnTime) {
            assertHandedOverOnTime(replay.pictureLateMs());
            // The replayer's own time does not see what it spends outside the waits it asks
            // for, an announcement or a heartbeat written in the way of a picture. The
            // machine's time does, now that no wait is really made: the whole replay lasts
            // what its own work takes.
            assertTrue("the replay took " + tookNs / 1e6 + " ms of the machine's time "
                    + "outside the waits it asked for", tookNs < OWN_WORK_LIMIT_NS);
        }
        return sender;
    }

    private int firstPictureFrom(double arrivalMs) {
        for (int i = 0; i < recording.pictures.size(); i++) {
            if (recording.pictures.get(i).arrivalMs >= arrivalMs) return i;
        }
        throw new AssertionError("no picture from " + arrivalMs + " ms");
    }

    private int firstAudioFrameFrom(double arrivalMs) {
        for (int i = 0; i < recording.frames.size(); i++) {
            if (recording.frames.get(i).arrivalMs >= arrivalMs) return i;
        }
        throw new AssertionError("no audio frame from " + arrivalMs + " ms");
    }

    /**
     * Twelve pictures upright at thirty a second, a pause, twelve on the side: each format
     * starts with its key frame. The pictures are stamped 80 to 90 ms ahead. The sound of
     * the screen runs alongside in AAC-ELD frames across the point where its 32-bit
     * timestamp wraps, due about 170 ms after it arrives; one frame never came, and late
     * in the session the phone said its samples due half a millisecond later.
     *
     * <p>The recording receiver read the phone's clock 34 ms off when the session opened
     * and settled within 160 ms, and the phone set its clock back by two thirds of a second
     * as it was turned: neither is the capture's doing, and neither shows in the replay.
     */
    private static SyntheticRecording phoneTurnedOnItsSide() throws Exception {
        SyntheticRecording recording = new SyntheticRecording();
        H264Clip portrait = ReplayClips.portrait();
        H264Clip landscape = ReplayClips.landscape();
        double opened = 233.632;
        recording.receiverSettlesFrom(opened - 20);
        recording.format(portrait);
        for (int i = 0; i < PICTURES_PER_FORMAT; i++) {
            recording.picture(portrait, i, opened + i * PICTURE_PERIOD_MS, 80 + i % 3 * 5);
        }
        double turned = opened + PICTURES_PER_FORMAT * PICTURE_PERIOD_MS + PAUSE_MS;
        List<Double> afterTheTurn = new ArrayList<>();
        for (int i = 0; i < PICTURES_PER_FORMAT; i++) afterTheTurn.add(turned + i * PICTURE_PERIOD_MS);

        Random bytes = new Random(20261115);
        long firstPosition = (1L << 32) - 30 * 480;
        recording.audioFormat("AAC_ELD 44100 Hz, 2 ch, 480 samples per frame");
        int clockSetAt = -1;
        for (int i = 0; i < AUDIO_FRAMES; i++) {
            // Arrivals wander around the pace of the samples; the due times do not.
            double jitterMs = i % 4 * 0.7;
            double leadMs = 170 - jitterMs + (i >= SHIFTED_AUDIO_FRAME ? 0.5 : 0);
            byte[] payload = null;
            if (i != LOST_AUDIO_FRAME) {
                payload = new byte[60 + bytes.nextInt(200)];
                bytes.nextBytes(payload);
            }
            double arrivalMs = opened - 20 + i * AUDIO_FRAME_MS + jitterMs;
            if (clockSetAt < 0 && arrivalMs >= turned) {
                recording.senderClockSteps(CLOCK_STEP_MS);
                clockSetAt = i;
            }
            recording.frame(firstPosition + i * 480L, arrivalMs, leadMs, payload);
        }
        // The pictures of the turned phone are written last: all of them are stamped by
        // the clock as it was set at the turn.
        recording.format(landscape);
        for (int i = 0; i < PICTURES_PER_FORMAT; i++) {
            recording.picture(landscape, i, afterTheTurn.get(i), 80 + i % 3 * 5);
        }
        return recording;
    }
}
