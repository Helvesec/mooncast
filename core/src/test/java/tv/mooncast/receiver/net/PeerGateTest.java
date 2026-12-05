package tv.mooncast.receiver.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.net.InetAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

/** What a listener is told of a connection it accepted, and what becomes of the connection. */
public final class PeerGateTest {
    private static final String LOCAL =
            "Serving the devices on this device's interface links, plus link-local addresses";
    private static final String CHANGED = "Whom this receiver serves changed. ";

    /** What happened, in order: the lines of the log and the closing of connections. */
    private final List<String> happened = new ArrayList<>();

    /** A connection from {@code peer} that nothing is behind. */
    private final class Connection extends Socket {
        private final InetAddress peer;

        Connection(String peer) throws Exception {
            this.peer = peer == null ? null : InetAddress.getByName(peer);
        }

        @Override public InetAddress getInetAddress() { return peer; }

        @Override public void close() { happened.add("closed"); }
    }

    private PeerGate gate(PeerRule rule) {
        return new PeerGate(rule, happened::add);
    }

    @Test public void aConnectionTheRuleServesIsLeftOpenAndNotSpokenOf() throws Exception {
        assertTrue(gate(PeerRule.localNetwork(List::<AddressPrefix>of))
                .admits(new Connection("169.254.7.20"), "control port"));
        assertEquals(List.of(), happened);
    }

    /**
     * Closed first and told afterwards, a refused connection was seen closed before its
     * line was written: whoever looked at the log at that moment, a test or the owner of
     * the device, found nothing about it.
     */
    @Test public void aRefusedConnectionIsToldAndThenClosed() throws Exception {
        assertFalse(gate(PeerRule.localNetwork(List::<AddressPrefix>of))
                .admits(new Connection("203.0.113.7"), "control port"));
        assertEquals(List.of("Connection refused at the control port: "
                + "not a device of the local network", "closed"), happened);
    }

    /** A listener is answered whatever becomes of the reading of the interfaces. */
    @Test public void aGateWhoseRuleCannotReadTheInterfacesStillAnswersItsListeners()
            throws Exception {
        PeerGate gate = gate(PeerRule.localNetwork(() -> {
            throw new IllegalStateException("no list of interfaces");
        }));
        assertFalse(gate.admits(new Connection("192.168.7.20"), "control port"));
        assertFalse(gate.admits(new Connection("2001:db8:1:2::77"), "control port"));
        assertTrue(gate.admits(new Connection("fe80::7"), "video port"));
        assertEquals(List.of(
                "Connection refused at the control port: not a device of the "
                        + "local network", "closed",
                "Connection refused at the control port: "
                        + "not a device of the local network", "closed"), happened);
    }

    /**
     * The line of the start was the only one to say what the receiver read of its device,
     * and the rule reads the device again while the receiver runs: a television started
     * before its network kept "on no link" in its log while it served that network, and a
     * reading that began to fail was told nowhere, the telephone it had served being
     * refused as a stranger. What the rule tells is now written again when it changed,
     * once for each change, whatever address the connection that shows it comes from, and
     * before the line of the refusal it explains.
     */
    @Test public void whatTheRuleReadsOfTheDeviceIsToldAgainOnceWhenItChanged() throws Exception {
        List<AddressPrefix> links = new ArrayList<>();
        String[] failure = new String[1];
        PeerGate gate = gate(PeerRule.localNetwork(() -> {
            if (failure[0] != null) throw new IllegalStateException(failure[0]);
            return links;
        }));
        gate.started();
        assertEquals(List.of(LOCAL + " only, the interfaces of this device are on no link"),
                happened);
        assertTrue(gate.admits(new Connection("169.254.7.20"), "control port"));
        assertEquals(1, happened.size());

        // The device joins its network. A telephone comes by a private address.
        happened.clear();
        links.add(AddressPrefix.of(InetAddress.getByName("192.168.7.37"), 24));
        links.add(AddressPrefix.of(InetAddress.getByName("2001:db8:1:2::37"), 64));
        assertTrue(gate.admits(new Connection("192.168.7.20"), "control port"));
        assertEquals(List.of(CHANGED + LOCAL + ". Known links: 2"), happened);
        assertTrue(gate.admits(new Connection("2001:db8:1:2::77"), "event port"));
        assertTrue(gate.admits(new Connection("192.168.7.20"), "video port"));
        assertEquals(1, happened.size());

        // The interfaces can no longer be read: said once, then the refusal it explains.
        happened.clear();
        failure[0] = "no list of interfaces";
        assertFalse(gate.admits(new Connection("2001:db8:1:2::77"), "control port"));
        assertEquals(List.of(CHANGED + LOCAL + " only, the interfaces of this device could not "
                + "be read (java.lang.IllegalStateException)",
                "Connection refused at the control port: "
                + "not a device of the local network", "closed"), happened);
        assertFalse(gate.admits(new Connection("192.168.7.20"), "control port"));
        assertFalse(gate.admits(new Connection("2001:db8:1:2::77"), "control port"));
        assertEquals(List.of(
                "Connection refused at the control port: not a device of the "
                        + "local network", "closed", "closed"),
                happened.subList(3, happened.size()));

        // They are read again, in another order: said once, and the telephone is served.
        happened.clear();
        failure[0] = null;
        java.util.Collections.reverse(links);
        assertTrue(gate.admits(new Connection("2001:db8:1:2::77"), "control port"));
        assertEquals(List.of(CHANGED + LOCAL + ". Known links: 2"), happened);
        java.util.Collections.reverse(links);
        assertTrue(gate.admits(new Connection("2001:db8:1:2::77"), "control port"));
        assertEquals(1, happened.size());
    }

