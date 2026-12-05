package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.net.PeerGate;
import tv.mooncast.receiver.net.PeerRule;

/** Event bytes are drained, never interpreted as requests or constrained by a reply deadline. */
public final class EventDrainTest {
    @Rule public final Timeout limit = Timeout.seconds(12);

    @Test public void contentAndASilentIntervalDoNotEndTheSendersConnection() throws Exception {
        ServerSocket listener = new ServerSocket(0, 2, InetAddress.getLoopbackAddress());
        EventChannel channel = new EventChannel(listener,
                new PeerGate(PeerRule.ANYONE, line -> {}), TestThreads.printing());
        channel.start();
        try (Socket sender = new Socket(listener.getInetAddress(), channel.port())) {
            sender.getOutputStream().write("POST /command RTSP/1.0\r\nContent-Length: 20\r\n\r\n"
                    .getBytes(StandardCharsets.US_ASCII));
            // A request-shaped prefix does not arm the former five-second message timeout.
            assertStillOpenAndSilent(sender, 5_300);
            sender.getOutputStream().write(new byte[10_000]);
            sender.getOutputStream().write("\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
            assertStillOpenAndSilent(sender, 100);
            channel.close();
            sender.setSoTimeout(1_000);
            assertEquals(-1, sender.getInputStream().read());
        } finally {
            channel.close();
        }
    }

    private static void assertStillOpenAndSilent(Socket sender, int waitMs) throws Exception {
        sender.setSoTimeout(waitMs);
        try {
            sender.getInputStream().read();
            fail("the event connection must remain open without any response");
        } catch (SocketTimeoutException expected) {
            // The sender decides when the next bytes arrive, until the session ends.
        }
    }
}
