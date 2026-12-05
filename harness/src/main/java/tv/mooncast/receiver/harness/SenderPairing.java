package tv.mooncast.receiver.harness;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters;
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters;
import org.bouncycastle.crypto.params.X25519PrivateKeyParameters;
import org.bouncycastle.crypto.params.X25519PublicKeyParameters;
import org.bouncycastle.crypto.signers.Ed25519Signer;

/**
 * The sender's half of pairing: it names itself by an Ed25519 key (pair-setup), then both
 * ends prove they hold their keys over a fresh X25519 agreement (pair-verify). The two
 * signatures travel under one AES-CTR stream keyed by the agreement: the receiver's takes its
 * first 64 bytes, the sender's the next 64.
 */
final class SenderPairing {
    private static final int KEY_BYTES = 32;
    private static final int SIGNATURE_BYTES = 64;

    private final SecureRandom random;
    private final Ed25519PrivateKeyParameters identity;
    private X25519PrivateKeyParameters ephemeral;
    private byte[] ephemeralPublic;

    SenderPairing(SecureRandom random) {
        this(random, null);
    }

    /** A sender that keeps the key it is known by: {@code seed} is its 32 private bytes. */
    SenderPairing(SecureRandom random, byte[] seed) {
        this.random = random;
        this.identity = seed == null ? new Ed25519PrivateKeyParameters(random)
                : new Ed25519PrivateKeyParameters(seed, 0);
    }

    /** The pair-setup body: the key this sender is known by. */
    byte[] publicKey() { return identity.generatePublicKey().getEncoded(); }

    /** The first pair-verify body: a marker, a fresh agreement key, and the sender's key. */
    byte[] beginVerify() {
        ephemeral = new X25519PrivateKeyParameters(random);
        ephemeralPublic = ephemeral.generatePublicKey().getEncoded();
        byte[] request = new byte[4 + 2 * KEY_BYTES];
        request[0] = 1;
        System.arraycopy(ephemeralPublic, 0, request, 4, KEY_BYTES);
        System.arraycopy(publicKey(), 0, request, 4 + KEY_BYTES, KEY_BYTES);
        return request;
    }

    /**
     * Checks the receiver's reply against the key it is known by, and returns the second
     * pair-verify body.
     */
    byte[] completeVerify(byte[] reply, byte[] receiverPublicKey) throws SenderException {
        if (ephemeral == null) {
            throw new SenderException(SenderException.Reason.WRONG_STATE,
                    "pair-verify completed before it began");
        }
        if (reply.length != KEY_BYTES + SIGNATURE_BYTES) {
            throw new SenderException(SenderException.Reason.MALFORMED_REPLY,
                    "pair-verify reply of " + reply.length + " bytes");
        }
        byte[] receiverEphemeral = Arrays.copyOfRange(reply, 0, KEY_BYTES);
        byte[] shared = new byte[KEY_BYTES];
        try {
            ephemeral.generateSecret(new X25519PublicKeyParameters(receiverEphemeral, 0), shared, 0);
            Cipher stream = Cipher.getInstance("AES/CTR/NoPadding");
            stream.init(Cipher.ENCRYPT_MODE,
                    new SecretKeySpec(derive("Pair-Verify-AES-Key", shared), "AES"),
                    new IvParameterSpec(derive("Pair-Verify-AES-IV", shared)));
            byte[] receiverSignature = stream.update(reply, KEY_BYTES, SIGNATURE_BYTES);
            Ed25519Signer verifier = new Ed25519Signer();
            verifier.init(false, new Ed25519PublicKeyParameters(receiverPublicKey, 0));
            verifier.update(receiverEphemeral, 0, KEY_BYTES);
            verifier.update(ephemeralPublic, 0, KEY_BYTES);
            if (!verifier.verifySignature(receiverSignature)) {
                throw new SenderException(SenderException.Reason.RECEIVER_NOT_AUTHENTIC,
                        "pair-verify signature does not match the receiver's public key");
            }
            Ed25519Signer signer = new Ed25519Signer();
            signer.init(true, identity);
            signer.update(ephemeralPublic, 0, KEY_BYTES);
            signer.update(receiverEphemeral, 0, KEY_BYTES);
            byte[] request = new byte[4 + SIGNATURE_BYTES];
            stream.update(signer.generateSignature(), 0, SIGNATURE_BYTES, request, 4);
            return request;
        } catch (GeneralSecurityException | IllegalArgumentException | IllegalStateException failure) {
            throw new SenderException(SenderException.Reason.MALFORMED_REPLY,
                    "pair-verify reply unusable: " + failure.getMessage());
        } finally {
            Arrays.fill(shared, (byte) 0);
            ephemeral = null;
        }
    }

    private static byte[] derive(String label, byte[] shared) throws GeneralSecurityException {
        MessageDigest digest = MessageDigest.getInstance("SHA-512");
        digest.update(label.getBytes(StandardCharsets.US_ASCII));
        digest.update(shared);
        return Arrays.copyOf(digest.digest(), 16);
    }
}
