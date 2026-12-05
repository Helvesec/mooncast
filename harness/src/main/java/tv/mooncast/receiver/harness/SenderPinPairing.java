package tv.mooncast.receiver.harness;

import java.math.BigInteger;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import tv.mooncast.receiver.protocol.BplistCodec;
import tv.mooncast.receiver.protocol.BplistException;
import tv.mooncast.receiver.protocol.PinPairingKeys;
import tv.mooncast.receiver.protocol.Srp6a;

/**
 * The sender's half of a pairing by the code on the receiver's screen: the bodies of the
 * three {@code POST /pair-setup-pin} requests, and what it reads in their answers. The code
 * is the password of an SRP exchange (RFC 5054, 2048-bit group, SHA-1) and never travels.
 * This sender writes each message in the form the receiver takes first.
 */
final class SenderPinPairing {
    private static final Srp6a.Group GROUP = Srp6a.Group.RFC5054_2048;

    private final SecureRandom random;
    private final String user;
    private byte[] sessionKey;
    private byte[] expectedProof;

    SenderPinPairing(SecureRandom random) {
        this.random = random;
        // The name a sender gives itself: sixteen hexadecimal digits, new for each sender.
        this.user = String.format("%016X", random.nextLong());
    }

    /** First body: the method, and the name the sender gives itself. */
    byte[] begin() throws SenderException {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("method", "pin");
        request.put("user", user);
        return encode(request);
    }

    /** Second body: the sender's public value, and the proof that it used {@code code}. */
    byte[] prove(byte[] challenge, String code) throws SenderException {
        Map<String, Object> reply = decode(challenge);
        byte[] salt = bytes(reply, "salt");
        byte[] serverPublic = bytes(reply, "pk");
        BigInteger b = Srp6a.number(serverPublic);
        if (!Srp6a.isUsable(GROUP, b)) {
            throw new SenderException(SenderException.Reason.MALFORMED_REPLY,
                    "The receiver's public value is unusable");
        }
        byte[] seed = new byte[32];
        random.nextBytes(seed);
        BigInteger a = Srp6a.number(seed);
        Arrays.fill(seed, (byte) 0);
        BigInteger publicValue = Srp6a.clientPublic(GROUP, a);
        byte[] clientPublic = Srp6a.pad(GROUP, publicValue);
        BigInteger secret = Srp6a.clientSecret(GROUP, b, Srp6a.privateKey(salt, user, code), a,
                Srp6a.scrambler(GROUP, publicValue, b));
        sessionKey = PinPairingKeys.sessionKey(Srp6a.pad(GROUP, secret));
        byte[] proof = Srp6a.clientProof(GROUP, false, user, salt, clientPublic, serverPublic,
                sessionKey);
        expectedProof = Srp6a.serverProof(clientPublic, proof, sessionKey);
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("pk", clientPublic);
        request.put("proof", proof);
        return encode(request);
    }

    /**
     * Checks that the receiver knew the code as well, then makes the third body: the key
     * this sender is known by, sealed under the secret both ends now share.
     */
    byte[] handOver(byte[] proofReply, byte[] ownPublicKey) throws SenderException {
        if (sessionKey == null) {
            throw new SenderException(SenderException.Reason.WRONG_STATE,
                    "A key is handed over once the code is proved");
        }
        if (!MessageDigest.isEqual(expectedProof, bytes(decode(proofReply), "proof"))) {
            throw new SenderException(SenderException.Reason.RECEIVER_NOT_AUTHENTIC,
                    "The receiver's proof does not show that it knew the code");
        }
        byte[] sealed = PinPairingKeys.seal(sessionKey, 1, ownPublicKey);
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("epk", Arrays.copyOf(sealed, ownPublicKey.length));
        request.put("authTag", Arrays.copyOfRange(sealed, ownPublicKey.length, sealed.length));
        return encode(request);
    }

    /** The receiver's public key, from the answer to the third body. */
    byte[] receiverKey(byte[] keyReply) throws SenderException {
        Map<String, Object> reply = decode(keyReply);
        byte[] key = PinPairingKeys.open(sessionKey, 2, bytes(reply, "epk"),
                bytes(reply, "authTag"));
        Arrays.fill(sessionKey, (byte) 0);
        sessionKey = null;
        if (key == null || key.length != 32) {
            throw new SenderException(SenderException.Reason.RECEIVER_NOT_AUTHENTIC,
                    "The receiver's sealed key does not open");
        }
        return key;
    }

    private static byte[] bytes(Map<String, Object> reply, String key) throws SenderException {
        Object value = reply.get(key);
        if (value instanceof byte[]) return (byte[]) value;
        throw new SenderException(SenderException.Reason.MALFORMED_REPLY,
                "The pairing answer carries no \"" + key + "\"");
    }

    private static Map<String, Object> decode(byte[] body) throws SenderException {
        try {
            return BplistCodec.readDictionary(body);
        } catch (BplistException malformed) {
            throw new SenderException(SenderException.Reason.MALFORMED_REPLY,
                    "The pairing answer is not a property list dictionary");
        }
    }

    private static byte[] encode(Map<String, Object> request) throws SenderException {
        try {
            return BplistCodec.write(request);
        } catch (BplistException impossible) {
            throw new SenderException(SenderException.Reason.WRONG_STATE,
                    "A pairing request cannot be encoded: " + impossible.getMessage());
        }
    }
}
