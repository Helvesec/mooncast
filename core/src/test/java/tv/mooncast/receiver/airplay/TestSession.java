package tv.mooncast.receiver.airplay;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import tv.mooncast.receiver.protocol.BplistCodec;
import tv.mooncast.receiver.protocol.BplistException;

/**
 * A session a trial opens on a {@link TestReceiver} with plain sockets, as a sender that
 * encrypts nothing would: its control connection, the one socket its datagrams leave from
 * and come to, and the ports the receiver answered for its streams.
 */
final class TestSession implements Closeable {
    private static final String PLIST = "Content-Type: application/x-apple-binary-plist\r\n";

    final Socket control;
    /** The sender's end of the clock and of the control of the sound. */
    final DatagramSocket datagrams;
    final int eventPort;
    final int timingPort;
    final int videoPort;
    final int audioPort;
    final int audioControlPort;

    /**
     * Opens a session with a screen stream and a stream of sound that is not compressed.
     * With {@code clock} the session is told where to ask for the sender's clock, and asks.
     */
    TestSession(TestReceiver receiver, boolean clock) throws IOException {
        this(receiver, clock, 1L);
    }

    /**
     * The same with the sound in the form {@code compression} names, as a sender writes
     * it in {@code ct}. A form the receiver does not take leaves the two ports of the
     * sound at -1.
     */
    TestSession(TestReceiver receiver, boolean clock, long compression) throws IOException {
        control = receiver.connect(5_000);
        datagrams = new DatagramSocket(new InetSocketAddress(TestReceiver.LOOPBACK, 0));
        try {
            Map<String, Object> session = new LinkedHashMap<>();
            if (clock) session.put("timingPort", (long) datagrams.getLocalPort());
            Map<String, Object> ports = ask("SETUP rtsp://192.0.2.1/1 RTSP/1.0\r\nCSeq: 1\r\n",
                    session);
            eventPort = port(ports, "eventPort");
            timingPort = port(ports, "timingPort");
            Map<String, Object> screen = new LinkedHashMap<>();
            screen.put("type", 110L);
            Map<String, Object> sound = new LinkedHashMap<>();
            sound.put("type", 96L);
            sound.put("ct", compression);
            sound.put("controlPort", (long) datagrams.getLocalPort());
            Map<String, Object> streams = ask("SETUP rtsp://192.0.2.1/1 RTSP/1.0\r\nCSeq: 2\r\n",
                    Map.of("streams", List.of(screen, sound)));
            List<?> answered = (List<?>) streams.get("streams");
            videoPort = port((Map<?, ?>) answered.get(0), "dataPort");
            audioPort = port((Map<?, ?>) answered.get(1), "dataPort");
            audioControlPort = port((Map<?, ?>) answered.get(1), "controlPort");
        } catch (IOException | RuntimeException failure) {
            close();
            throw failure;
        }
    }

    private static int port(Map<?, ?> answer, String name) {
        Object port = answer.get(name);
        return port instanceof Number ? ((Number) port).intValue() : -1;
    }

    private Map<String, Object> ask(String head, Map<String, Object> body) throws IOException {
        try {
            TestReceiver.send(control, head + PLIST, BplistCodec.write(body));
        } catch (BplistException unwritable) {
            throw new IOException("The request is no list", unwritable);
        }
        InputStream in = control.getInputStream();
        StringBuilder answer = new StringBuilder();
        while (!answer.toString().endsWith("\r\n\r\n")) {
            int next = in.read();
            if (next < 0) throw new IOException("The receiver closed the connection");
            answer.append((char) next);
        }
        String[] lines = answer.toString().split("\r\n");
        if (!lines[0].contains(" 200 ")) throw new IOException("Answered " + lines[0]);
        int length = 0;
        for (String line : lines) {
            if (line.toLowerCase(Locale.ROOT).startsWith("content-length:")) {
                length = Integer.parseInt(line.substring(15).trim());
            }
        }
        byte[] list = new byte[length];
        for (int read = 0; read < length; read++) list[read] = (byte) in.read();
        try {
            return BplistCodec.readDictionary(list);
        } catch (BplistException unreadable) {
            throw new IOException("The answer is no list", unreadable);
        }
    }

    /** Sends one datagram from the sender's socket to {@code port} of the receiver. */
    void datagram(byte[] bytes, int port) throws IOException {
        datagrams.send(new DatagramPacket(bytes, bytes.length,
                new InetSocketAddress(TestReceiver.LOOPBACK, port)));
    }

    /** Tells the stream of sound that sample 0 is due at an instant of the sender's clock. */
    void synchronise() throws IOException {
        byte[] sync = new byte[20];
        sync[0] = (byte) 0x80;
        sync[1] = (byte) 0xd4;
        sync[11] = 1;
        datagram(sync, audioControlPort);
    }

    /** Sends frame {@code sequence} of the sound: four bytes of silence. */
    void soundFrame(int sequence) throws IOException {
        byte[] frame = new byte[12 + 4];
        frame[0] = (byte) 0x80;
        frame[1] = 0x60;
        frame[2] = (byte) (sequence >> 8);
        frame[3] = (byte) sequence;
        datagram(frame, audioPort);
    }

    /**
     * Answers the next request for the sender's clock, in the layout of the audio protocol;
     * false when none of that layout came within {@code timeoutMs}.
     */
    boolean answerClock(int timeoutMs) throws IOException {
        long deadline = System.nanoTime() + timeoutMs * 1_000_000L;
        byte[] buffer = new byte[128];
        while (System.nanoTime() < deadline) {
            DatagramPacket asked = new DatagramPacket(buffer, buffer.length);
            datagrams.setSoTimeout(50);
            try {
                datagrams.receive(asked);
            } catch (SocketTimeoutException none) {
                continue;
            }
            if (asked.getLength() != 32 || (buffer[1] & 0x7f) != 0x52) continue;
            byte[] answer = new byte[32];
            answer[0] = (byte) 0x80;
            answer[1] = (byte) 0xd3;
            System.arraycopy(buffer, 24, answer, 8, 8);
            datagrams.send(new DatagramPacket(answer, answer.length, asked.getSocketAddress()));
            return true;
        }
        return false;
    }

    /** True once the receiver closed the control connection; false if it still has not. */
    boolean closedByTheReceiver(int timeoutMs) throws IOException {
        control.setSoTimeout(timeoutMs);
        try {
            return control.getInputStream().read() < 0;
        } catch (SocketTimeoutException open) {
            return false;
        } catch (IOException reset) {
            return true;
        }
    }

    @Override public void close() {
        datagrams.close();
        try {
            control.close();
        } catch (IOException ignored) {
            // Closing is best effort.
        }
    }
}
