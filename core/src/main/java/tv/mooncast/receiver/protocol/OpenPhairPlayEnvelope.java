package tv.mooncast.receiver.protocol;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Authenticated inverse of one 72-byte legacy media-key envelope. */
final class OpenPhairPlayEnvelope {
    private static final byte[] PREFIX = {
            0x46, 0x50, 0x4c, 0x59, 0x01, 0x02, 0x01, 0,
            0, 0, 0, 0x3c, 0, 0, 0, 0
    };

    private OpenPhairPlayEnvelope() { }

    static byte[] unwrap(byte[] envelope, byte[] wrappingKey, byte[] descriptorKey)
            throws GeneralSecurityException {
        if (envelope == null || envelope.length != 72 || wrappingKey == null
                || wrappingKey.length != 16 || descriptorKey == null
                || descriptorKey.length != 20) {
            throw new GeneralSecurityException("Invalid media-key envelope");
        }
        byte[] header = Arrays.copyOfRange(envelope, 0, 16);
        boolean validHeader = MessageDigest.isEqual(PREFIX, header)
                && envelope[32] == 0 && envelope[33] == 0
                && envelope[34] == 0 && envelope[35] == 16;
        Arrays.fill(header, (byte) 0);
        if (!validHeader) throw new GeneralSecurityException("Invalid media-key envelope");

        byte[] transformed = Arrays.copyOfRange(envelope, 56, 72);
        byte[] clear = null;
        byte[] computed = null;
        byte[] claimed = Arrays.copyOfRange(envelope, 36, 56);
        byte[] input = new byte[52];
        try {
            Cipher cipher = Cipher.getInstance("AES/ECB/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(wrappingKey, "AES"));
            clear = cipher.doFinal(transformed);
            for (int i = 0; i < clear.length; i++) clear[i] ^= envelope[16 + i];
            System.arraycopy(envelope, 0, input, 0, 36);
            System.arraycopy(clear, 0, input, 36, 16);
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(descriptorKey, "HmacSHA1"));
            computed = mac.doFinal(input);
            if (!MessageDigest.isEqual(claimed, computed)) {
                throw new GeneralSecurityException("Media-key authentication failed");
            }
            byte[] result = clear;
            clear = null;
            return result;
        } finally {
            Arrays.fill(transformed, (byte) 0);
            Arrays.fill(claimed, (byte) 0);
            Arrays.fill(input, (byte) 0);
            if (computed != null) Arrays.fill(computed, (byte) 0);
            if (clear != null) Arrays.fill(clear, (byte) 0);
        }
    }
}
