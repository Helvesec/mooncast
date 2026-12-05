package tv.mooncast.receiver.harness;

import static org.junit.Assert.*;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackProgress;

public final class ProgressAnchorTest {
    @Test public void theRequestsRtpAnchorAndTheActualStreamRateReachTheHost() throws Exception {
        try (ReceiverFixture fixture = new ReceiverFixture()) {
            FakeSender sender = fixture.sender(new FakeSender.Options().audioAlac(true));
            sender.connect();
            sender.info();
            sender.pair();
            sender.setupSession();
            sender.setupAudio();
            sender.record();
            sender.setProgress(1000, 45100, 442000, "RTP-Info: seq=7;rtptime=4294967000");
            TrackProgress progress = fixture.sink.progresses().get(0);
            assertEquals(1000, progress.positionMs);
            assertEquals(4294967000L, progress.streamTimestamp);
            assertEquals(44100, progress.sampleRate);
            sender.setProgress(1000, 89200, 442000);
            TrackProgress without = fixture.sink.progresses().get(1);
            assertEquals(2000, without.positionMs);
            assertEquals(-1, without.streamTimestamp);
            assertEquals(44100, without.sampleRate);
        }
    }
}
