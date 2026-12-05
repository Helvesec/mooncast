package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.net.BodyBudget;

/** The room of a handled body is reusable before any part of its answer can leave. */
public final class ControlBodyBudgetTest {
    private static final int LARGE = 32 * 1024 * 1024;
    private static final String PHOTO = "PUT /photo HTTP/1.1\r\nX-Apple-Session-ID: s\r\n";

    @Rule public final Timeout limit = Timeout.seconds(30);

    @Test public void aPhotoGivesItsRoomBackBeforeItsAnswerCanLeave() throws Exception {
        answerWithRoomReturned(PHOTO, 200, false);
    }

    @Test public void aRefusedBodyGivesItsRoomBackBeforeItsAnswerCanLeave() throws Exception {
        answerWithRoomReturned("POST /pair-setup HTTP/1.1\r\n", 400, false);
    }

    @Test public void anUnhandledBodyGivesItsRoomBackBeforeItsAnswerCanLeave() throws Exception {
        answerWithRoomReturned("BOGUS /nowhere RTSP/1.0\r\n", 501, false);
    }

    @Test public void aFailedAnswerDoesNotKeepOrReturnTheRoomTwice() throws Exception {
        answerWithRoomReturned(PHOTO, 200, true);
    }

    private static void answerWithRoomReturned(String head, int status, boolean broken)
            throws Exception {
        try (TestReceiver receiver = new TestReceiver();
                AnswerGate socket = new AnswerGate(head, LARGE, LARGE, broken)) {
            AtomicLong handling = new AtomicLong(-1);
            receiver.sinkHook = told -> {
                if (told.equals("photo")) handling.set(receiver.receiver.bodies().takenBytes());
            };
            new ControlConnection(receiver.receiver, socket).start();
            assertTrue("the response reaches the writer", socket.writing.await(10, TimeUnit.SECONDS));
            assertTrue(socket.answer, socket.answer.startsWith(
                    (head.contains("RTSP/1.0") ? "RTSP/1.0 " : "HTTP/1.1 ") + status + " "));
            if (head.equals(PHOTO)) {
                assertEquals("the body keeps its room while it is handled", LARGE, handling.get());
            }
            // The writer cannot return yet: a release after write or flush cannot pass.
            assertEquals("the answer can leave only after its body gives back its room", 0,
                    receiver.receiver.bodies().takenBytes());
            BodyBudget.Room next = receiver.receiver.bodies().take(LARGE, LARGE, null);
            assertNotNull("the next body can reserve its room", next);
            try {
                socket.gate.countDown();
                assertTrue("the connection ends", socket.ended.await(10, TimeUnit.SECONDS));
                assertEquals("closing returns no room belonging to the next body", LARGE,
                        receiver.receiver.bodies().takenBytes());
            } finally {
                if (next != null) next.giveBack();
            }
            assertEquals(0, receiver.receiver.bodies().takenBytes());
        }
    }

    @Test public void aBodyCutShortReturnsItsRoomWithoutAnAnswer() throws Exception {
        try (TestReceiver receiver = new TestReceiver();
                AnswerGate socket = new AnswerGate(PHOTO, LARGE,
                        BodyBudget.UNCOUNTED_BYTES + 1, false)) {
            new ControlConnection(receiver.receiver, socket).start();
            assertTrue("the truncated connection ends", socket.ended.await(10, TimeUnit.SECONDS));
            assertEquals("no answer to a partial body", 1, socket.writing.getCount());
            assertEquals("the partial body gives back its room", 0,
                    receiver.receiver.bodies().takenBytes());
        }
    }

    @Test public void aHandlerFailureReturnsItsRoomWithoutAnAnswer() throws Exception {
        try (TestReceiver receiver = new TestReceiver();
                AnswerGate socket = new AnswerGate(PHOTO, LARGE, LARGE, false)) {
            AtomicLong handling = new AtomicLong(-1);
            receiver.sinkHook = told -> {
                if (told.equals("photo")) {
                    handling.set(receiver.receiver.bodies().takenBytes());
                    throw new IllegalStateException("photo sink failed");
                }
            };
            new ControlConnection(receiver.receiver, socket).start();
            assertTrue("the failed connection ends", socket.ended.await(10, TimeUnit.SECONDS));
            assertEquals(LARGE, handling.get());
            assertEquals("no answer after the handler fails", 1, socket.writing.getCount());
            assertEquals("ending the connection gives back the room", 0,
                    receiver.receiver.bodies().takenBytes());
        }
    }

    /** A complete or truncated request, with the response held at its first write. */
    private static final class AnswerGate extends Socket {
        final CountDownLatch writing = new CountDownLatch(1);
        final CountDownLatch gate = new CountDownLatch(1);
        final CountDownLatch ended = new CountDownLatch(1);
        private final InputStream request;
        private final boolean broken;
        private String answer;

        AnswerGate(String head, int announced, int sent, boolean broken) throws IOException {
            ByteArrayOutputStream wire = new ByteArrayOutputStream();
            wire.write((head + "Content-Length: " + announced + "\r\n\r\n")
                    .getBytes(StandardCharsets.ISO_8859_1));
            wire.write(new byte[sent]);
            request = new ByteArrayInputStream(wire.toByteArray());
            this.broken = broken;
        }

        @Override public InputStream getInputStream() { return request; }

        @Override public OutputStream getOutputStream() {
            return new OutputStream() {
                @Override public void write(int value) throws IOException {
                    write(new byte[] {(byte) value}, 0, 1);
                }

                @Override public void write(byte[] bytes, int from, int count) throws IOException {
                    answer = new String(bytes, from, count, StandardCharsets.ISO_8859_1);
                    writing.countDown();
                    try {
                        gate.await();
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new InterruptedIOException();
                    }
                    if (broken) throw new IOException("broken response stream");
                }
            };
        }

        @Override public void close() throws IOException {
            gate.countDown();
            ended.countDown();
            super.close();
        }

        @Override public InetAddress getInetAddress() { return TestReceiver.LOOPBACK; }
        @Override public void setTcpNoDelay(boolean on) { }
        @Override public void setKeepAlive(boolean on) { }
        @Override public void setSoTimeout(int timeout) { }
    }
}
