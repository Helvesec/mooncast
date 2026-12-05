package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;

/**
 * A request whose body is larger than any the receiver takes, 32 MiB, had its connection
 * closed without a word. It is now answered 413 on its head alone, in the protocol it was
 * asked in, and then closed: the body is not read.
 */
public final class OversizedBodyTest {
    private static final int LARGEST = 32 * 1024 * 1024;
    private static final byte[] NOTHING = new byte[0];

    @Rule public final Timeout limit = Timeout.seconds(60);

    private TestReceiver receiver;

    @Before public void start() throws IOException {
        receiver = new TestReceiver();
    }

    @After public void stop() {
        receiver.close();
    }

    /** The lines of the head of one answer. */
    private static List<String> answer(Socket socket) throws IOException {
        InputStream in = socket.getInputStream();
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        while (true) {
            int next = in.read();
            if (next < 0) throw new IOException("The receiver closed the connection: " + lines);
            if (next != '\n') {
                line.append((char) next);
                continue;
            }
            if (line.toString().trim().isEmpty()) return lines;
            lines.add(line.toString().trim());
            line.setLength(0);
        }
    }

    private static void write(Socket socket, String head) throws IOException {
        socket.getOutputStream().write(head.getBytes(StandardCharsets.ISO_8859_1));
        socket.getOutputStream().flush();
    }

    @Test public void aPhotoOneByteTooLargeIsAnswered413OnItsHeadAlone() throws Exception {
        try (Socket sender = receiver.connect(10_000)) {
            long asked = System.nanoTime();
            // The head and not one byte of the body: the answer does not wait for it.
            write(sender, "PUT /photo HTTP/1.1\r\nX-Apple-Session-ID: s\r\nContent-Length: "
                    + (LARGEST + 1) + "\r\n\r\n");

            List<String> answer = answer(sender);
            long answeredMs = (System.nanoTime() - asked) / 1_000_000L;

            assertEquals("HTTP/1.1 413 Request Entity Too Large", answer.get(0));
            assertTrue(answer.toString(), answer.contains("Connection: close"));
            assertTrue(answer.toString(), answer.contains("Content-Length: 0"));
            assertTrue("answered after " + answeredMs + " ms", answeredMs < 5_000);
            assertEquals("then the receiver closes", -1, sender.getInputStream().read());
            assertEquals("nothing was shown", List.of(), receiver.calls);
            assertEquals("and no room was taken for it", 0,
                    receiver.receiver.bodies().takenBytes());
            assertTrue(receiver.log.toString(), receiver.log.contains("Control request -> 413:"
                    + " a body of 33554433 bytes, 33554432 at the most"));
        }
        // One byte less is a photo, as it was.
        try (Socket sender = receiver.connect(20_000)) {
            assertEquals(200, TestReceiver.exchange(sender,
                    "PUT /photo HTTP/1.1\r\nX-Apple-Session-ID: s\r\n", new byte[LARGEST]));
            assertEquals(List.of("photo"), receiver.calls);
        }
    }

    @Test public void theAnswerIsInTheProtocolOfTheRequestWhateverItAsksAndHoweverLarge()
            throws Exception {
        String[] requests = {"SET_PARAMETER rtsp://192.0.2.1/1 RTSP/1.0", "POST /play HTTP/1.1",
            "SETUP rtsp://192.0.2.1/1 RTSP/1.0", "POST /action HTTP/1.1", "GET /info RTSP/1.0",
            "POST /pair-setup HTTP/1.1", "BOGUS /nowhere HTTP/1.1"};
        String[] lengths = {"33554433", "2147483647", "2147483648", "99999999999999999999999"};
        int cseq = 40;
        for (String request : requests) {
            String length = lengths[cseq % lengths.length];
            try (Socket sender = receiver.connect(10_000)) {
                write(sender, request + "\r\nCSeq: " + ++cseq + "\r\nContent-Length: " + length
                        + "\r\n\r\n");

                List<String> answer = answer(sender);

                String version = request.substring(request.lastIndexOf(' ') + 1);
                assertEquals(request, version + " 413 Request Entity Too Large", answer.get(0));
                assertTrue(request + answer, answer.contains("CSeq: " + cseq));
            }
        }
        assertEquals(List.of(), receiver.calls);
        try (Socket next = receiver.connect(10_000)) {
            assertEquals(200, TestReceiver.exchange(next, "GET /info RTSP/1.0\r\nCSeq: 1\r\n",
                    NOTHING));
        }
    }

    /**
     * The receiver closes over the part of the body it did not read, which resets the
     * connection: the answer was sent before, and a sender that looks for it only later
     * still finds it.
     */
    @Test public void aSenderThatLooksForTheAnswerLongAfterTheReceiverClosedFindsIt()
            throws Exception {
        try (Socket sender = receiver.connect(20_000)) {
            assertLateAnswer(sender, sender.getOutputStream());
        }
    }

    @Test public void aWriteFailureDoesNotReplaceReadingTheLate413() throws Exception {
        try (Socket sender = receiver.connect(20_000)) {
            assertLateAnswer(sender, new FilterOutputStream(sender.getOutputStream()) {
                @Override public void write(byte[] bytes) throws IOException {
                    out.write(bytes);
                    throw new SocketException("The receiver stopped taking the body");
                }
            });
        }
    }

    private static void assertLateAnswer(Socket sender, OutputStream output) throws Exception {
        // The head and the start of the body at once, then nothing read for a while.
        byte[] head = ("PUT /photo HTTP/1.1\r\nX-Apple-Session-ID: s\r\nContent-Length: "
                + (LARGEST + 1) + "\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1);
        byte[] start = new byte[head.length + 256 * 1024];
        System.arraycopy(head, 0, start, 0, head.length);
        try {
            output.write(start);
            output.flush();
        } catch (SocketException closed) {
            // Closing the unread body can interrupt its write; the 413 must still be read.
        }
        Thread.sleep(500);
        assertEquals("HTTP/1.1 413 Request Entity Too Large", answer(sender).get(0));
    }

    /** A sender does not wait for an answer before it sends its body. */
    @Test public void aSenderStillWritingItsBodyReadsTheAnswer() throws Exception {
        try (Socket sender = receiver.connect(20_000)) {
            write(sender, "PUT /photo HTTP/1.1\r\nX-Apple-Session-ID: s\r\nContent-Length: "
                    + (LARGEST + 1) + "\r\n\r\n");
            long[] written = new long[1];
            Thread body = new Thread(() -> {
                byte[] piece = new byte[64 * 1024];
                try {
                    OutputStream out = sender.getOutputStream();
                    while (written[0] <= LARGEST) {
                        out.write(piece);
                        written[0] += piece.length;
                    }
                } catch (IOException cut) {
                    // The receiver stopped taking it.
                }
            }, "test-body");
            body.start();

            assertEquals("HTTP/1.1 413 Request Entity Too Large", answer(sender).get(0));

            body.join(20_000);
            assertEquals(List.of(), receiver.calls);
            assertEquals(0, receiver.receiver.bodies().takenBytes());
        }
    }
}
