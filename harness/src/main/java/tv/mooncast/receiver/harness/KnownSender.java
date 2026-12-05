package tv.mooncast.receiver.harness;

import java.io.IOException;
import java.security.SecureRandom;
import java.util.LinkedHashMap;
import java.util.Map;
import tv.mooncast.receiver.protocol.BplistCodec;
import tv.mooncast.receiver.protocol.BplistException;

/**
 * Has each connection of a sender that paired by the code say who it is, as
 * {@link FakeSender#pair} does without pair-setup: both halves of pair-verify, signed with
 * the key the sender handed over with the code.
 *
 * <p>A receiver that requires the code knows a sender connection by connection: one that
 * did not verify is refused whatever it asks (470). An iPhone that paired by the code was
 * served, on 16 November 2026, on every connection it opened for a video (its session, its
 * channel of events, its play request), so each of those had made itself known.
 */
final class KnownSender {
    private static final String OCTETS = "application/octet-stream";

    private final SecureRandom random = new SecureRandom();
    private final byte[] seed;
    /** The receiver's key, read from its {@code GET /info} on the first connection. */
    private byte[] receiverKey;

    /** A sender known by the 32 private bytes {@code seed} of its key. */
    KnownSender(byte[] seed) {
        this.seed = seed.clone();
    }

    /** Makes {@code connection} known to the receiver before its first other request. */
    void verify(HttpClient connection) throws IOException {
        byte[] key = receiverKey(connection);
        // A pair-verify of its own for each connection: its agreement is that connection's.
        SenderPairing pairing = new SenderPairing(random, seed);
        Map<String, String> none = new LinkedHashMap<>();
        RtspReply challenge = connection.exchange("POST", "/pair-verify", none, OCTETS,
                pairing.beginVerify());
        if (challenge.status() != 200) {
            throw SenderException.refused("POST", "/pair-verify", challenge.status());
        }
        RtspReply done = connection.exchange("POST", "/pair-verify", none, OCTETS,
                pairing.completeVerify(challenge.body(), key));
        if (done.status() != 200) {
            throw SenderException.refused("POST", "/pair-verify", done.status());
        }
    }

    private byte[] receiverKey(HttpClient connection) throws IOException {
        synchronized (this) {
            if (receiverKey != null) return receiverKey;
        }
        RtspReply reply = connection.exchange("GET", "/info", new LinkedHashMap<>(),
                null, null);
        if (reply.status() != 200) throw SenderException.refused("GET", "/info", reply.status());
        Object key;
        try {
            key = BplistCodec.readDictionary(reply.body()).get("pk");
        } catch (BplistException malformed) {
            throw new SenderException(SenderException.Reason.MALFORMED_REPLY,
                    "GET /info: " + malformed.getMessage());
        }
        if (!(key instanceof byte[]) || ((byte[]) key).length != 32) {
            throw new SenderException(SenderException.Reason.MALFORMED_REPLY,
                    "The receiver gave no public key to verify it by");
        }
        synchronized (this) {
            receiverKey = (byte[]) key;
            return receiverKey;
        }
    }
}
