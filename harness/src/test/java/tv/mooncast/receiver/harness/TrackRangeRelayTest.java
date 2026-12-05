package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertEquals;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.TrackProgress;

public final class TrackRangeRelayTest {
    @Rule public final Timeout limit = Timeout.seconds(20);

    @Test public void theHostDistinguishesAnOldTrackFromUnknownLengthAndValidProgress()
            throws Exception {
        try (ReceiverFixture fixture = new ReceiverFixture()) {
            FakeSender sender = fixture.sender(new FakeSender.Options().audioAlac(true));
            sender.connect();
            sender.info();
            sender.pair();
            sender.setupSession();
            sender.setupAudio();
            sender.record();
            long start = 1000;
            long end = start + 60L * 44100;
            sender.setProgress(start, start + 66L * 44100, end);
            sender.setProgress(start, start + 10L * 44100, start);
            sender.setProgress(start, start + 63L * 44100, end);
            sender.setProgress(start, start + 10L * 44100, end);

            assertEquals(4, fixture.sink.progresses().size());
            TrackProgress mismatch = fixture.sink.progresses().get(0);
            assertEquals(TrackProgress.Range.MISMATCH, mismatch.range);
            assertEquals(0, mismatch.durationMs);
            assertEquals(TrackProgress.Range.UNKNOWN, fixture.sink.progresses().get(1).range);
            assertEquals(TrackProgress.Range.UNKNOWN, fixture.sink.progresses().get(2).range);
            TrackProgress valid = fixture.sink.progresses().get(3);
            assertEquals(TrackProgress.Range.IN_TRACK, valid.range);
            assertEquals(10000, valid.positionMs);
            assertEquals(60000, valid.durationMs);
        }
    }
}
