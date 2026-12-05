package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Random;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.junit.Test;

public final class StreamKeysTest {
    private static final byte[] MEDIA_KEY = sequence(16, 0x10);
    private static final byte[] PAIR_SECRET = sequence(32, 0x80);

    @Test public void videoStreamIsOneCounterStreamAcrossPackets() throws Exception {
        long connection = 0x9c3a_55d1_0042_7ffeL;
        byte[] sessionKey = first16(MEDIA_KEY, PAIR_SECRET);
        byte[] id = Long.toUnsignedString(connection).getBytes(StandardCharsets.US_ASCII);
        byte[] clear = new byte[1000];
        new Random(1).nextBytes(clear);
        Cipher sender = Cipher.getInstance("AES/CTR/NoPadding");
        sender.init(Cipher.ENCRYPT_MODE,
                new SecretKeySpec(first16(ascii("AirPlayStreamKey"), id, sessionKey), "AES"),
                new IvParameterSpec(first16(ascii("AirPlayStreamIV"), id, sessionKey)));
        byte[] wire = sender.doFinal(clear);

        // Packets end anywhere, not on block boundaries; the key stream must carry on from
        // the exact byte where the previous packet stopped.
        Cipher receiver = new StreamKeys(MEDIA_KEY, PAIR_SECRET).videoCipher(connection);
        int[] packetSizes = {7, 33, 16, 1, 500, 443};
        int offset = 0;
        for (int size : packetSizes) {
            byte[] packet = Arrays.copyOfRange(wire, offset, offset + size);
            receiver.update(packet, 0, size, packet, 0);
            assertArrayEquals("packet at " + offset,
                    Arrays.copyOfRange(clear, offset, offset + size), packet);
            offset += size;
        }

        Cipher restarted = new StreamKeys(MEDIA_KEY, PAIR_SECRET).videoCipher(connection);
        byte[] tail = Arrays.copyOfRange(wire, 40, 80);
        restarted.update(tail, 0, tail.length, tail, 0);
        assertFalse("a stream read from its middle must not decrypt",
                Arrays.equals(Arrays.copyOfRange(clear, 40, 80), tail));
    }

    @Test public void videoKeyDependsOnTheConnectionIdentifier() throws Exception {
        StreamKeys keys = new StreamKeys(MEDIA_KEY, PAIR_SECRET);
        byte[] zeros = new byte[32];
        byte[] first = keys.videoCipher(1).update(zeros);
        byte[] second = keys.videoCipher(2).update(zeros);
        assertFalse(Arrays.equals(first, second));
        assertArrayEquals(first, keys.videoCipher(1).update(zeros));
    }

    @Test public void withoutPairVerifyTheMediaKeyIsTheSessionKey() throws Exception {
        byte[] id = ascii("77");
        Cipher expected = Cipher.getInstance("AES/CTR/NoPadding");
        expected.init(Cipher.ENCRYPT_MODE,
                new SecretKeySpec(first16(ascii("AirPlayStreamKey"), id, MEDIA_KEY), "AES"),
                new IvParameterSpec(first16(ascii("AirPlayStreamIV"), id, MEDIA_KEY)));
        byte[] zeros = new byte[48];
        assertArrayEquals(expected.doFinal(zeros),
                new StreamKeys(MEDIA_KEY, null).videoCipher(77).update(zeros));
    }

    @Test public void audioPacketIsCbcOverWholeBlocksWithAClearTail() throws Exception {
        byte[] vector = sequence(16, 0x40);
        byte[] sessionKey = first16(MEDIA_KEY, PAIR_SECRET);
        StreamKeys.AudioCipher cipher = new StreamKeys(MEDIA_KEY, PAIR_SECRET).audioCipher(vector);
        Random random = new Random(2);
        // Twice the same sizes: every packet starts again from the same vector.
        for (int length : new int[] {37, 37, 16, 15, 0, 1408, 1413}) {
            byte[] clear = new byte[length];
            random.nextBytes(clear);
            int whole = length & ~15;
            byte[] wire = new byte[3 + length];
            if (whole > 0) {
                Cipher sender = Cipher.getInstance("AES/CBC/NoPadding");
                sender.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(sessionKey, "AES"),
                        new IvParameterSpec(vector));
                sender.doFinal(clear, 0, whole, wire, 3);
            }
            System.arraycopy(clear, whole, wire, 3 + whole, length - whole);

            assertArrayEquals("packet of " + length + " bytes", clear,
                    cipher.decrypt(wire, 3, length));
        }
    }

    @Test public void keysOfTheWrongSizeAreRefused() throws Exception {
        assertThrows(GeneralSecurityException.class, () -> new StreamKeys(new byte[15], null));
        assertThrows(GeneralSecurityException.class, () -> new StreamKeys(new byte[32], null));
        StreamKeys keys = new StreamKeys(MEDIA_KEY, null);
        assertThrows(GeneralSecurityException.class, () -> keys.audioCipher(new byte[8]));
    }

    private static byte[] first16(byte[]... parts) throws GeneralSecurityException {
        MessageDigest sha = MessageDigest.getInstance("SHA-512");
        for (byte[] part : parts) sha.update(part);
        return Arrays.copyOf(sha.digest(), 16);
    }

    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] sequence(int length, int first) {
        byte[] bytes = new byte[length];
        for (int i = 0; i < length; i++) bytes[i] = (byte) (first + i);
        return bytes;
    }
}
