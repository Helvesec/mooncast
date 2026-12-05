package tv.mooncast.receiver.net;

import static org.junit.Assert.assertEquals;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.Test;

/** A refused address has a line in the log, and no number of refusals fills the log. */
public final class RefusalJournalTest {
    private static final String WHY = ": not a device of the local network";

    private final List<String> lines = new ArrayList<>();
    private final AtomicLong clock = new AtomicLong(-7_000_000_000L);
    private final RefusalJournal journal = new RefusalJournal(lines::add, clock::get);

    private static InetAddress address(String literal) throws Exception {
        return InetAddress.getByName(literal);
    }

    @Test public void refusalsKeepIpv4AndIpv6PeersOutOfTheJournal() throws Exception {
        InetAddress ipv4 = address("192.0.2.22");
        InetAddress ipv6 = address("2001:db8::22");
        journal.refused(ipv4, "control port");
        journal.refused(ipv6, "event port");
        assertEquals(2, lines.size());
        assertEquals("Peer addresses in the refusal journal, IPv4 then IPv6",
                List.of(false, false), List.of(lines.get(0).contains(ipv4.getHostAddress()),
                        lines.get(1).contains(ipv6.getHostAddress())));
    }

    @Test public void anAddressRefusedAgainAndAgainHasOneLine() throws Exception {
        for (int i = 0; i < 10_000; i++) journal.refused(address("203.0.113.7"), "control port");
        assertEquals(List.of("Connection refused at the control port" + WHY),
                lines);
    }

    @Test public void anAddressRefusedAtSeveralListenersHasOneLine() throws Exception {
        journal.refused(address("203.0.113.7"), "control port");
        journal.refused(address("203.0.113.7"), "event port");
        journal.refused(address("203.0.113.7"), "screen stream port");
        assertEquals(1, lines.size());
    }

    @Test public void theLineAfterAPeriodSaysHowManyRefusalsHadNone() throws Exception {
        for (int i = 0; i < 41; i++) journal.refused(address("100.64.3.9"), "control port");
        clock.addAndGet(RefusalJournal.PERIOD_NS - 1);
        journal.refused(address("100.64.3.9"), "control port");
        assertEquals(1, lines.size());
        clock.addAndGet(1);
        journal.refused(address("100.64.3.9"), "control port");
        journal.refused(address("100.64.3.9"), "control port");
        assertEquals(List.of("Connection refused at the control port" + WHY,
                "Connection refused at the control port" + WHY
                        + " (41 refused without a line before it)"), lines);
    }

    @Test public void asManyAddressesAsThereAreHaveAFewLinesInAPeriod() throws Exception {
        for (int round = 0; round < 3; round++) {
            for (int i = 0; i < 5_000; i++) {
                journal.refused(address("2001:db8::" + Integer.toHexString(i + 1)),
                        "control port");
            }
        }
        assertEquals(RefusalJournal.ADDRESSES_PER_PERIOD, lines.size());
        assertEquals("Connection refused at the control port" + WHY,
                lines.get(lines.size() - 1));

        clock.addAndGet(RefusalJournal.PERIOD_NS);
        journal.refused(address("198.51.100.1"), "control port");
        assertEquals(RefusalJournal.ADDRESSES_PER_PERIOD + 1, lines.size());
        assertEquals("Connection refused at the control port" + WHY + " ("
                + (3 * 5_000 - RefusalJournal.ADDRESSES_PER_PERIOD)
                + " refused without a line before it)", lines.get(lines.size() - 1));
    }

    @Test public void anAddressToldInOnePeriodIsToldAgainInTheNext() throws Exception {
        journal.refused(address("8.8.8.8"), "control port");
        clock.addAndGet(RefusalJournal.PERIOD_NS);
        journal.refused(address("8.8.8.8"), "event port");
        assertEquals(List.of("Connection refused at the control port" + WHY,
                "Connection refused at the event port" + WHY), lines);
    }
}
