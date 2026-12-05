package tv.mooncast.receiver.airplay;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import tv.mooncast.receiver.net.HttpRequestReader;

/** Sessions as the receiver core opens them, for the tests of the app. */
public final class TestSessions {
    private TestSessions() {}

    /** A session whose sender gave the name {@code senderName}. */
    public static SessionInfo of(String senderName) {
        return new SessionInfo(senderName, "", null);
    }

    /** A session of the device {@code device}, as its SETUP names it. */
    public static SessionInfo ofDevice(String senderName, String device) {
        return new SessionInfo(senderName, "", null, SenderDevice.of(device));
    }

    public static SessionInfo of(String senderName, SenderClock clock) {
        return new SessionInfo(senderName, "", clock);
    }

    /** A session whose sender takes the orders of the viewer at {@code port} of this host. */
    public static SessionInfo commandedAt(int port) throws IOException {
        InetAddress local = InetAddress.getLoopbackAddress();
        ReceiverConfig config = ReceiverConfig.builder("Test", ReceiverIdentity.generate())
                .dacpDiscovery((instance, answer) -> {
                    answer.accept(new InetSocketAddress(local, port));
                    return () -> {};
                }).build();
        DacpRemote remote = new DacpRemote(config, local, ReceiverLog.NONE);
        remote.accept(new HttpRequestReader(new ByteArrayInputStream(
                "OPTIONS * RTSP/1.0\r\nDACP-ID: 1234\r\nActive-Remote: 7654321\r\n\r\n"
                        .getBytes(StandardCharsets.US_ASCII)), 0).read());
        SessionCommands commands = new SessionCommands();
        commands.dacp(remote);
        SessionInfo session = new SessionInfo("Phone", "", null);
        session.commands(commands);
        return session;
    }

    /** The receiver core begins to end {@code session}. */
    public static void end(SessionInfo session) {
        session.end();
    }
}
