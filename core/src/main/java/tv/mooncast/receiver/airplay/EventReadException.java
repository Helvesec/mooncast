package tv.mooncast.receiver.airplay;

import java.io.EOFException;
import java.io.IOException;
import java.net.SocketException;
import tv.mooncast.receiver.protocol.BplistException;

/** Fixed diagnostic categories; neither peer text nor exception messages reach the log. */
final class EventReadException extends IOException {
    enum Kind {
        STATUS_LINE("status_line"), HEADER("header");
        final String label;
        Kind(String label) { this.label = label; }
    }

    private final Kind kind;

    EventReadException(Kind kind) {
        super(kind.label);
        this.kind = kind;
    }

    static String kind(Throwable failure) {
        if (failure instanceof EventReadException known) return known.kind.label;
        if (failure instanceof BplistException) return "plist";
        if (failure instanceof SocketException) return "socket";
        if (failure instanceof EOFException) return "truncated";
        return failure instanceof IOException ? "io" : "runtime";
    }
}
