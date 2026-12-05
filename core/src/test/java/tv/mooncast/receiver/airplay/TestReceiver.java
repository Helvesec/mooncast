package tv.mooncast.receiver.airplay;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.net.BindException;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.TreeSet;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import tv.mooncast.receiver.net.PeerRule;

/**
 * A receiver on the loopback for the tests of what a sender may send it: it mirrors, plays
 * and shows into sinks that keep nothing but the names of what they were asked.
 */
final class TestReceiver implements Closeable {
    static final InetAddress LOOPBACK = InetAddress.getLoopbackAddress();

    /** What the sinks were asked, in order. */
    final List<String> calls = new CopyOnWriteArrayList<>();
    /** The name of each photo shown, in order. */
    final List<String> photoKeys = new CopyOnWriteArrayList<>();
    /** Every line of the log, in order. */
    final List<String> log = new CopyOnWriteArrayList<>();
    final AirPlayReceiver receiver;
    volatile SessionInfo session;
    /**
     * Run with every line of the log once it is kept, on the thread that writes it, and
     * with the name of everything the sinks are told, on the thread that tells them: what
     * a hook throws is a fault of the host on that thread.
     */
    volatile Consumer<String> logHook = line -> { };
    volatile Consumer<String> sinkHook = told -> { };

    TestReceiver() throws IOException {
        this(30_000);
    }

    /** A receiver given no rule, as the application starts its own. */
    TestReceiver(long idleLimitMs) throws IOException {
        this(idleLimitMs, null);
    }

    /**
     * A receiver that serves the connections {@code rule} says, the loopback or not; with
     * null, it is given no rule and has the one of the builder.
     */
    TestReceiver(long idleLimitMs, PeerRule rule) throws IOException {
        this(config -> {
            config.idleLimitMs(idleLimitMs);
            if (rule != null) config.peerRule(rule);
        });
    }

    /** A receiver of a trial with what {@code settings} changes of it. */
    TestReceiver(Consumer<ReceiverConfig.Builder> settings) throws IOException {
        ReceiverConfig.Builder config = ReceiverConfig.builder("Test", ReceiverIdentity.generate())
                .bindAddress(LOOPBACK).controlPort(0).mediaPlayback(true)
                .idleLimitMs(30_000).log(new ReceiverLog() {
                    @Override public void info(String message) {
                        log.add(message);
                        logHook.accept(message);
                    }
                    @Override public void warn(String message, Throwable cause) {
                        log.add(message + ": " + cause);
                        logHook.accept(message);
                    }
                });
        settings.accept(config);
        receiver = new AirPlayReceiver(config.build(), new Mirror(), new Player());
        receiver.start();
    }

    /**
     * Five ports for a receiver whose sessions have fixed ports, as the application's
     * have: event, video, audio data, audio control, timing. They were free a moment ago,
     * and lie below the ports a system gives to a socket that asks for any.
     */
    static int[] freeSessionPorts() throws IOException {
        for (int attempt = 0; attempt < 100; attempt++) {
            int first = 20_000 + ThreadLocalRandom.current().nextInt(10_000 - 4);
            try (ServerSocket event = new ServerSocket(first, 1, LOOPBACK);
                    ServerSocket video = new ServerSocket(first + 1, 1, LOOPBACK);
                    DatagramSocket audioData = datagram(first + 2);
                    DatagramSocket audioControl = datagram(first + 3);
                    DatagramSocket timing = datagram(first + 4)) {
                return new int[] {first, first + 1, first + 2, first + 3, first + 4};
            } catch (BindException taken) {
                // Someone holds one of the five: another five are tried.
            }
        }
        throw new IOException("No five free ports in a row");
    }

    private static DatagramSocket datagram(int port) throws IOException {
        return new DatagramSocket(new InetSocketAddress(LOOPBACK, port));
    }

    /** Names of the live threads the receiver core started, the accepting one left out. */
    static TreeSet<String> servingThreads() {
        TreeSet<String> names = new TreeSet<>();
        for (Thread thread : Thread.getAllStackTraces().keySet()) {
            String name = thread.getName();
            if (thread.isAlive() && name.startsWith("airplay-") && !name.equals("airplay-accept")) {
                names.add(name);
            }
        }
        return names;
    }

