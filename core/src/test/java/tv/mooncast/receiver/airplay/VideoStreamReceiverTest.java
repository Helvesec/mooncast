package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.Closeable;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ProtocolException;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.channels.ServerSocketChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.net.PeerGate;
import tv.mooncast.receiver.net.PeerRule;

public final class VideoStreamReceiverTest {
    @Rule public final Timeout limit = Timeout.seconds(20);

    private Rig rig;

    @After public void stop() throws IOException {
        if (rig != null) rig.close();
    }

    @Test public void packetsAreHandedOverByTypeInOrder() throws Exception {
        rig = new Rig(null);
        rig.send(1, 0, new byte[] {1, 100});
        rig.send(0, (7L << 32) | 0x80000000L, new byte[] {10, 11, 12});
        rig.send(2, 0, new byte[0]);
        rig.send(5, 0, new byte[] {9, 9});
        rig.send(0, 8L << 32, new byte[] {20});
        rig.sender.close();

        assertTrue(rig.ended.await(5, TimeUnit.SECONDS));
        assertEquals(List.of("configuration [1, 100]", "frame [10, 11, 12] at 7500000000",
                "frame [20] at 8000000000", "ended null"), rig.events());
        assertEquals("every packet counts as a sign of life", 5, rig.activity.get());
    }

