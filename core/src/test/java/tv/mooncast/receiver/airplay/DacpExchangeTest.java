package tv.mooncast.receiver.airplay;

import static org.junit.Assert.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.Inet6Address;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketAddress;
import java.nio.charset.StandardCharsets;
import org.junit.Test;

public class DacpExchangeTest {
    @Test public void aCommandIsReportedSentOnlyAfterItsOutputWasFlushed() throws Exception {
        for (boolean failFlush : new boolean[] {false, true}) {
            Peer socket = new Peer(failFlush);
            int[] reports = {0};
            try {
                assertEquals(204, DacpExchange.send(socket, endpoint(), "123", MusicCommand.PAUSE,
                        () -> {
                            assertTrue(socket.flushed);
                            assertTrue(socket.bytes.toString(StandardCharsets.US_ASCII)
                                    .endsWith("\r\n\r\n"));
                            reports[0]++;
                        }));
                assertFalse(failFlush);
            } catch (IOException expected) {
                assertTrue(failFlush);
            }
            assertEquals(failFlush ? 0 : 1, reports[0]);
        }
    }

    @Test public void aPositionIsSentAsThePlayingTimeInMilliseconds() throws Exception {
        Peer socket = new Peer(false);
        assertEquals(204, DacpExchange.send(socket, endpoint(), "123",
                MusicCommand.position(83_000), () -> {}));
        assertTrue(socket.bytes.toString(StandardCharsets.US_ASCII).startsWith(
                "GET /ctrl-int/1/setproperty?dacp.playingtime=83000 HTTP/1.1\r\n"));
        assertTrue(socket.bytes.toString(StandardCharsets.US_ASCII)
                .contains("\r\nActive-Remote: 123\r\n"));
    }

    @Test public void aPositionIsNeverNegativeAndNamesItselfInTheJournal() {
        assertThrows(IllegalArgumentException.class, () -> MusicCommand.position(-1));
        assertEquals("POSITION 0 ms", MusicCommand.position(0).toString());
        assertEquals("PAUSE", MusicCommand.PAUSE.toString());
        assertTrue(MusicCommand.position(0).movesPosition());
        assertFalse(MusicCommand.PLAY.movesPosition());
        assertEquals(MusicCommand.position(1_000), MusicCommand.position(1_000));
        assertNotEquals(MusicCommand.position(1_000), MusicCommand.position(2_000));
    }

    @Test public void anIpv6ZoneIsUsedForTheSocketButNeverSentInTheHostHeader() throws Exception {
        Inet6Address scoped = Inet6Address.getByAddress(null,
                InetAddress.getByName("fe80::1234").getAddress(), 7);
        InetSocketAddress target = new InetSocketAddress(scoped, 3000);
        Peer socket = new Peer(false);
        assertEquals(204, DacpExchange.send(socket, target, "123", MusicCommand.PAUSE, () -> {}));
        assertSame(target, socket.target);
        String request = socket.bytes.toString(StandardCharsets.US_ASCII);
        assertTrue(request.contains("Host: [fe80:0:0:0:0:0:0:1234]:3000\r\n"));
        assertFalse(request.contains("%"));
    }

    @Test public void statusReasonAndCarriageReturnAreOptional() throws Exception {
        for (String status : new String[] {"HTTP/1.1 204\r\n", "HTTP/1.1 204\n",
                "HTTP/1.1 204 No Content\n", "HTTP/1.0 204 \r\n"}) {
            Peer socket = new Peer(false, status);
            assertEquals(status, 204, DacpExchange.send(socket, endpoint(), "123",
                    MusicCommand.PLAY, () -> {}));
        }
    }

    @Test public void toleranceDoesNotAcceptMalformedOrUnboundedStatusLines() throws Exception {
        for (String status : new String[] {"HTTP/1.1 204x\n", "HTTP/1.1 20x\n",
                "HTTP/1.2 204\n", "HTTP/1.1 20\n", "HTTP/1.1 204",
                "HTTP/1.1 199\n", "HTTP/1.1 600\n", "HTTP/1.1 204 " + "x".repeat(500) + "\n"}) {
            try {
                DacpExchange.send(new Peer(false, status), endpoint(), "123",
                        MusicCommand.PLAY, () -> {});
                fail("Malformed or incomplete status accepted");
            } catch (IOException expected) { }
        }
    }

    private static InetSocketAddress endpoint() {
        return new InetSocketAddress(InetAddress.getLoopbackAddress(), 3000);
    }

    private static final class Peer extends Socket {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        final boolean failFlush;
        final String response;
        boolean flushed;
        SocketAddress target;
        Peer(boolean failFlush) { this(failFlush, "HTTP/1.1 204 OK\r\n\r\n"); }
        Peer(boolean failFlush, String response) {
            this.failFlush = failFlush;
            this.response = response;
        }
        @Override public void connect(SocketAddress endpoint, int timeout) { target = endpoint; }
        @Override public void setSoTimeout(int timeout) { }
        @Override public OutputStream getOutputStream() {
            return new OutputStream() {
                @Override public void write(int value) { bytes.write(value); }
                @Override public void flush() throws IOException {
                    if (failFlush) throw new IOException("Unwritable output");
                    flushed = true;
                }
            };
        }
        @Override public InputStream getInputStream() {
            return new ByteArrayInputStream(response.getBytes(StandardCharsets.US_ASCII));
        }
    }
}