    /** A connection of a sender, whose reads give up after {@code timeoutMs}. */
    Socket connect(int timeoutMs) throws IOException {
        Socket socket = new Socket(LOOPBACK, receiver.port());
        socket.setSoTimeout(timeoutMs);
        socket.setTcpNoDelay(true);
        return socket;
    }

    /**
     * Sends one request, {@code head} being its lines without the length of its body, and
     * returns the status it is answered with; the answer is read to its end.
     */
    static int exchange(Socket socket, String head, byte[] body) throws IOException {
        send(socket, head, body);
        return answer(socket);
    }

    static void send(Socket socket, String head, byte[] body) throws IOException {
        ByteArrayOutputStream request = new ByteArrayOutputStream();
        request.write((head + "Content-Length: " + body.length + "\r\n\r\n")
                .getBytes(StandardCharsets.ISO_8859_1));
        request.write(body);
        socket.getOutputStream().write(request.toByteArray());
        socket.getOutputStream().flush();
    }

    /** Reads one answer to its end and returns its status. */
    static int answer(Socket socket) throws IOException {
        InputStream in = socket.getInputStream();
        String status = line(in);
        int length = 0;
        for (String line = line(in); !line.isEmpty(); line = line(in)) {
            if (line.toLowerCase(java.util.Locale.ROOT).startsWith("content-length:")) {
                length = Integer.parseInt(line.substring(line.indexOf(':') + 1).trim());
            }
        }
        for (int read = 0; read < length; read++) {
            if (in.read() < 0) throw new IOException("The answer ends inside its body");
        }
        return Integer.parseInt(status.split(" ")[1]);
    }

    private static String line(InputStream in) throws IOException {
        StringBuilder line = new StringBuilder();
        while (true) {
            int next = in.read();
            if (next < 0) throw new IOException("The receiver closed the connection");
            if (next == '\n') return line.toString().trim();
            line.append((char) next);
        }
    }

    @Override public void close() {
        receiver.close();
    }

    private final class Mirror implements MediaSink {
        @Override public void onSessionOpened(SessionInfo session) {
            TestReceiver.this.session = session;
            calls.add("session");
            sinkHook.accept("session");
        }
        @Override public void onVideoFormat(VideoFormat format) { sinkHook.accept("video format"); }
        @Override public void onVideoFrame(VideoFrame frame) { sinkHook.accept("video frame"); }
        @Override public void onVideoClosed() { sinkHook.accept("video closed"); }
        @Override public void onAudioFormat(AudioFormat format) {
            calls.add("audio " + format);
            sinkHook.accept("audio format");
        }
        @Override public void onAudioFrame(AudioFrame frame) { sinkHook.accept("audio frame"); }
        @Override public void onAudioFlush() { sinkHook.accept("audio flush"); }
        @Override public void onAudioClosed() { sinkHook.accept("audio closed"); }
        @Override public void onVolume(double decibels) { sinkHook.accept("volume"); }
        @Override public void onSessionClosed(SessionInfo session) {
            calls.add("session over");
            sinkHook.accept("session over");
        }
    }

    private final class Player implements PlaybackSink {
        @Override public void onPlay(PlaybackRequest request, PlaybackListener listener) {
            calls.add("play");
        }
        @Override public void onSeek(double positionSeconds) {}
        @Override public void onRate(double rate) {}
        @Override public void onMuted(boolean muted) {}
        @Override public void onSelection(MediaSelection chosen) {
            calls.add("selection " + chosen);
        }
        @Override public void onStop() { calls.add("stop"); }
        @Override public PlaybackState playbackState() { return PlaybackState.NOT_READY; }
        @Override public void onPhoto(Photo photo) {
            photoKeys.add(photo.assetKey);
            calls.add("photo");
            sinkHook.accept("photo");
        }
        @Override public void onPhotoCleared() { calls.add("photo cleared"); }
    }
}
