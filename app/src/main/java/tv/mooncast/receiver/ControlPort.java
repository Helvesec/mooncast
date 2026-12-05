package tv.mooncast.receiver;

import java.io.IOException;
import java.net.BindException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;

/**
 * Which port the receiver listens on for senders. It wants one port, and another app may
 * hold it: a television can carry a second receiver, which was there first. The receiver
 * then listens on a port the system picks. A sender loses nothing by it, since it connects
 * to the port the announcement names; what would cost it everything is a receiver that
 * does not start.
 *
 * <p>A receiver that listens elsewhere looks now and then whether the port it wants is
 * free again, and moves back to it while no sender is connected to it.
 */
final class ControlPort {
    /** Asks the system for any free port. */
    static final int ANY = 0;
    /** How often a receiver that listens elsewhere looks at the port it wants. */
    static final long RETURN_CHECK_MS = 30_000;

    /** Starts listening on a port, or says why not. */
    interface Opener<T> {
        T open(int port) throws IOException;
    }

    private ControlPort() {}

    /**
     * Opens on {@code wanted}, or on a port the system picks when {@code wanted} cannot be
     * bound. Any other failure is not one another port would cure, and is thrown as it is.
     *
     * @return what {@code opener} opened; it knows the port it listens on
     */
    static <T> T open(int wanted, Opener<T> opener) throws IOException {
        try {
            return opener.open(wanted);
        } catch (BindException taken) {
            if (wanted == ANY) throw taken;
            try {
                return opener.open(ANY);
            } catch (IOException | RuntimeException noOther) {
                noOther.addSuppressed(taken);
                throw noOther;
            }
        }
    }

    /**
     * Whether moving the receiver to another port now would cut a sender off: the move
     * closes the receiver core and every connection to it. A sender counts from the moment
     * it is connected, not only once it has a session: one that is pairing, or that is being
     * told what the receiver can do, has none yet, and would see its connection drop.
     *
     * @param connectedSenders how many senders are connected to the receiver core
     * @param inSession whether a session is in progress
     * @param showingMedia whether a video or a photo a sender handed over is on screen
     * @param codes the board of the pairing codes, asked here whether a code a sender asked
     *     for is on screen: its sender may have left while its user reads the code, and
     *     comes back with it to the receiver core that shows it, on the port it found it
     *     on. The board itself is asked for, and not what a caller read on it, so that no
     *     caller can leave the code out: it is no connected sender, and was forgotten once
     */
    static boolean moveWouldCutASender(int connectedSenders, boolean inSession,
            boolean showingMedia, PairingCodeBoard codes) {
        return connectedSenders > 0 || inSession || showingMedia || codes.showsCode();
    }

    /**
     * Whether {@code port} can be listened on right now, on every interface as the receiver
     * does. The port is held for the time of the question only.
     */
    static boolean isFree(int port) {
        try (ServerSocket probe = new ServerSocket()) {
            probe.setReuseAddress(true);
            probe.bind(new InetSocketAddress(port), 1);
            return true;
        } catch (IOException taken) {
            return false;
        }
    }
}