    @Test public void framesAreDecryptedAsOneStreamAndConfigurationsAreLeftAlone() throws Exception {
        byte[] key = new byte[16];
        byte[] vector = new byte[16];
        key[0] = 7;
        vector[15] = 3;
        Cipher receiving = Cipher.getInstance("AES/CTR/NoPadding");
        receiving.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(vector));
        Cipher sending = Cipher.getInstance("AES/CTR/NoPadding");
        sending.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(vector));
        rig = new Rig(receiving);

        rig.send(1, 0, new byte[] {1, 2, 3});
        rig.send(0, 0, sending.update(new byte[] {10, 11, 12, 13, 14}));
        rig.send(1, 0, new byte[] {4});
        rig.send(0, 0, sending.update(new byte[] {20, 21, 22}));
        rig.sender.close();

        assertTrue(rig.ended.await(5, TimeUnit.SECONDS));
        assertEquals(List.of("configuration [1, 2, 3]", "frame [10, 11, 12, 13, 14] at 0",
                "configuration [4]", "frame [20, 21, 22] at 0", "ended null"), rig.events());
    }

    @Test public void aPacketOfAnImpossibleSizeBreaksTheStream() throws Exception {
        rig = new Rig(null);
        byte[] header = new byte[VideoStreamReceiver.HEADER_BYTES];
        header[3] = 0x7f;
        rig.out.write(header);
        rig.out.flush();

        assertTrue(rig.ended.await(5, TimeUnit.SECONDS));
        assertEquals(1, rig.events().size());
        assertTrue(rig.events().get(0), rig.events().get(0).startsWith("ended "
                + ProtocolException.class.getName()));
    }

    @Test public void closingBeforeTheSenderConnectsEndsTheStreamQuietly() throws Exception {
        rig = new Rig(null, false);
        rig.receiver.close();

        assertTrue(rig.ended.await(5, TimeUnit.SECONDS));
        assertEquals(List.of("ended null"), rig.events());
    }

    @Test public void closeInterruptsAFrameThatWaitsForTheDecoder() throws Exception {
        rig = new Rig(null);
        CountDownLatch inside = new CountDownLatch(1);
        rig.blockFrames = inside;
        rig.send(0, 0, new byte[] {1});
        assertTrue(inside.await(5, TimeUnit.SECONDS));

        rig.receiver.close();

        assertTrue(rig.ended.await(5, TimeUnit.SECONDS));
        assertEquals(List.of("interrupted", "ended null"), rig.events());
    }

    @Test public void theEndOfAStreamClosedWhileItFlowsIsToldWithoutAPendingInterrupt()
            throws Exception {
        rig = new Rig(null);
        rig.send(0, 0, new byte[] {1});
        rig.send(0, 0, new byte[] {2});
        assertTrue(rig.awaitEvents(2));

        rig.receiver.close();

        assertTrue(rig.ended.await(5, TimeUnit.SECONDS));
        assertEquals(List.of("frame [1] at 0", "frame [2] at 0", "ended null"), rig.events());
    }

    /**
     * The port of the screen stream is open on every interface until the sender connects
     * to it. Whoever came first from another address was closed without a word; now a
     * connection that is not of the local network is refused before the address of the
     * sender is even looked at, with its line in the log, and the stream is still the
     * sender's when it comes.
     */
    @Test public void aForeignConnectionIsClosedAndTheStreamStaysForTheSender() throws Exception {
        AtomicBoolean foreign = new AtomicBoolean(true);
        List<String> log = new java.util.concurrent.CopyOnWriteArrayList<>();
        rig = new Rig(null, new PeerGate(peer -> !foreign.get(), log::add));
        for (int i = 0; i < 3; i++) {
            try (Socket stranger = rig.connect()) {
                stranger.setSoTimeout(5_000);
                byte[] header = new byte[VideoStreamReceiver.HEADER_BYTES];
                header[0] = 1;
                try {
                    stranger.getOutputStream().write(header);
                    stranger.getOutputStream().write(9);
                } catch (IOException alreadyClosed) {
                    // The receiver closed before the frame left.
                }
                try {
                    assertEquals("connection " + i, -1, stranger.getInputStream().read());
                } catch (IOException reset) {
                    // Closed on a frame nobody read.
                }
            }
        }
        assertEquals(List.of("Connection refused at the screen stream port: "
                + "not a device of the local network"), log);
        assertEquals(List.of(), rig.events());

        foreign.set(false);
        try (Socket sender = rig.connect()) {
            rig.send(sender.getOutputStream(), 0, 8L << 32, new byte[] {20});
            assertTrue(rig.awaitEvents(1));
        }
        assertTrue(rig.ended.await(5, TimeUnit.SECONDS));
        assertEquals(List.of("frame [20] at 8000000000", "ended null"), rig.events());
        assertEquals(1, log.size());
    }

    /** A screen stream receiver on loopback with a sender connected to it. */
    private static final class Rig implements Closeable, VideoStreamReceiver.Listener {
        private final List<String> events = new ArrayList<>();
        final AtomicInteger activity = new AtomicInteger();
        final CountDownLatch ended = new CountDownLatch(1);
        final VideoStreamReceiver receiver;
        final Socket sender;
        final OutputStream out;
        private final int port;
        volatile Runnable onFrame = () -> { };
        /** When set, a frame counts this latch down and then waits until interrupted. */
        volatile CountDownLatch blockFrames;

        Rig(Cipher cipher) throws IOException {
            this(cipher, true);
        }

        Rig(Cipher cipher, boolean connect) throws IOException {
            this(cipher, connect, new PeerGate(PeerRule.ANYONE, line -> { }));
        }

        /** A receiver no sender is connected to yet, behind {@code gate}. */
        Rig(Cipher cipher, PeerGate gate) throws IOException {
            this(cipher, false, gate);
        }

        private Rig(Cipher cipher, boolean connect, PeerGate gate) throws IOException {
            InetAddress loopback = InetAddress.getLoopbackAddress();
            // The socket of a channel, as a session listens for its screen stream.
            ServerSocketChannel channel = ServerSocketChannel.open();
            channel.bind(new InetSocketAddress(loopback, 0), 1);
            ServerSocket listener = channel.socket();
            port = listener.getLocalPort();
            receiver = new VideoStreamReceiver(listener, gate, loopback, cipher, this,
                    activity::incrementAndGet, TestThreads.printing());
            receiver.start();
            sender = connect ? connect() : null;
            out = connect ? sender.getOutputStream() : null;
        }

        Socket connect() throws IOException {
            return new Socket(InetAddress.getLoopbackAddress(), port);
        }

        void send(int type, long ntpStamp, byte[] payload) throws IOException {
            send(out, type, ntpStamp, payload);
        }

        void send(OutputStream out, int type, long ntpStamp, byte[] payload) throws IOException {
            byte[] header = new byte[VideoStreamReceiver.HEADER_BYTES];
            header[0] = (byte) payload.length;
            header[1] = (byte) (payload.length >> 8);
            header[4] = (byte) type;
            for (int i = 0; i < 8; i++) header[8 + i] = (byte) (ntpStamp >>> (8 * i));
            out.write(header);
            out.write(payload);
            out.flush();
        }

        synchronized List<String> events() { return new ArrayList<>(events); }

        private synchronized void record(String event) {
            events.add(event);
            notifyAll();
        }

        synchronized boolean awaitEvents(int count) throws InterruptedException {
            long deadline = System.nanoTime() + 5_000_000_000L;
            while (events.size() < count) {
                long leftMs = (deadline - System.nanoTime()) / 1_000_000L;
                if (leftMs <= 0) return false;
                wait(leftMs);
            }
            return true;
        }

        @Override public void onVideoConfiguration(byte[] record) {
            record("configuration " + java.util.Arrays.toString(record));
        }

        @Override public void onVideoPayload(byte[] accessUnit, long senderTimeNs,
                long arrivalNanoTime) throws InterruptedException {
            CountDownLatch block = blockFrames;
            if (block != null) {
                block.countDown();
                try {
                    new CountDownLatch(1).await();
                } catch (InterruptedException released) {
                    record("interrupted");
                    throw released;
                }
            }
            onFrame.run();
            record("frame " + java.util.Arrays.toString(accessUnit) + " at " + senderTimeNs);
        }

        @Override public void onVideoEnded(IOException failure) {
            // The owner tells the decoder from here that the stream is closed, and a decoder
            // may wait for its own thread there: a pending interrupt would break that wait.
            record("ended " + failure
                    + (Thread.currentThread().isInterrupted() ? " with an interrupt pending" : ""));
            ended.countDown();
        }

        @Override public void close() throws IOException {
            receiver.close();
            if (sender != null) sender.close();
        }
    }
    @Test public void closeWaitsForTheFrameBeingHandedOver() throws Exception {
        rig = new Rig(null);
        CountDownLatch inside = new CountDownLatch(1);
        AtomicBoolean handedOver = new AtomicBoolean();
        rig.onFrame = () -> {
            inside.countDown();
            // A decoder that takes its time with a frame and does not listen to interrupts.
            long until = System.nanoTime() + 200_000_000L;
            while (System.nanoTime() < until) Thread.onSpinWait();
            handedOver.set(true);
        };
        rig.send(0, 0, new byte[] {1});
        assertTrue(inside.await(5, TimeUnit.SECONDS));

        rig.receiver.close();

        assertTrue("close returned while a frame was still being handed over: the owner would "
                + "tell the decoder the stream is closed and a frame would follow", handedOver.get());
        assertTrue(rig.ended.await(5, TimeUnit.SECONDS));
    }

}