    /**
     * The gate compared the line it had written with the line of now. A link that the line
     * counts and does not write gave way to another, the count stayed the same and so did
     * the line: nothing was written, and the device the old link served was refused as a
     * stranger with no line to explain it.
     */
    @Test public void aChangeAmongTheLinksThatAreNotWrittenIsToldAsWell() throws Exception {
        List<AddressPrefix> links = new ArrayList<>();
        links.add(AddressPrefix.of(InetAddress.getByName("192.168.7.37"), 24));
        links.add(AddressPrefix.of(InetAddress.getByName("203.0.113.70"), 31));
        PeerGate gate = gate(PeerRule.localNetwork(() -> links));
        String line = LOCAL + ". Known links: 2";
        gate.started();
        assertTrue(gate.admits(new Connection("203.0.113.71"), "control port"));
        assertEquals(List.of(line), happened);

        // The link between two devices gives way to another, numbered the same way.
        happened.clear();
        links.set(1, AddressPrefix.of(InetAddress.getByName("198.51.100.8"), 31));
        assertTrue(gate.admits(new Connection("198.51.100.9"), "control port"));
        assertEquals(List.of(CHANGED + line), happened);
        assertFalse(gate.admits(new Connection("203.0.113.71"), "control port"));
        assertEquals(List.of(CHANGED + line, "Connection refused at the "
                + "control port: not a device of the local network", "closed"), happened);

        // Once for each change: the same links, in another order, are not told again.
        happened.clear();
        java.util.Collections.reverse(links);
        assertTrue(gate.admits(new Connection("198.51.100.9"), "video port"));
        assertEquals(List.of(), happened);
    }

    /** The line of a start is that of the receiver: a gate nobody started writes none. */
    @Test public void aGateThatWasNotStartedWritesNothingOfItsRule() throws Exception {
        List<AddressPrefix> links = new ArrayList<>();
        PeerGate gate = gate(PeerRule.localNetwork(() -> links));
        assertTrue(gate.admits(new Connection("169.254.7.20"), "control port"));
        links.add(AddressPrefix.of(InetAddress.getByName("2001:db8:1:2::37"), 64));
        assertTrue(gate.admits(new Connection("2001:db8:1:2::77"), "control port"));
        assertEquals(List.of(), happened);
    }

    /** A rule given for a trial tells the same of itself whatever it then serves. */
    @Test public void aRuleThatTellsTheSameIsNotToldAgain() throws Exception {
        boolean[] foreign = new boolean[1];
        PeerGate gate = gate(peer -> !foreign[0]);
        gate.started();
        assertTrue(gate.admits(new Connection("203.0.113.7"), "control port"));
        foreign[0] = true;
        assertFalse(gate.admits(new Connection("203.0.113.7"), "control port"));
        assertEquals(List.of("Serving the addresses that a rule given for a trial names",
                "Connection refused at the control port: "
                + "not a device of the local network", "closed"), happened);
    }

    @Test public void aConnectionWithoutAnAddressIsClosedWithoutALine() throws Exception {
        assertFalse(gate(PeerRule.ANYONE).admits(new Connection(null), "event port"));
        assertEquals(List.of("closed"), happened);
    }
}
