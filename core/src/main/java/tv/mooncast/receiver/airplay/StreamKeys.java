package tv.mooncast.receiver.airplay;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Keys of the media streams of one session, derived from the media key the sender wrapped in
 * its SETUP and from the secret agreed during pair-verify.
 */
final class StreamKeys {
    private static final int KEY_BYTES = 16;

    private final byte[] sessionKey;

    /** {@code pairSecret} is null for a sender that connected without pair-verify. */
    StreamKeys(byte[] mediaKey, byte[] pairSecret) throws GeneralSecurityException {
        if (mediaKey.length != KEY_BYTES) throw new GeneralSecurityException("Media key size");
        if (pairSecret == null) {
            sessionKey = mediaKey.clone();
        } else {
            sessionKey = digest(mediaKey, pairSecret);
        }
    }

    /** The video stream is one AES-CTR stream that runs across all frames. */
    Cipher videoCipher(long streamConnectionId) throws GeneralSecurityException {
        byte[] id = Long.toUnsignedString(streamConnectionId).getBytes(StandardCharsets.US_ASCII);
        byte[] key = digest("AirPlayStreamKey".getBytes(StandardCharsets.US_ASCII), id, sessionKey);
        byte[] iv = digest("AirPlayStreamIV".getBytes(StandardCharsets.US_ASCII), id, sessionKey);
        try {
            Cipher cipher = Cipher.getInstance("AES/CTR/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
            return cipher;
        } finally {
            Arrays.fill(key, (byte) 0);
            Arrays.fill(iv, (byte) 0);
        }
    }

    /** Each audio packet is AES-CBC from the same initial vector; a trailing partial block is clear. */
    AudioCipher audioCipher(byte[] initialVector) throws GeneralSecurityException {
        return new AudioCipher(sessionKey, initialVector);
    }

    void destroy() {
        Arrays.fill(sessionKey, (byte) 0);
    }

    private static byte[] digest(byte[]... parts) throws GeneralSecurityException {
        MessageDigest sha = MessageDigest.getInstance("SHA-512");
        for (byte[] part : parts) sha.update(part);
        byte[] full = sha.digest();
        try {
            return Arrays.copyOf(full, KEY_BYTES);
        } finally {
            Arrays.fill(full, (byte) 0);
        }
    }

    static final class AudioCipher {
        private final Cipher cipher;
        private final SecretKeySpec key;
        private final IvParameterSpec iv;

        private AudioCipher(byte[] key, byte[] iv) throws GeneralSecurityException {
            if (iv.length != 16) throw new GeneralSecurityException("Audio vector size");
            this.cipher = Cipher.getInstance("AES/CBC/NoPadding");
            this.key = new SecretKeySpec(key, "AES");
            this.iv = new IvParameterSpec(iv);
        }

        /** Returns the clear payload of {@code packet[offset, offset + length)}. */
        synchronized byte[] decrypt(byte[] packet, int offset, int length)
                throws GeneralSecurityException {
            byte[] clear = new byte[length];
            int whole = length & ~15;
            if (whole > 0) {
                cipher.init(Cipher.DECRYPT_MODE, key, iv);
                cipher.doFinal(packet, offset, whole, clear, 0);
            }
            System.arraycopy(packet, offset + whole, clear, whole, length - whole);
            return clear;
        }
    }
}
