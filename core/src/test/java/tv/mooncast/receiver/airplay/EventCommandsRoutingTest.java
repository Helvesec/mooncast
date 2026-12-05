package tv.mooncast.receiver.airplay;

import static org.junit.Assert.*;

import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.bouncycastle.crypto.params.X25519PrivateKeyParameters;
import org.bouncycastle.crypto.params.X25519PublicKeyParameters;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.net.HttpRequest;
import tv.mooncast.receiver.net.HttpRequestReader;
import tv.mooncast.receiver.protocol.BplistCodec;
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters;
import org.bouncycastle.crypto.signers.Ed25519Signer;

/** Actual control setup, legacy pairing, session routing and independent DACP on loopback. */
public final class EventCommandsRoutingTest {
    @Rule public final Timeout limit = Timeout.seconds(25);

    @Test public void everySessionUsesPlainEventsForPositionAndIndependentDacpForPlayback()
            throws Exception {
        try (ServerSocket dacp = new ServerSocket(0, 4, TestReceiver.LOOPBACK);
                TestReceiver receiver = new TestReceiver(builder -> builder.dacpDiscovery((id, answer) -> {
                    answer.accept(new java.net.InetSocketAddress(TestReceiver.LOOPBACK,
                            dacp.getLocalPort()));
                    return () -> {};
                }))) {
            dacp.setSoTimeout(2_000);
            byte[] advertised = receiver.receiver.info().infoDocument(true);
            SessionInfo ended = null;
            for (int ordinal = 1; ordinal <= 3; ordinal++) {
                try (Socket control = receiver.connect(2_000)) {
                    pair(control);
                    TestReceiver.send(control, "SETUP /session RTSP/1.0\r\nCSeq: 4\r\n"
                            + "DACP-ID: A1\r\nActive-Remote: 1\r\n",
                            BplistCodec.write(Map.of()));
                    EventMessage setup = EventMessage.read(control.getInputStream());
                    assertEquals(200, setup.status);
                    int eventPort = ((Number) BplistCodec.readTreeDictionary(setup.body)
                            .get("eventPort")).intValue();
                    SessionInfo session = receiver.session;
                    if (ended != null) {
                        assertEquals(MusicCommand.Result.CLOSED,
                                command(ended, MusicCommand.position(1_000)).get(1, TimeUnit.SECONDS));
                    }
                    try (Socket events = new Socket(TestReceiver.LOOPBACK, eventPort);
                            EventCommandPeer peer = new EventCommandPeer(events)) {
                        peer.responseDelayMs = 300;
                        await(receiver, "event=connected", ordinal);
                        // Playback completes while the event handshake still awaits its reply.
                        CompletableFuture<MusicCommand.Result> pause = command(session, MusicCommand.PAUSE);
                        CompletableFuture<MusicCommand.Result> position =
                                command(session, MusicCommand.position(38_125));
                        assertDacp(dacp, "pause", 200);
                        assertEquals(MusicCommand.Result.ACCEPTED, pause.get(1, TimeUnit.SECONDS));
                        EventCommandPeer.Request update = peer.request();
                        assertEquals("updateInfo", update.body().get("type"));
                        assertFalse(position.isDone());
                        assertArrayEquals(advertised, receiver.receiver.info().infoDocument(true));
                        for (MusicCommand transport : new MusicCommand[] {MusicCommand.PLAY,
                                MusicCommand.PLAY_PAUSE, MusicCommand.NEXT, MusicCommand.PREVIOUS}) {
                            CompletableFuture<MusicCommand.Result> result = command(session, transport);
                            assertDacp(dacp, transport.request(), 200);
                            assertEquals(MusicCommand.Result.ACCEPTED, result.get(1, TimeUnit.SECONDS));
                        }
                        peer.reply();
                        EventCommandPeer.Request seek = peer.request();
                        EventCommandsTest.assertPosition(seek, 38.125);
                        peer.reply();
                        assertEquals(MusicCommand.Result.ACKNOWLEDGED,
                                position.get(1, TimeUnit.SECONDS));
                        dacp.setSoTimeout(80);
                        assertThrows(java.net.SocketTimeoutException.class, dacp::accept);
                        dacp.setSoTimeout(2_000);
                        // Event EOF disables seeks for this session, without closing its control or DACP.
                        events.shutdownOutput();
                        await(receiver, "event=stopped reason=peer_eof", ordinal);
                        assertFalse(session.over());
                        assertEquals(MusicCommand.Result.CLOSED,
                                command(session, MusicCommand.position(48_125)).get(1, TimeUnit.SECONDS));
                        CompletableFuture<MusicCommand.Result> after = command(session, MusicCommand.PAUSE);
                        assertDacp(dacp, "pause", 200);
                        assertEquals(MusicCommand.Result.ACCEPTED, after.get(1, TimeUnit.SECONDS));
                        assertEquals(200, TestReceiver.exchange(control,
                                "OPTIONS * RTSP/1.0\r\nCSeq: 5\r\n", new byte[0]));
                    }
                    assertEquals(200, TestReceiver.exchange(control,
                            "TEARDOWN /session RTSP/1.0\r\nCSeq: 6\r\n", new byte[0]));
                    assertTrue(session.over());
                    ended = session;
                }
            }
            assertEquals(3, receiver.log.stream().filter(s ->
                    s.contains("event=sent kind=updateInfo")).count());
        }
    }

