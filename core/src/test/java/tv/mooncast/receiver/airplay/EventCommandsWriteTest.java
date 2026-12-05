package tv.mooncast.receiver.airplay;

import static org.junit.Assert.*;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;

public final class EventCommandsWriteTest {
    @Rule public final Timeout limit = Timeout.seconds(10);

    @Test public void aNativeAckProvesWritingBeforeTheWriterReturnsFromFlush() throws Exception {
        assertEarlyAck(true);
    }

    @Test public void anEarlyUpdateAckReportsDelayFromTheStartOfWriting() throws Exception {
        assertEarlyAck(false);
    }

    private void assertEarlyAck(boolean positionStage) throws Exception {
        try (Rig rig = new Rig(positionStage ? 2 : 1)) {
            CompletableFuture<MusicCommand.Result> result = rig.position();
            rig.peer.request();
            if (positionStage) {
                rig.peer.reply();
                EventCommandsTest.assertPosition(rig.peer.request(), 12.345);
            }
            assertTrue(rig.socket.flushEntered.await(2, TimeUnit.SECONDS));
            // The complete request is on the wire; hold the writer before its state update.
            rig.peer.reply();
            if (positionStage) {
                assertEquals(MusicCommand.Result.ACKNOWLEDGED, result.get(2, TimeUnit.SECONDS));
                assertEquals(1, rig.log.count("target_ms=12345 sent=true status=200 result=ACKNOWLEDGED"));
            } else {
                rig.log.await("event=ack kind=updateInfo", 1);
            }
            assertFalse(rig.log.text().contains("delay_ms=-1"));
            assertEquals(1, rig.socket.releaseFlush.getCount());
        }
    }

    @Test public void silenceAfterACompletedPositionKeepsTheSocketAndReportsSent() throws Exception {
        try (Rig rig = new Rig(0)) {
            CompletableFuture<MusicCommand.Result> result = rig.position();
            rig.peer.request();
            rig.peer.reply();
            EventCommandsTest.assertPosition(rig.peer.request(), 12.345);
            rig.log.await("event=sent kind=position", 1);
            rig.deadlines.expire(2);
            assertEquals(MusicCommand.Result.TIMED_OUT, result.get(2, TimeUnit.SECONDS));
            assertEquals(1, rig.log.count("event_socket=kept"));
            assertEquals(1, rig.log.count("target_ms=12345 sent=true status=none result=TIMED_OUT"));
            assertFalse(rig.log.text().contains("delay_ms=-1"));
            assertFalse(rig.socket.isClosed());
            rig.peer.silent();
        }
    }

    private static final class Rig implements AutoCloseable {
        final EventCommandsTest.Journal log = new EventCommandsTest.Journal();
        final ManualEventDeadlines deadlines = new ManualEventDeadlines();
        final EventCommands commands;
        final EventCommandPeer peer;
        final HeldFlushSocket socket;
        final FutureTask<Void> reader;

        Rig(int heldFlush) throws Exception {
            try (ServerSocket listener = new ServerSocket(0, 2, InetAddress.getLoopbackAddress())) {
                peer = new EventCommandPeer(new Socket(listener.getInetAddress(), listener.getLocalPort()));
                socket = new HeldFlushSocket(listener.accept(), heldFlush);
            }
            ReceiverInfo info = new ReceiverInfo(ReceiverConfig.builder("fixture",
                    ReceiverIdentity.generate()).build());
            commands = new EventCommands(info, log, EventCommands.DEADLINE_MS, deadlines);
            reader = new FutureTask<>(() -> { commands.serve(socket); return null; });
            Thread thread = new Thread(reader, "event-write-test-reader");
            thread.setDaemon(true);
            thread.start();
            log.await("event=connected", 1);
        }

        CompletableFuture<MusicCommand.Result> position() {
            CompletableFuture<MusicCommand.Result> result = new CompletableFuture<>();
            assertTrue(commands.position(12_345, result::complete));
            return result;
        }

        @Override public void close() throws Exception {
            commands.close();
            socket.close();
            peer.close();
            reader.get(2, TimeUnit.SECONDS);
        }
    }

    private static final class HeldFlushSocket extends Socket {
        final CountDownLatch flushEntered = new CountDownLatch(1);
        final CountDownLatch releaseFlush = new CountDownLatch(1);
        private final Socket delegate;
        private final int heldFlush;

        HeldFlushSocket(Socket delegate, int heldFlush) {
            this.delegate = delegate;
            this.heldFlush = heldFlush;
        }

        @Override public InputStream getInputStream() throws IOException { return delegate.getInputStream(); }

        @Override public OutputStream getOutputStream() throws IOException {
            return new FilterOutputStream(delegate.getOutputStream()) {
                private int flushes;
                @Override public void write(byte[] bytes, int offset, int length) throws IOException {
                    out.write(bytes, offset, length);
                }
                @Override public void flush() throws IOException {
                    out.flush();
                    if (++flushes != heldFlush) return;
                    flushEntered.countDown();
                    try { releaseFlush.await(); }
                    catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new IOException("Interrupted fixture flush");
                    }
                }
            };
        }

        @Override public boolean isClosed() { return delegate.isClosed(); }
        @Override public void close() throws IOException {
            releaseFlush.countDown();
            delegate.close();
        }
    }
}
