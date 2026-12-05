package tv.mooncast.receiver.harness;

import java.io.Closeable;
import java.io.IOException;
import java.net.BindException;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import tv.mooncast.receiver.airplay.AirPlayReceiver;
import tv.mooncast.receiver.airplay.ReceiverConfig;
import tv.mooncast.receiver.airplay.ReceiverIdentity;
import tv.mooncast.receiver.airplay.ReceiverLog;

/** A receiver on the loopback interface with a collecting sink, and senders aimed at it. */
final class ReceiverFixture implements Closeable {
    /**
     * Where {@link #freeSessionPorts} looks: below the first port given to a socket that asks
     * for any, which is 32768 on Linux and 49152 on macOS and Windows.
     */
    private static final int FIXED_PORTS_FROM = 20_000;
    private static final int FIXED_PORTS_TO = 30_000;

    final CollectingSink sink = new CollectingSink();
    /** The playback sink of a fixture made by {@link #withPlayback}; it writes into {@link #sink}'s journal. */
    final CollectingPlaybackSink playback = new CollectingPlaybackSink(sink);
    final AirPlayReceiver receiver;
    private final List<String> log = new ArrayList<>();
    private final List<FakeSender> senders = new ArrayList<>();
    private volatile Consumer<String> logHook = line -> { };

    ReceiverFixture() throws IOException {
        this(builder -> { });
    }

    ReceiverFixture(Consumer<ReceiverConfig.Builder> settings) throws IOException {
        this(settings, false);
    }

    /** A receiver that also serves media requests, and says so to senders. */
    static ReceiverFixture withPlayback() throws IOException {
        return new ReceiverFixture(builder -> builder.mediaPlayback(true), true);
    }

    ReceiverFixture(Consumer<ReceiverConfig.Builder> settings, boolean withPlayback)
            throws IOException {
        ReceiverConfig.Builder builder = ReceiverConfig
                .builder("Fixture", ReceiverIdentity.generate())
                .bindAddress(InetAddress.getLoopbackAddress())
                .controlPort(0)
                .log(new ReceiverLog() {
                    @Override public void info(String message) { remember(message); }
                    @Override public void warn(String message, Throwable cause) {
                        remember("! " + message + (cause == null ? "" : ": " + cause));
                    }
                });
        settings.accept(builder);
        receiver = withPlayback ? new AirPlayReceiver(builder.build(), sink, playback)
                : new AirPlayReceiver(builder.build(), sink);
        receiver.start();
    }

    /**
     * Five ports for a receiver with fixed session ports: event, video, audio data, audio
     * control, timing. They were free a moment ago, and they lie below the ports a system
     * gives to a socket that asks for any port: the senders of a test run on the host of
     * their receiver, and each binds such sockets, for its clock and for its sound, before
     * the receiver has bound its own. A port the system had just given, and taken back, comes
     * out again for one of them now and then, and the receiver then finds its port taken.
     */
    static int[] freeSessionPorts() throws IOException {
        InetAddress loopback = InetAddress.getLoopbackAddress();
        for (int attempt = 0; attempt < 100; attempt++) {
            int first = FIXED_PORTS_FROM
                    + ThreadLocalRandom.current().nextInt(FIXED_PORTS_TO - FIXED_PORTS_FROM - 4);
            try (ServerSocket event = new ServerSocket(first, 1, loopback);
                    ServerSocket video = new ServerSocket(first + 1, 1, loopback);
                    DatagramSocket audioData = datagram(loopback, first + 2);
                    DatagramSocket audioControl = datagram(loopback, first + 3);
                    DatagramSocket timing = datagram(loopback, first + 4)) {
                return new int[] {first, first + 1, first + 2, first + 3, first + 4};
            } catch (BindException taken) {
                // Someone holds one of the five: another five are tried.
            }
        }
        throw new IOException("No five free ports in a row between " + FIXED_PORTS_FROM
                + " and " + FIXED_PORTS_TO);
    }

    private static DatagramSocket datagram(InetAddress address, int port) throws IOException {
        return new DatagramSocket(new InetSocketAddress(address, port));
    }

    FakeSender sender(FakeSender.Options options) {
        FakeSender sender = new FakeSender(InetAddress.getLoopbackAddress().getHostAddress(),
                receiver.port(), options);
        senders.add(sender);
        return sender;
    }

    /** A sender taken through every step up to RECORD, with both streams set up. */
    FakeSender streamingSender(FakeSender.Options options) throws IOException {
        FakeSender sender = sender(options);
        sender.connect();
        sender.info();
        sender.pair();
        sender.setupSession();
        sender.setupScreen();
        sender.setupAudio();
        sender.record();
        return sender;
    }

    /**
     * Runs {@code hook} on every line the receiver logs, on the thread that logs it: a way to
     * act at an exact point of the receiver's work.
     */
    void onLog(Consumer<String> hook) { logHook = hook; }

    private void remember(String line) {
        synchronized (this) {
            log.add(line);
        }
        logHook.accept(line);
    }

    /** What the receiver logged, for the message of a failed assertion. */
    synchronized String log() { return String.join("\n", log); }

    /** Names of the live threads the receiver core started. */
    static TreeSet<String> receiverThreads() {
        TreeSet<String> names = new TreeSet<>();
        for (Thread thread : Thread.getAllStackTraces().keySet()) {
            if (thread.isAlive() && thread.getName().startsWith("airplay-")) {
                names.add(thread.getName());
            }
        }
        return names;
    }

    /** How many live threads of the receiver core are named {@code name}. */
    static int threadCount(String name) {
        int count = 0;
        for (Thread thread : Thread.getAllStackTraces().keySet()) {
            if (thread.isAlive() && thread.getName().equals(name)) count++;
        }
        return count;
    }

    /** The address senders of this fixture connect to. */
    String host() { return InetAddress.getLoopbackAddress().getHostAddress(); }

    /**
     * Waits until the only receiver threads left are those named {@code allowed}; returns the
     * others still alive after {@code timeoutMs}, which is empty on success.
     */
    static TreeSet<String> awaitOnlyThreads(long timeoutMs, String... allowed)
            throws InterruptedException {
        long deadline = System.nanoTime() + timeoutMs * 1_000_000L;
        while (true) {
            TreeSet<String> left = receiverThreads();
            for (String name : allowed) left.remove(name);
            if (left.isEmpty() || System.nanoTime() > deadline) return left;
            Thread.sleep(5);
        }
    }

    @Override public void close() {
        for (FakeSender sender : senders) sender.close();
        receiver.close();
    }
}