    private static CompletableFuture<MusicCommand.Result> command(SessionInfo session,
            MusicCommand command) {
        CompletableFuture<MusicCommand.Result> result = new CompletableFuture<>();
        session.musicCommand(command, result::complete);
        return result;
    }

    private static void assertDacp(ServerSocket listener, String target, int status) throws Exception {
        try (Socket request = listener.accept()) {
            request.setSoTimeout(2_000);
            HttpRequest seen = new HttpRequestReader(request.getInputStream(), 0).read();
            assertEquals("GET", seen.method());
            assertEquals("/ctrl-int/1/" + target, seen.target());
            assertEquals("1", seen.header("Active-Remote"));
            request.getOutputStream().write(("HTTP/1.1 " + status
                    + " Fixture\r\nContent-Length: 0\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        }
    }

    private static void await(TestReceiver receiver, String event, long count) throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (receiver.log.stream().filter(s -> s.contains(event)).count() < count) {
            if (System.nanoTime() > until) fail("Missing event lifecycle receipt");
            Thread.sleep(2);
        }
    }

    /** A real legacy pair-verify, without using any media key exchange. */
    private static byte[] pair(Socket control) throws Exception {
        SecureRandom random = new SecureRandom();
        Ed25519PrivateKeyParameters identity = new Ed25519PrivateKeyParameters(random);
        X25519PrivateKeyParameters ephemeral = new X25519PrivateKeyParameters(random);
        byte[] publicKey = ephemeral.generatePublicKey().getEncoded();
        byte[] first = new byte[68];
        first[0] = 1;
        System.arraycopy(publicKey, 0, first, 4, 32);
        System.arraycopy(identity.generatePublicKey().getEncoded(), 0, first, 36, 32);
        TestReceiver.send(control, "POST /pair-verify RTSP/1.0\r\nCSeq: 1\r\n", first);
        EventMessage challenge = EventMessage.read(control.getInputStream());
        assertEquals(200, challenge.status);
        assertEquals(96, challenge.body.length);
        byte[] shared = new byte[32];
        ephemeral.generateSecret(new X25519PublicKeyParameters(challenge.body, 0), shared, 0);
        byte[] transcript = Arrays.copyOf(publicKey, 64);
        System.arraycopy(challenge.body, 0, transcript, 32, 32);
        Cipher cipher = Cipher.getInstance("AES/CTR/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(derive("Pair-Verify-AES-Key", shared), "AES"),
                new IvParameterSpec(derive("Pair-Verify-AES-IV", shared)));
        cipher.update(new byte[64]);
        byte[] second = new byte[68];
        Ed25519Signer signer = new Ed25519Signer();
        signer.init(true, identity);
        signer.update(transcript, 0, transcript.length);
        System.arraycopy(cipher.doFinal(signer.generateSignature()), 0, second, 4, 64);
        assertEquals(200, TestReceiver.exchange(control,
                "POST /pair-verify RTSP/1.0\r\nCSeq: 2\r\n", second));
        return shared;
    }

    private static byte[] derive(String purpose, byte[] shared) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-512");
        digest.update(purpose.getBytes(StandardCharsets.US_ASCII));
        return Arrays.copyOf(digest.digest(shared), 16);
    }
}
