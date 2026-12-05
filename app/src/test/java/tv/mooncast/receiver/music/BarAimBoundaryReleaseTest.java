package tv.mooncast.receiver.music;

import static org.junit.Assert.*;
import org.junit.Test;

public final class BarAimBoundaryReleaseTest {
    @Test public void leavingABoundaryPressClearsItsHeldBit() {
        MeasuredBarSender rig = new MeasuredBarSender(-230, 0);
        rig.down(0, false, 0);
        rig.aim.endGesture();
        rig.tap(100, true);
        rig.tap(215, true);
        rig.at(555);
        assertTrue(rig.journal.stream().anyMatch(line -> line.contains("order=end reason=released")));
        assertFalse(rig.journal.stream().anyMatch(line -> line.contains("lost_release")));
        rig.at(810);
        assertEquals(2, rig.orders.size());
    }
}
