package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import tv.mooncast.receiver.RepublishGate.Change;

public class RepublishGateTest {
    @Test public void theFirstReportIsTheNetworkOfTheInitialAnnouncement() {
        assertEquals(Change.NONE, new RepublishGate().onNetwork("wifi 192.168.7.20"));
    }

    @Test public void repeatedReportsOfTheSameNetworkDoNothing() {
        RepublishGate gate = new RepublishGate();
        gate.onNetwork("wifi 192.168.7.20");
        assertEquals(Change.NONE, gate.onNetwork("wifi 192.168.7.20"));
        assertEquals(Change.NONE, gate.onNetwork("wifi 192.168.7.20"));
    }

    @Test public void anotherAddressAnnouncesAgainOnce() {
        RepublishGate gate = new RepublishGate();
        gate.onNetwork("wifi 192.168.7.20");
        assertEquals(Change.ANNOUNCE_AGAIN, gate.onNetwork("wifi 192.168.7.37"));
        assertEquals(Change.NONE, gate.onNetwork("wifi 192.168.7.37"));
    }

    @Test public void theSameNetworkComingBackAnnouncesAgain() {
        RepublishGate gate = new RepublishGate();
        gate.onNetwork("wifi 192.168.7.20");
        assertEquals(Change.LOST, gate.onNetwork(null));
        assertEquals(Change.ANNOUNCE_AGAIN, gate.onNetwork("wifi 192.168.7.20"));
    }

    @Test public void aNetworkAppearingAfterAStartWithoutOneAnnouncesAgain() {
        RepublishGate gate = new RepublishGate();
        assertEquals(Change.LOST, gate.onNetwork(null));
        assertEquals(Change.ANNOUNCE_AGAIN, gate.onNetwork("ethernet 10.0.0.5"));
    }

    @Test public void aNetworkIsTakenToBeThereUntilItIsReportedLost() {
        RepublishGate gate = new RepublishGate();
        assertTrue(gate.connected());
        gate.onNetwork("wifi 192.168.7.20");
        assertTrue(gate.connected());
    }

    @Test public void aLostNetworkIsToldOnceAndLastsUntilOneIsBack() {
        RepublishGate gate = new RepublishGate();
        gate.onNetwork("wifi 192.168.7.20");
        assertEquals(Change.LOST, gate.onNetwork(null));
        assertFalse(gate.connected());
        assertEquals(Change.NONE, gate.onNetwork(null));
        assertFalse(gate.connected());
        gate.onNetwork("wifi 192.168.7.20");
        assertTrue(gate.connected());
    }
}
