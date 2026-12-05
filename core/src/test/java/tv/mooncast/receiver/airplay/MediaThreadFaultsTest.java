package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.protocol.BplistCodec;

/**
 * A fault nobody expected on a thread that serves a sender of photos: what the thread
 * served ends, the log names the thread, and the next sender is served.
 */
public final class MediaThreadFaultsTest {
    private static final byte[] NOTHING = new byte[0];
    private static final String PLIST = "Content-Type: application/x-apple-binary-plist\r\n";
    private static final String PHOTO = "PUT /photo HTTP/1.1\r\nX-Apple-Session-ID: ";

    @Rule public final Timeout limit = Timeout.seconds(60);

    private TestReceiver receiver;

    @Before public void start() throws IOException {
        receiver = new TestReceiver();
        AtomicBoolean once = new AtomicBoolean(true);
        receiver.sinkHook = told -> {
            if (told.equals("photo") && once.getAndSet(false)) {
                throw new IllegalStateException("a fault of the trial");
            }
        };
    }

    @After public void stop() {
        receiver.close();
    }

    private boolean logged(String line) throws InterruptedException {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (System.nanoTime() < deadline) {
            if (receiver.log.contains(line)) return true;
            Thread.sleep(5);
        }
        return false;
    }

    private static boolean closedByTheReceiver(Socket socket) throws IOException {
        socket.setSoTimeout(5_000);
        try {
            return socket.getInputStream().read() < 0;
        } catch (SocketTimeoutException open) {
            return false;
        } catch (IOException reset) {
            return true;
        }
    }

    @Test public void aFaultWhileAPhotoIsShownClosesTheConnectionThatSentIt() throws Exception {
        try (Socket sender = receiver.connect(5_000)) {
            TestReceiver.send(sender, PHOTO + "s\r\n", new byte[] {1, 2, 3});

            assertTrue("the sender sees its connection close", closedByTheReceiver(sender));
            assertTrue(receiver.log.toString(), logged("Thread airplay-control failed: what it "
                    + "served is closed: java.lang.IllegalStateException: a fault of the trial"));
        }
        try (Socket next = receiver.connect(5_000)) {
            assertEquals(200, TestReceiver.exchange(next, PHOTO + "t\r\n", new byte[] {4, 5}));
            assertEquals("photo", receiver.calls.get(receiver.calls.size() - 1));
        }
    }

    @Test public void aFaultOnTheThreadOfASlideShowEndsTheShow() throws Exception {
        byte[] started = BplistCodec.write(java.util.Map.of("state", "playing",
                "settings", java.util.Map.of("slideDuration", 0L)));
        byte[] slide = BplistCodec.write(java.util.Map.of("data", new byte[] {1, 2, 3},
                "info", java.util.Map.of("key", "photo-1")));
        try (Socket channel = receiver.connect(5_000); Socket sender = receiver.connect(5_000)) {
            TestReceiver.send(channel, "POST /reverse HTTP/1.1\r\nUpgrade: PTTH/1.0\r\n"
                    + "Connection: Upgrade\r\nX-Apple-Purpose: slideshow\r\n"
                    + "X-Apple-Session-ID: s\r\n", NOTHING);
            assertEquals(101, TestReceiver.answer(channel));
            assertEquals(200, TestReceiver.exchange(sender,
                    "PUT /slideshows/1 HTTP/1.1\r\nX-Apple-Session-ID: s\r\n" + PLIST, started));
            assertEquals("GET /slideshows/1/assets/1 HTTP/1.1", asked(channel));
            TestReceiver.send(channel, "HTTP/1.1 200 OK\r\n" + PLIST, slide);

            assertTrue(receiver.log.toString(), logged("Thread airplay-slideshow failed: what "
                    + "it served is closed: java.lang.IllegalStateException: "
                    + "a fault of the trial"));
            // The show ended as one whose sender has no more photos: the screen is free.
            assertEquals(List.of("photo", "photo cleared"), receiver.calls);
            assertEquals("the sender that started it is still served", 200,
                    TestReceiver.exchange(sender, PHOTO + "s\r\n", new byte[] {4, 5}));
            assertEquals(List.of("photo", "photo cleared", "photo"), receiver.calls);
        }
    }

    /**
     * The first line of the next thing the receiver asks for on a channel. The events it
     * reports meanwhile are answered as a sender answers them, and passed over.
     */
    private static String asked(Socket channel) throws IOException {
        InputStream in = channel.getInputStream();
        while (true) {
            StringBuilder head = new StringBuilder();
            while (!head.toString().endsWith("\r\n\r\n")) {
                int next = in.read();
                if (next < 0) throw new IOException("The receiver closed the channel");
                head.append((char) next);
            }
            int length = 0;
            for (String line : head.toString().split("\r\n")) {
                if (line.toLowerCase(Locale.ROOT).startsWith("content-length:")) {
                    length = Integer.parseInt(line.substring(15).trim());
                }
            }
            for (int i = 0; i < length; i++) in.read();
            String first = head.substring(0, head.indexOf("\r\n"));
            if (!first.startsWith("POST /event ")) return first;
            TestReceiver.send(channel, "HTTP/1.1 200 OK\r\n", NOTHING);
        }
    }
}
