package tv.mooncast.receiver.protocol;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import org.bouncycastle.crypto.InvalidCipherTextException;
import org.bouncycastle.crypto.engines.AESEngine;
import org.bouncycastle.crypto.modes.GCMBlockCipher;
import org.bouncycastle.crypto.modes.GCMModeCipher;
import org.bouncycastle.crypto.params.AEADParameters;
import org.bouncycastle.crypto.params.KeyParameter;

/**
 * What a pairing by code does with the secret its two ends agreed on: the session key drawn
 * from it, and the seal under which each end then hands its long-lived public key to the
 * other.
 *
 * <p>None of this is in the public documentation of the protocol, which leaves the legacy
 * pairing unwritten, nor in an RFC. The shapes are supposed: they are what is commonly
 * said of this exchange, written from memory without a page to cite, and they agree with
 * the pair-verify exchange the receiver already serves (a key and a vector that are the
 * first 16 bytes of SHA-512 over a label and the secret). They are to be confirmed against
 * a real sender, and are kept in this one place so that a measurement changes one file.
 */
public final class PinPairingKeys {
    public static final int TAG_BYTES = 16;
    private static final byte[] KEY_LABEL =
            "Pair-Setup-AES-Key".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] IV_LABEL =
            "Pair-Setup-AES-IV".getBytes(StandardCharsets.US_ASCII);

    private PinPairingKeys() {}

    /**
     * The session key: SHA1(S | 00 00 00 00) | SHA1(S | 00 00 00 01), 40 bytes. RFC 2945
     * interleaves two hashes instead ({@link Srp6a#interleavedKey}); the receiver accepts a
     * proof made with either.
     */
    public static byte[] sessionKey(byte[] secret) {
        byte[] key = new byte[2 * Srp6a.HASH_BYTES];
        for (int half = 0; half < 2; half++) {
            byte[] hash = Srp6a.sha1(secret, new byte[] {0, 0, 0, (byte) half});
            System.arraycopy(hash, 0, key, half * Srp6a.HASH_BYTES, Srp6a.HASH_BYTES);
        }
        return key;
    }

    /**
     * Seals {@code plain} with AES-GCM under the keys drawn from {@code sessionKey}. Each
     * message of an exchange has its own {@code step}, added to the last byte of the vector:
     * 1 for the sender's key, 2 for the receiver's.
     *
     * @return the sealed bytes, as long as {@code plain}, followed by the tag of 16 bytes
     */
    public static byte[] seal(byte[] sessionKey, int step, byte[] plain) {
        GCMModeCipher cipher = cipher(true, sessionKey, step);
        byte[] sealed = new byte[cipher.getOutputSize(plain.length)];
        int written = cipher.processBytes(plain, 0, plain.length, sealed, 0);
        try {
            cipher.doFinal(sealed, written);
        } catch (InvalidCipherTextException impossible) {
            throw new IllegalStateException("AES-GCM could not seal", impossible);
        }
        return sealed;
    }

    /** Opens what {@link #seal} made; null when the tag does not match. */
    public static byte[] open(byte[] sessionKey, int step, byte[] sealed, byte[] tag) {
        GCMModeCipher cipher = cipher(false, sessionKey, step);
        byte[] input = Arrays.copyOf(sealed, sealed.length + tag.length);
        System.arraycopy(tag, 0, input, sealed.length, tag.length);
        byte[] plain = new byte[cipher.getOutputSize(input.length)];
        int written = cipher.processBytes(input, 0, input.length, plain, 0);
        try {
            cipher.doFinal(plain, written);
            return plain;
        } catch (InvalidCipherTextException wrongTag) {
            Arrays.fill(plain, (byte) 0);
            return null;
        }
    }

    private static GCMModeCipher cipher(boolean sealing, byte[] sessionKey, int step) {
        byte[] key = derive(KEY_LABEL, sessionKey);
        byte[] vector = derive(IV_LABEL, sessionKey);
        vector[vector.length - 1] += (byte) step;
        GCMModeCipher cipher = GCMBlockCipher.newInstance(AESEngine.newInstance());
        cipher.init(sealing, new AEADParameters(new KeyParameter(key), 8 * TAG_BYTES, vector));
        Arrays.fill(key, (byte) 0);
        return cipher;
    }

    private static byte[] derive(byte[] label, byte[] sessionKey) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-512");
            digest.update(label);
            byte[] full = digest.digest(sessionKey);
            byte[] truncated = Arrays.copyOf(full, 16);
            Arrays.fill(full, (byte) 0);
            return truncated;
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-512 unavailable", impossible);
        }
    }
}
