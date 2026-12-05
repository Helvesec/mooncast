package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;

public final class AudioSenderTest {
    @Rule public final Timeout limit = Timeout.seconds(20);

    private final InetAddress local = InetAddress.getLoopbackAddress();

    /**
     * A FLUSH that names the first frame goes before it: once the sound is started, a burst
     * may have left, the FLUSH would name the frame after it and ask to discard the burst.
     * Refused at once, and not only when the burst wins the race.
     */
    @Test public void whatGoesBeforeTheFirstFrameIsRefusedOnceTheSoundIsStarted() throws Exception {
        try (DatagramSocket data = listen(); DatagramSocket control = listen();
                AudioSender sender = sender()) {
            sender.open((InetSocketAddress) data.getLocalSocketAddress(),
                    (InetSocketAddress) control.getLocalSocketAddress());
            sender.refuseOnceStarted("A FLUSH at the start");
            assertEquals("seq=6037;rtptime=240000390", sender.nextFrameInfo());
            sender.start(1);
            IllegalStateException refused = assertThrows(IllegalStateException.class,
                    () -> sender.refuseOnceStarted("A FLUSH at the start"));
            assertEquals("A FLUSH at the start goes before the first frame",
                    refused.getMessage());
        }
    }

    /** The same for a stream whose frames a caller hands over one by one. */
    @Test public void whatGoesBeforeTheFirstFrameIsRefusedOnceAFrameWasSent() throws Exception {
        try (DatagramSocket data = listen(); DatagramSocket control = listen();
                AudioSender sender = sender()) {
            sender.open((InetSocketAddress) data.getLocalSocketAddress(),
                    (InetSocketAddress) control.getLocalSocketAddress());
            sender.sendFrame(6_037, 240_000_390L, new byte[] {1}, true);
            assertThrows(IllegalStateException.class,
                    () -> sender.refuseOnceStarted("A FLUSH at the start"));
        }
    }

    private AudioSender sender() throws Exception {
        return new AudioSender(local, new FakeClock(3_000_000_000L, 0), 44_100, 6_037,
                240_000_390L, 0, AudioLoss.NONE, true, 16, 125, ArrivalDelay.NONE);
    }

    private DatagramSocket listen() throws Exception {
        return new DatagramSocket(new InetSocketAddress(local, 0));
    }
}
