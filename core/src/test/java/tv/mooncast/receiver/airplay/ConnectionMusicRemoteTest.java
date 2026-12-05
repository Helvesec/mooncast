package tv.mooncast.receiver.airplay;

import static org.junit.Assert.*;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.net.HttpRequest;
import tv.mooncast.receiver.net.HttpRequestReader;

public final class ConnectionMusicRemoteTest {
    @Rule public final Timeout limit = Timeout.seconds(10);

    @Test public void aCloseDuringDiscoveryReleasesItsLateHandleAndCannotReopen() throws Exception {
        AtomicInteger lookups = new AtomicInteger();
        AtomicInteger closed = new AtomicInteger();
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ReceiverConfig config = ReceiverConfig.builder("fixture", ReceiverIdentity.generate())
                .dacpDiscovery((id, answer) -> {
                    lookups.incrementAndGet();
                    entered.countDown();
                    try { assertTrue(release.await(3, TimeUnit.SECONDS)); }
                    catch (InterruptedException stop) { Thread.currentThread().interrupt(); }
                    return closed::incrementAndGet;
                }).build();
        ConnectionMusicRemote owner = new ConnectionMusicRemote(config);
        HttpRequest headers = headers();
        Thread accepting = new Thread(() -> owner.accept(headers, TestReceiver.LOOPBACK));
        accepting.start();
        assertTrue(entered.await(3, TimeUnit.SECONDS));
        owner.close();
        assertNull(owner.take(TestReceiver.LOOPBACK));
        release.countDown();
        accepting.join(3000);
        assertFalse(accepting.isAlive());
        assertEquals(1, closed.get());
        owner.accept(headers, TestReceiver.LOOPBACK);
        assertEquals(1, lookups.get());
    }

    @Test public void transferKeepsExactlyOneOwner() throws Exception {
        AtomicInteger closed = new AtomicInteger();
        ReceiverConfig config = ReceiverConfig.builder("fixture", ReceiverIdentity.generate())
                .dacpDiscovery((id, answer) -> closed::incrementAndGet).build();
        ConnectionMusicRemote owner = new ConnectionMusicRemote(config);
        owner.accept(headers(), TestReceiver.LOOPBACK);
        DacpRemote session = owner.take(TestReceiver.LOOPBACK);
        owner.close();
        assertEquals(0, closed.get());
        session.close();
        assertEquals(1, closed.get());
    }

    private static HttpRequest headers() throws Exception {
        return new HttpRequestReader(new ByteArrayInputStream(("OPTIONS * RTSP/1.0\r\n"
                + "DACP-ID: 1234\r\nActive-Remote: 7654321\r\n\r\n")
                .getBytes(StandardCharsets.US_ASCII)), 0).read();
    }
}
