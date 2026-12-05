package tv.mooncast.receiver.airplay;

import java.io.IOException;

/**
 * A request reached a session that is already closed: the watchdog, a sender taking over or
 * the host closed it while the request was on its way.
 */
final class SessionClosedException extends IOException {
    private static final long serialVersionUID = 1L;

    SessionClosedException() {
        super("The session is closed");
    }
}
