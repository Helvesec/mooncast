package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.net.Socket;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;

/** The thread that accepts the control connections serves the whole receiver. */
public final class AcceptingThreadTest {
    private static final byte[] NOTHING = new byte[0];

    @Rule public final Timeout limit = Timeout.seconds(60);

    /**
     * A fault between the accept and the thread of the connection, here at the gate, ended
     * the accepting thread: the receiver went on being announced and served nobody.
     */
    @Test public void aFaultWhileAConnectionIsAdmittedCostsThatConnectionAndNoOther()
            throws Exception {
        AtomicInteger faults = new AtomicInteger(3);
        try (TestReceiver receiver = new TestReceiver(config -> config.peerRule(peer -> {
            if (faults.getAndDecrement() > 0) {
                throw new IllegalStateException("a fault of the trial");
            }
            return true;
        }))) {
            for (int failed = 0; failed < 3; failed++) {
                try (Socket unlucky = receiver.connect(5_000)) {
                    assertEquals("closed, not left open with nobody to read it", -1,
                            unlucky.getInputStream().read());
                }
            }
            long asked = System.nanoTime();
            try (Socket next = receiver.connect(5_000)) {
                assertEquals(200, TestReceiver.exchange(next,
                        "GET /info RTSP/1.0\r\nCSeq: 1\r\n", NOTHING));
            }
            long servedMs = (System.nanoTime() - asked) / 1_000_000L;

            // 100 and 200 ms were waited before the second and the third; 400 ms before this.
            assertTrue("served after " + servedMs + " ms: the thread rested", servedMs >= 300);
            long lines = receiver.log.stream().filter(line -> line.equals("Thread airplay-accept "
                    + "failed: it goes on after a pause: java.lang.IllegalStateException: "
                    + "a fault of the trial")).count();
            assertEquals("a line for the first and the second, none for the third", 2, lines);
        }
    }
}
