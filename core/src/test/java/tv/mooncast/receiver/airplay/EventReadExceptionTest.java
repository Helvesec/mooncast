package tv.mooncast.receiver.airplay;

import static org.junit.Assert.*;
import java.io.EOFException;
import java.io.IOException;
import java.net.SocketException;
import org.junit.Test;
import tv.mooncast.receiver.protocol.BplistCodec;
import tv.mooncast.receiver.protocol.BplistException;

public final class EventReadExceptionTest {
    private static final String PRIVATE = "untrusted-fixture-value";

    @Test public void arbitraryExceptionTextCannotBecomeADiagnosticKind() {
        assertEquals("io", EventReadException.kind(new IOException(PRIVATE)));
        assertEquals("socket", EventReadException.kind(new SocketException(PRIVATE)));
        assertEquals("truncated", EventReadException.kind(new EOFException(PRIVATE)));
        assertEquals("runtime", EventReadException.kind(new IllegalArgumentException(PRIVATE)));
        assertEquals("runtime", EventReadException.kind(new AssertionError(PRIVATE)));
        BplistException malformed = assertThrows(BplistException.class,
                () -> BplistCodec.readTreeDictionary(new byte[] {1}));
        assertEquals("plist", EventReadException.kind(malformed));
        assertEquals("status_line", EventReadException.kind(
                new EventReadException(EventReadException.Kind.STATUS_LINE)));
        assertEquals("header", EventReadException.kind(new EventReadException(EventReadException.Kind.HEADER)));
    }
}
