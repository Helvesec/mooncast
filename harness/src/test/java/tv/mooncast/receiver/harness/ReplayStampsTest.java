package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertEquals;

import java.io.File;
import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** What a replay stamps its pictures and its sound with, from what a recording says of them. */
public final class ReplayStampsTest {
    /** What three decimals in the index round away, on the three numbers a stamp is made of. */
    private static final double ROUNDING_MS = 0.002;

    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    @Test public void stampsAreTheSendersWhateverTheReceiverMadeOfThem() throws Exception {
        // Thirty pictures a second, stamped 85 ms ahead, with their sound due 170 ms after it
        // arrives. The receiver's reading of the clock settles over the first 160 ms, and
        // the sender sets its clock back two thirds of a second in the middle.
        H264Clip portrait = ReplayClips.portrait();
        SyntheticRecording recording = new SyntheticRecording()
                .receiverSettlesFrom(100)
                .audioFormat("AAC_ELD 44100 Hz, 2 ch, 480 samples per frame")
                .format(portrait);
        for (int i = 0; i < 30; i++) {
            if (i == 20) recording.senderClockSteps(-667.185);
            double arrivalMs = 100 + i * 33.367;
            recording.picture(portrait, i, arrivalMs, 85 - i % 4);
            for (int frame = i * 3; frame < i * 3 + 3; frame++) {
                recording.frame(frame * 480L, arrivalMs + (frame - i * 3) * 10.9, 170, new byte[9]);
            }
        }
        File directory = folder.newFolder("session-01");
        recording.write(directory);
        try (RecordedSession session = RecordedSession.open(directory)) {
            // The receiver wrote the first pictures as due 34 ms later than they were stamped.
            assertEquals(85 + 34, session.video().pictures().get(0).leadMs, ROUNDING_MS);

            ReplayWindow window = ReplayWindow.of(session, 0, Double.POSITIVE_INFINITY, true);
            ReplayStamps stamps = ReplayStamps.of(window);
            assertEquals("stretches between steps of the sender's clock", 2, stamps.stretches());
            List<RecordedVideo.Picture> pictures = window.pictures;
            for (int i = 0; i < 30; i++) {
                assertEquals("advance of picture " + i, recording.pictures.get(i).leadMs,
                        stamps.leadMs(pictures.get(i).arrivalMs, pictures.get(i).senderMs),
                        ROUNDING_MS);
            }
            for (int i = 0; i < 90; i++) {
                RecordedAudio.Frame frame = window.audioFrames.get(i);
                assertEquals("advance of audio frame " + i, 170,
                        stamps.leadMs(frame.arrivalMs, frame.dueMs), ROUNDING_MS);
            }
        }
    }

    @Test public void clockThatGainsIsOneStretchAroundItsMedian() throws Exception {
        // Two clocks never run at one rate. Here the sender's gains 0.2 ms a picture on the
        // receiver's, which followed it and found every picture 85 ms ahead. That is no
        // step: the stamps are carried over with one offset, their gaps are the sender's,
        // and the advance is the recorded one in the middle of the stretch, 2 ms off at
        // its ends.
        H264Clip portrait = ReplayClips.portrait();
        SyntheticRecording recording = new SyntheticRecording().format(portrait);
        for (int i = 0; i < 21; i++) {
            recording.picture(portrait, i, 100 + i * 33.367, 85);
            recording.senderClockSteps(0.2);
        }
        File directory = folder.newFolder("session-02");
        recording.write(directory);
        try (RecordedSession session = RecordedSession.open(directory)) {
            ReplayWindow window = ReplayWindow.of(session, 0, Double.POSITIVE_INFINITY, true);
            ReplayStamps stamps = ReplayStamps.of(window);
            assertEquals(1, stamps.stretches());
            for (int i = 0; i < 21; i++) {
                RecordedVideo.Picture picture = window.pictures.get(i);
                assertEquals(85, picture.leadMs, ROUNDING_MS);
                assertEquals("advance of picture " + i, 85 + (i - 10) * 0.2,
                        stamps.leadMs(picture.arrivalMs, picture.senderMs), ROUNDING_MS);
            }
        }
    }
}
