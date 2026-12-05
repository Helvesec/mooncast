package tv.mooncast.receiver.airplay;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * A listener on the loopback whose connections stay open when they are closed, until the
 * trial lets them go: what a close that failed half way leaves behind, which happens when
 * no memory is left to close a socket with. Whoever waited on such a connection goes on
 * waiting, and still reads what its sender, which has seen nothing, sends next.
 */
final class StubbornListener extends ServerSocket {
    private final List<Held> accepted = new CopyOnWriteArrayList<>();

    StubbornListener() throws IOException {
        super(0, 1, TestReceiver.LOOPBACK);
    }

    @Override public Socket accept() throws IOException {
        Held socket = new Held();
        implAccept(socket);
        accepted.add(socket);
        return socket;
    }

    /** Closes for good every connection this listener accepted, and the listener. */
    void letGo() throws IOException {
        for (Held socket : accepted) socket.letGo();
        close();
    }

    private static final class Held extends Socket {
        @Override public void close() {
            // Asked to close, and still open.
        }

        void letGo() throws IOException {
            super.close();
        }
    }
}
