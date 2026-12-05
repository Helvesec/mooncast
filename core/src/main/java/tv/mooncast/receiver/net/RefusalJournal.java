package tv.mooncast.receiver.net;

import java.net.InetAddress;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * The lines a receiver writes for the connections it refuses. Whoever is refused comes
 * back, a device that looks for its receiver every few seconds as well as one that opens
 * connections without end, and a line for each would fill the log of the device and push
 * out of it what its owner looks for. So an address has one line for {@link #PERIOD_NS},
 * and {@link #ADDRESSES_PER_PERIOD} addresses have one in that time: the refusals that had
 * none are counted, and the next line says how many they were.
 */
public final class RefusalJournal {
    /** How long an address that had its line has no other: ten minutes. */
    static final long PERIOD_NS = 600_000_000_000L;
    /** How many addresses have a line in one period. */
    static final int ADDRESSES_PER_PERIOD = 8;

    private final Consumer<String> log;
    private final LongSupplier clock;
    /** The addresses that had a line in the period that runs. */
    private final Set<InetAddress> told = new HashSet<>();
    private boolean started;
    private long periodStartNs;
    /** The refusals that had no line since the last line written. */
    private long untold;

    public RefusalJournal(Consumer<String> log) {
        this(log, System::nanoTime);
    }

    /** A journal that reads the time, in nanoseconds, from {@code clock}. */
    RefusalJournal(Consumer<String> log, LongSupplier clock) {
        this.log = log;
        this.clock = clock;
    }

    /** A connection from {@code peer} was refused at {@code listener}, "control port" for one. */
    public synchronized void refused(InetAddress peer, String listener) {
        long now = clock.getAsLong();
        if (!started || now - periodStartNs >= PERIOD_NS) {
            started = true;
            periodStartNs = now;
            told.clear();
        }
        if (told.contains(peer) || told.size() >= ADDRESSES_PER_PERIOD) {
            untold++;
            return;
        }
        told.add(peer);
        String line = "Connection refused at the " + listener
                + ": not a device of the local network";
        if (untold > 0) line += " (" + untold + " refused without a line before it)";
        untold = 0;
        log.accept(line);
    }
}
