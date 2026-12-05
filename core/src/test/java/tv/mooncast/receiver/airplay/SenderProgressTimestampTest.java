package tv.mooncast.receiver.airplay;

import static org.junit.Assert.*;
import java.nio.charset.StandardCharsets;
import org.junit.Test;

public final class SenderProgressTimestampTest implements SenderParameters.Listener {
    private long anchor;
    private long current;
    private final SenderParameters reader = new SenderParameters(new SenderJournal(ReceiverLog.NONE), this);

    @Test public void aProgressKeepsTheRequestsRtpTimestampIndependentlyOfItsCurrentPosition()
            throws Exception {
        accept("seq=3;rtptime=4294967295");
        assertEquals(200, current);
        assertEquals(0xffffffffL, anchor);
        TrackProgress progress = TrackProgress.fromStreamPositions(100, current, 300, 48000, 77, anchor);
        assertEquals(anchor, progress.streamTimestamp);
        assertEquals(48000, progress.sampleRate);
        assertEquals(77, progress.atNanoTime);
    }

    @Test public void absentOrInvalidRtpInfoKeepsProgressButDoesNotInventAnOutputAnchor()
            throws Exception {
        for (String header : new String[] {null, "seq=3", "rtptime=-1", "rtptime=no",
                "rtptime=4294967296"}) {
            anchor = 999;
            accept(header);
            assertEquals(200, current);
            assertEquals(-1, anchor);
        }
    }

    private void accept(String header) throws Exception {
        String head = "SET_PARAMETER rtsp://host/1 RTSP/1.0"
                + (header == null ? "" : "\r\nRTP-Info: " + header);
        reader.accept(SenderJournalTest.request(head, "text/parameters",
                "progress: 100/200/300\r\n".getBytes(StandardCharsets.US_ASCII)));
    }
    @Override public void onTrackProgress(long start, long current, long end, long timestamp) {
        this.current = current;
        anchor = timestamp;
    }
    @Override public void onVolume(double volume) {}
    @Override public void onTrackInfo(TrackInfoReader.Reading reading) {}
    @Override public void onTrackPlaybackState(TrackPlaybackState state) {}
    @Override public void onTrackArtwork(byte[] cover) {}
}
