package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;

/**
 * What a sender says and asks beside its streams leaves one line each in the receiver's
 * log: a trial with a real sender is read from them.
 */
public final class SessionJournalTest {
    @Rule public final Timeout limit = Timeout.seconds(20);

    private ReceiverFixture fixture;

    @Before public void start() throws Exception {
        fixture = new ReceiverFixture();
    }

    @After public void stop() {
        fixture.close();
    }

    @Test public void aVolumeLeavesALineWithItsValue() throws Exception {
        FakeSender sender = fixture.streamingSender(new FakeSender.Options());

        sender.setVolume(-11.123877);

        assertEquals(List.of("SET_PARAMETER text/parameters, 20 bytes: volume -11.123877 dB"),
                lines("SET_PARAMETER"));
    }

    /** The form it would take during a video played from its address: no session at all. */
    @Test public void aVolumeSetWithoutASessionLeavesItsLineToo() throws Exception {
        FakeSender sender = fixture.sender(new FakeSender.Options());
        sender.connect();

        sender.setVolume(-20);

        assertEquals(List.of("SET_PARAMETER text/parameters, 20 bytes: volume -20.000000 dB"),
                lines("SET_PARAMETER"));
    }

    /**
     * Eight megabytes of parameters, from a connection that never paired: answered, told
     * in one short line, and the receiver goes on. The app that hosts it died of the line
     * this once made.
     */
    @Test public void eightMegabytesOfParametersAreAnsweredAndToldInOneShortLine()
            throws Exception {
        FakeSender sender = fixture.sender(new FakeSender.Options());
        sender.connect();

        sender.setParameter("text/parameters", "a:\n".repeat((8 << 20) / 3).getBytes("US-ASCII"));
        sender.setVolume(-20);

        assertEquals(List.of("SET_PARAMETER text/parameters, 8388606 bytes: "
                + "parameters not read: over 4096 bytes",
                "SET_PARAMETER text/parameters, 20 bytes: volume -20.000000 dB"),
                lines("SET_PARAMETER"));
    }

    @Test public void theCommandsOfASessionLeaveALineEach() throws Exception {
        FakeSender sender = fixture.streamingSender(new FakeSender.Options()
                .feedbackPeriodMs(0));
        Map<String, Object> command = new LinkedHashMap<>();
        command.put("type", "updateMRSupportedCommands");
        command.put("params", new byte[12]);

        sender.audioMode("default");
        sender.feedback();
        sender.flush();
        sender.command(command);

        assertEquals(List.of(
                "POST /audioMode (application/x-apple-binary-plist, 64 bytes): "
                        + "{audioMode=default}",
                // The FLUSH names the next frame, as an iPhone's does.
                "FLUSH, RTP-Info " + sender.audio().nextFrameInfo(),
                "POST /command (application/x-apple-binary-plist, 103 bytes): "
                        + "{type=updateMRSupportedCommands, params=<12 bytes>}"),
                lines("POST /", "FLUSH"));
        assertTrue(fixture.log(), fixture.sink.saw("audioFlush"));
    }

    /** The lines of the receiver's log that start with one of {@code starts}, in order. */
    private List<String> lines(String... starts) {
        List<String> found = new ArrayList<>();
        for (String line : fixture.log().split("\n")) {
            for (String start : starts) {
                if (line.startsWith(start)) found.add(line);
            }
        }
        return found;
    }
}
