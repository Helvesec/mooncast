package tv.mooncast.receiver.protocol;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.junit.Test;

public final class PinPairingKeysTest {
    private static final byte[] SESSION_KEY = new byte[40];

    static {
        for (int i = 0; i < SESSION_KEY.length; i++) SESSION_KEY[i] = (byte) (3 * i + 1);
    }

    @Test public void theSessionKeyIsTwoHashesOfTheSecretAndACount() throws Exception {
        byte[] secret = {1, 2, 3, 4, 5};
        byte[] key = PinPairingKeys.sessionKey(secret);
        MessageDigest sha = MessageDigest.getInstance("SHA-1");
        sha.update(secret);
        byte[] first = sha.digest(new byte[] {0, 0, 0, 0});
        sha.update(secret);
        byte[] second = sha.digest(new byte[] {0, 0, 0, 1});
        assertEquals(40, key.length);
        assertArrayEquals(first, Arrays.copyOf(key, 20));
        assertArrayEquals(second, Arrays.copyOfRange(key, 20, 40));
    }

    /** The seal is checked against the AES-GCM of the Java platform, keyed as the class says. */
    @Test public void theSealIsAesGcmUnderTheFirstSixteenBytesOfTwoSha512() throws Exception {
        byte[] plain = "an Ed25519 public key, 32 bytes!".getBytes(StandardCharsets.US_ASCII);
        assertEquals(32, plain.length);
        for (int step = 0; step <= 2; step++) {
            byte[] key = Arrays.copyOf(sha512("Pair-Setup-AES-Key", SESSION_KEY), 16);
            byte[] vector = Arrays.copyOf(sha512("Pair-Setup-AES-IV", SESSION_KEY), 16);
            vector[15] += (byte) step;
            Cipher platform = Cipher.getInstance("AES/GCM/NoPadding");
            platform.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"),
                    new GCMParameterSpec(128, vector));
            assertArrayEquals("step " + step, platform.doFinal(plain),
                    PinPairingKeys.seal(SESSION_KEY, step, plain));
        }
    }

    @Test public void whatWasSealedOpensOnlyUnderTheSameKeyStepAndTag() {
        byte[] plain = new byte[32];
        for (int i = 0; i < plain.length; i++) plain[i] = (byte) i;
        byte[] sealed = PinPairingKeys.seal(SESSION_KEY, 1, plain);
        assertEquals(48, sealed.length);
        byte[] body = Arrays.copyOf(sealed, 32);
        byte[] tag = Arrays.copyOfRange(sealed, 32, 48);
        assertFalse(Arrays.equals(plain, body));
        assertArrayEquals(plain, PinPairingKeys.open(SESSION_KEY, 1, body, tag));
        assertNull("another step", PinPairingKeys.open(SESSION_KEY, 2, body, tag));
        byte[] otherKey = SESSION_KEY.clone();
        otherKey[0] ^= 1;
        assertNull("another key", PinPairingKeys.open(otherKey, 1, body, tag));
        byte[] otherTag = tag.clone();
        otherTag[15] ^= 1;
        assertNull("another tag", PinPairingKeys.open(SESSION_KEY, 1, body, otherTag));
        byte[] otherBody = body.clone();
        otherBody[0] ^= 1;
        assertNull("another body", PinPairingKeys.open(SESSION_KEY, 1, otherBody, tag));
    }

    private static byte[] sha512(String label, byte[] key) throws Exception {
        MessageDigest sha = MessageDigest.getInstance("SHA-512");
        sha.update(label.getBytes(StandardCharsets.US_ASCII));
        return sha.digest(key);
    }
}
