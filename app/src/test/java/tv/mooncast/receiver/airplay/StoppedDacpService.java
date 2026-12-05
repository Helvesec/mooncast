package tv.mooncast.receiver.airplay;

import java.io.ByteArrayInputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import tv.mooncast.receiver.net.HttpRequestReader;

/** A real loopback service resolved while listening, then stopped before a viewer command. */
public final class StoppedDacpService implements AutoCloseable {
    private final DacpRemote remote;

    public StoppedDacpService() throws Exception {
        InetAddress peer = InetAddress.getLoopbackAddress();
        try (ServerSocket listener = new ServerSocket(0, 1, peer)) {
            InetSocketAddress endpoint = new InetSocketAddress(peer, listener.getLocalPort());
            ReceiverConfig config = ReceiverConfig.builder("Receiver", ReceiverIdentity.generate())
                    .dacpDiscovery((instance, answer) -> {
                        answer.accept(endpoint);
                        return () -> { };
                    }).build();
            remote = new DacpRemote(config, peer, ReceiverLog.NONE);
            String headers = "OPTIONS * RTSP/1.0\r\nDACP-ID: 123\r\n"
                    + "Active-Remote: 456\r\n\r\n";
            remote.accept(new HttpRequestReader(new ByteArrayInputStream(
                    headers.getBytes(StandardCharsets.US_ASCII)), 0).read());
        }
    }

    /** The caller delivers the result on its own model thread, as the Android bridge does. */
    public MusicCommand.Result command(MusicCommand command) {
        CompletableFuture<MusicCommand.Result> result = new CompletableFuture<>();
        remote.submit(command, result::complete);
        try {
            return result.get(3, TimeUnit.SECONDS);
        } catch (Exception failure) {
            throw new AssertionError(failure);
        }
    }

    @Override public void close() { remote.close(); }
}
