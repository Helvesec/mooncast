package tv.mooncast.receiver.airplay;

import java.net.InetAddress;
import tv.mooncast.receiver.net.HttpRequest;

/** Holds optional remote headers until their session takes ownership; never across sessions. */
final class ConnectionMusicRemote implements AutoCloseable {
    private final ReceiverConfig config;
    private DacpRemote pending;
    private boolean closed;

    ConnectionMusicRemote(ReceiverConfig config) { this.config = config; }

    void accept(HttpRequest request, InetAddress sender) {
        DacpRemote remote;
        synchronized (this) {
            if (closed) return;
            if (pending == null) {
                if (request.header("DACP-ID") == null && request.header("Active-Remote") == null) return;
                pending = new DacpRemote(config, sender, config.log);
            }
            remote = pending;
        }
        remote.accept(request);
    }

    synchronized DacpRemote take(InetAddress sender) {
        if (closed) return null;
        DacpRemote result = pending != null ? pending : new DacpRemote(config, sender, config.log);
        pending = null;
        return result;
    }

    @Override public void close() {
        DacpRemote remote;
        synchronized (this) {
            closed = true;
            remote = pending;
            pending = null;
        }
        if (remote != null) remote.close();
    }
}
