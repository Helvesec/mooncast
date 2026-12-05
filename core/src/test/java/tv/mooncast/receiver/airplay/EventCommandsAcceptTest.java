package tv.mooncast.receiver.airplay;

import static org.junit.Assert.*;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.net.PeerGate;
import tv.mooncast.receiver.net.PeerRule;

public final class EventCommandsAcceptTest {
    @Rule public final Timeout limit = Timeout.seconds(10);

    @Test public void aFailedFirstAcceptLeavesCommandsAvailableForTheControlPeer() throws Exception {
        EventCommandsTest.Journal journal = new EventCommandsTest.Journal();
        CountDownLatch served = new CountDownLatch(1);
        ReceiverLog log = new ReceiverLog() {
            @Override public void info(String line) {
            journal.info(line);
            if (line.contains("event=connected") || line.contains("event=connection_ignored")) {
                served.countDown();
            }
            }
            @Override public void warn(String line, Throwable failure) { journal.warn(line, failure); }
        };
        try (ServerSocket listener = new ServerSocket(0, 2, InetAddress.getLoopbackAddress()) {
            private boolean first = true;
            @Override public Socket accept() throws IOException {
                if (first) { first = false; throw new IOException("fixture"); }
                return super.accept();
            }
        }; EventCommands commands = new EventCommands(info(), log);
                EventChannel channel = new EventChannel(listener,
                        new PeerGate(PeerRule.ANYONE, line -> {}), TestThreads.printing(),
                        listener.getInetAddress(), commands)) {
            channel.start();
            try (EventCommandPeer peer = new EventCommandPeer(
                    new Socket(listener.getInetAddress(), channel.port()))) {
                assertTrue(served.await(2, TimeUnit.SECONDS));
                CompletableFuture<MusicCommand.Result> result = new CompletableFuture<>();
                assertTrue(commands.position(12_345, result::complete));
                assertFalse("accept retry must not close the target", result.isDone());
                assertEquals("updateInfo", peer.request().body().get("type"));
                peer.reply(200, null, new byte[0]);
                EventCommandsTest.assertPosition(peer.request(), 12.345);
                peer.reply(200, null, new byte[0]);
                assertEquals(MusicCommand.Result.ACKNOWLEDGED, result.get(2, TimeUnit.SECONDS));
                assertEquals(0, journal.count("connection_ignored"));
                assertEquals(1, journal.count("event=accept_failed"));
            }
        }
    }

    @Test public void repeatedAcceptFailuresAreReportedOnceWithoutTakingCommandOwnership()
            throws Exception {
        EventCommandsTest.Journal journal = new EventCommandsTest.Journal();
        AtomicInteger callbacks = new AtomicInteger();
        try (FailingListener listener = new FailingListener(3);
                EventCommands commands = new EventCommands(info(), journal);
                EventChannel channel = new EventChannel(listener,
                        new PeerGate(PeerRule.ANYONE, line -> {}), TestThreads.printing(),
                        listener.getInetAddress(), commands)) {
            channel.start();
            for (int attempt = 0; attempt < 3; attempt++) {
                assertTrue(listener.entered[attempt].await(2, TimeUnit.SECONDS));
                assertFalse(commands.position(12_345, ignored -> callbacks.incrementAndGet()));
                listener.releaseFailure[attempt].countDown();
            }
            // Entering the fourth accept proves all three failure handlers have returned.
            assertTrue(listener.entered[3].await(2, TimeUnit.SECONDS));
            assertFalse(commands.position(12_345, ignored -> callbacks.incrementAndGet()));
            assertEquals(0, callbacks.get());
            assertEquals(1, journal.count("event=accept_failed"));
            assertEquals("EventCommands event=accept_failed", journal.text().trim());
            channel.close();
            listener.awaitStopped();
            assertEquals(1, journal.count("event=accept_failed"));
            assertEquals(0, callbacks.get());
        }
    }

    @Test public void closingAListenerWaitingInAcceptDoesNotReportAnAcceptFailure()
            throws Exception {
        EventCommandsTest.Journal journal = new EventCommandsTest.Journal();
        try (FailingListener listener = new FailingListener(0);
                EventCommands commands = new EventCommands(info(), journal);
                EventChannel channel = new EventChannel(listener,
                        new PeerGate(PeerRule.ANYONE, line -> {}), TestThreads.printing(),
                        listener.getInetAddress(), commands)) {
            channel.start();
            assertTrue(listener.entered[0].await(2, TimeUnit.SECONDS));
            channel.close();
            // close() waits for accept to return, not necessarily for its catch to finish.
            listener.awaitStopped();
            assertEquals(0, journal.count("event=accept_failed"));
        }
    }

    @Test public void aStopBeforeAnyConnectionIsReportedAsStopped() throws Exception {
        EventCommandsTest.Journal journal = new EventCommandsTest.Journal();
        try (ServerSocket listener = new ServerSocket(0, 2, InetAddress.getLoopbackAddress());
                EventCommands commands = new EventCommands(info(), journal);
                EventChannel channel = new EventChannel(listener,
                        new PeerGate(PeerRule.ANYONE, line -> {}), TestThreads.printing(),
                        listener.getInetAddress(), commands)) {
            commands.close();
            channel.start();
            try (EventCommandPeer peer = new EventCommandPeer(
                    new Socket(listener.getInetAddress(), channel.port()))) {
                journal.await("event=connection_ignored reason=stopped", 1);
                peer.silent();
            }
        }
    }

    private static ReceiverInfo info() {
        return new ReceiverInfo(ReceiverConfig.builder("fixture", ReceiverIdentity.generate()).build());
    }

    private static final class FailingListener extends ServerSocket {
        final CountDownLatch[] entered;
        final CountDownLatch[] releaseFailure;
        private volatile Thread acceptThread;
        private int attempts;

        FailingListener(int failures) throws IOException {
            super(0, 2, InetAddress.getLoopbackAddress());
            entered = latches(failures + 1);
            releaseFailure = latches(failures);
        }

        @Override public Socket accept() throws IOException {
            acceptThread = Thread.currentThread();
            int attempt = attempts++;
            entered[attempt].countDown();
            if (attempt < releaseFailure.length) {
                try { releaseFailure[attempt].await(); }
                catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted fixture accept");
                }
                throw new IOException("untrusted-fixture-value");
            }
            return super.accept();
        }

        void awaitStopped() throws InterruptedException {
            Thread thread = acceptThread;
            assertNotNull(thread);
            thread.join(2_000);
            assertFalse("event channel did not leave its accept failure handler", thread.isAlive());
        }

        @Override public void close() throws IOException {
            for (CountDownLatch release : releaseFailure) release.countDown();
            super.close();
        }

        private static CountDownLatch[] latches(int count) {
            CountDownLatch[] latches = new CountDownLatch[count];
            for (int i = 0; i < count; i++) latches[i] = new CountDownLatch(1);
            return latches;
        }
    }
}
