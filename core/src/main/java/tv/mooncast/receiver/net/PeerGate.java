package tv.mooncast.receiver.net;

import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.util.function.Consumer;

/**
 * What every listener of a receiver asks before it serves a connection it accepted: a
 * connection the {@link PeerRule} does not serve is closed here, before a byte of it is
 * read and without a byte of answer, and told to the log through a {@link RefusalJournal}.
 * One gate serves all the listeners of a receiver, so that an address refused at several
 * of them still has one line.
 *
 * <p>The gate also keeps the log true to the rule. A device joins a network, leaves one or
 * stops giving the list of its interfaces while its receiver runs, and the rule follows
 * it: the line written at the start then no longer says what a connection is judged by.
 * So what the rule tells is looked at again for each connection, and written again when
 * it is no longer what the log was last told: once for each change, before the line of a
 * refusal it explains. What changed may be a link the line counts and does not write: the
 * line is then written again as it was, and says that it changed.
 */
public final class PeerGate {
    private static final String CHANGED = "Whom this receiver serves changed. ";

    private final PeerRule rule;
    private final Consumer<String> log;
    private final RefusalJournal refusals;
    /** What the log was last told of the rule; null until the receiver started. */
    private PeerRule.Told told;

    /** A gate that writes its lines to {@code log}. */
    public PeerGate(PeerRule rule, Consumer<String> log) {
        this.rule = rule;
        this.log = log;
        this.refusals = new RefusalJournal(log);
    }

    /** The receiver starts: whom the rule serves goes to the log ({@link PeerRule#told}). */
    public synchronized void started() {
        told = rule.tells();
        log.accept(told.line());
    }

    /**
     * True when {@code connection} may be served. When it may not, it is closed and
     * {@code listener}, which names the port it came to, goes into the line of the log.
     */
    public boolean admits(Socket connection, String listener) {
        InetAddress peer = connection.getInetAddress();
        boolean served = peer != null && rule.serves(peer);
        tellWhatChanged();
        if (served) return true;
        // Told first: whoever sees the connection close finds the line already written.
        if (peer != null) refusals.refused(peer, listener);
        try {
            connection.close();
        } catch (IOException ignored) {
            // Closing is best effort.
        }
        return false;
    }

    /** A gate whose receiver wrote no line of a start has none to write again. */
    private synchronized void tellWhatChanged() {
        if (told == null) return;
        PeerRule.Told now = rule.tells();
        if (now.equals(told)) return;
        told = now;
        log.accept(CHANGED + now.line());
    }
}
