package tv.mooncast.receiver.music;

import static org.junit.Assert.*;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;

public final class BarAimDepartureResultTest {
    @Test public void anImmediateClosedReplyNamesItsResultOnce() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.delayedRefusal = MusicCommand.Result.CLOSED;
        rig.refusedAfterMs = 0;
        rig.tap(0, true);
        List<String> departures = departures(rig);
        assertEquals(1, departures.size());
        assertTrue(departures.get(0).contains("result=closed"));
    }

    @Test public void aTimeoutAfterNoAckStillNamesItsResultOnce() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.acknowledges = false;
        rig.tap(0, true);
        rig.at(1_000);
        assertTrue(rig.journal.stream().anyMatch(s -> s.startsWith("Bar aim expiration reason=no_ack ")));
        assertTrue(departures(rig).isEmpty());
        rig.at(5_000);
        rig.orders.get(0).completion().accept(MusicCommand.Result.TIMED_OUT);
        rig.orders.get(0).completion().accept(MusicCommand.Result.TIMED_OUT);
        List<String> departures = departures(rig);
        assertEquals(1, departures.size());
        assertTrue(departures.get(0).contains("result=timed_out"));
    }

    private static List<String> departures(MeasuredBarSender rig) {
        return rig.journal.stream().filter(s -> s.startsWith("Bar aim order=")
                && s.contains(" submitted_at_ms=")).toList();
    }
}
