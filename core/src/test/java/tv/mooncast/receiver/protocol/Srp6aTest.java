package tv.mooncast.receiver.protocol;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.math.BigInteger;
import org.junit.Test;

/** The test vectors of RFC 5054 appendix B, and the shapes RFC 2945 gives the rest. */
public final class Srp6aTest {
    private static final Srp6a.Group GROUP = Srp6a.Group.RFC5054_1024;
    private static final byte[] SALT = hex("BEB25379D1A8581EB5A727673A2441EE");
    private static final BigInteger A_PRIVATE = new BigInteger(
            "60975527035CF2AD1989806F0407210BC81EDC04E2762A56AFD529DDDA2D4393", 16);
    private static final BigInteger B_PRIVATE = new BigInteger(
            "E487CB59D31AC550471E81F00F6928E01DDA08E974A004F49E61F5D105284D20", 16);
    private static final BigInteger VERIFIER = new BigInteger(
            "7E273DE8696FFC4F4E337D05B4B375BEB0DDE1569E8FA00A9886D812"
            + "9BADA1F1822223CA1A605B530E379BA4729FDC59F105B4787E5186F5"
            + "C671085A1447B52A48CF1970B4FB6F8400BBF4CEBFBB168152E08AB5"
            + "EA53D15C1AFF87B2B9DA6E04E058AD51CC72BFC9033B564E26480D78"
            + "E955A5E29E7AB245DB2BE315E2099AFB", 16);
    private static final BigInteger A_PUBLIC = new BigInteger(
            "61D5E490F6F1B79547B0704C436F523DD0E560F0C64115BB72557EC4"
            + "4352E8903211C04692272D8B2D1A5358A2CF1B6E0BFCF99F921530EC"
            + "8E39356179EAE45E42BA92AEACED825171E1E8B9AF6D9C03E1327F44"
            + "BE087EF06530E69F66615261EEF54073CA11CF5858F0EDFDFE15EFEA"
            + "B349EF5D76988A3672FAC47B0769447B", 16);
    private static final BigInteger B_PUBLIC = new BigInteger(
            "BD0C61512C692C0CB6D041FA01BB152D4916A1E77AF46AE105393011"
            + "BAF38964DC46A0670DD125B95A981652236F99D9B681CBF87837EC99"
            + "6C6DA04453728610D0C6DDB58B318885D7D82C7F8DEB75CE7BD4FBAA"
            + "37089E6F9C6059F388838E7A00030B331EB76840910440B1B27AAEAE"
            + "EB4012B7D7665238A8E3FB004B117B58", 16);
    private static final BigInteger SECRET = new BigInteger(
            "B0DC82BABCF30674AE450C0287745E7990A3381F63B387AAF271A10D"
            + "233861E359B48220F7C4693C9AE12B0A6F67809F0876E2D013800D6C"
            + "41BB59B6D5979B5C00A172B4A2A5903A0BDCAF8A709585EB2AFAFA8F"
            + "3499B200210DCC1F10EB33943CD67FC88A2F39A4BE5BEC4EC0A3212D"
            + "C346D7E474B29EDE8A469FFECA686E5A", 16);

    @Test public void multiplierPrivateKeyAndVerifierMatchRfc5054() {
        assertEquals(new BigInteger("7556AA045AEF2CDD07ABAF0F665C3E818913186F", 16),
                Srp6a.multiplier(GROUP));
        BigInteger x = Srp6a.privateKey(SALT, "alice", "password123");
        assertEquals(new BigInteger("94B7555AABE9127CC58CCF4993DB6CF84D16C124", 16), x);
        assertEquals(VERIFIER, Srp6a.verifier(GROUP, x));
    }

    @Test public void publicValuesAndScramblerMatchRfc5054() {
        assertEquals(A_PUBLIC, Srp6a.clientPublic(GROUP, A_PRIVATE));
        assertEquals(B_PUBLIC, Srp6a.serverPublic(GROUP, VERIFIER, B_PRIVATE));
        assertEquals(new BigInteger("CE38B9593487DA98554ED47D70A7AE5F462EF019", 16),
                Srp6a.scrambler(GROUP, A_PUBLIC, B_PUBLIC));
    }

    @Test public void bothEndsFindThePremasterSecretOfRfc5054() {
        BigInteger u = Srp6a.scrambler(GROUP, A_PUBLIC, B_PUBLIC);
        BigInteger x = Srp6a.privateKey(SALT, "alice", "password123");
        assertEquals(SECRET, Srp6a.clientSecret(GROUP, B_PUBLIC, x, A_PRIVATE, u));
        assertEquals(SECRET, Srp6a.serverSecret(GROUP, A_PUBLIC, VERIFIER, u, B_PRIVATE));
    }

    @Test public void anotherPasswordGivesTheClientAnotherSecret() {
        BigInteger u = Srp6a.scrambler(GROUP, A_PUBLIC, B_PUBLIC);
        BigInteger x = Srp6a.privateKey(SALT, "alice", "password124");
        assertFalse(SECRET.equals(Srp6a.clientSecret(GROUP, B_PUBLIC, x, A_PRIVATE, u)));
    }

    @Test public void aPublicValueThatIsZeroModuloThePrimeIsRefused() {
        assertFalse(Srp6a.isUsable(GROUP, BigInteger.ZERO));
        assertFalse(Srp6a.isUsable(GROUP, GROUP.prime));
        assertFalse(Srp6a.isUsable(GROUP, GROUP.prime.shiftLeft(1)));
        assertTrue(Srp6a.isUsable(GROUP, A_PUBLIC));
    }

    @Test public void paddingReachesTheLengthOfThePrimeAndNeverCuts() {
        assertEquals(128, Srp6a.pad(GROUP, BigInteger.TWO).length);
        assertEquals(2, Srp6a.pad(GROUP, BigInteger.TWO)[127]);
        assertEquals(256, Srp6a.pad(Srp6a.Group.RFC5054_2048, BigInteger.ONE).length);
        assertArrayEquals(Srp6a.bytes(A_PUBLIC), Srp6a.pad(GROUP, A_PUBLIC));
        // A number whose top bit is set must not gain the sign byte BigInteger writes.
        assertEquals(128, Srp6a.bytes(B_PUBLIC).length);
    }

    /** RFC 2945 section 3.1, worked by hand on a secret of five bytes with a leading zero. */
    @Test public void interleavedKeyDropsLeadingZerosAndAnOddByteThenInterleavesTwoHashes() {
        byte[] key = Srp6a.interleavedKey(new byte[] {0, 9, 1, 2, 3, 4});
        // Zero removed, five bytes left, odd: the 9 goes. Even bytes 1,3; odd bytes 2,4.
        byte[] even = Srp6a.sha1(new byte[] {1, 3});
        byte[] odd = Srp6a.sha1(new byte[] {2, 4});
        assertEquals(40, key.length);
        for (int i = 0; i < 20; i++) {
            assertEquals(even[i], key[2 * i]);
            assertEquals(odd[i], key[2 * i + 1]);
        }
    }

    @Test public void proofsAreTheHashesOfRfc2945() {
        byte[] a = Srp6a.bytes(A_PUBLIC);
        byte[] b = Srp6a.bytes(B_PUBLIC);
        byte[] key = Srp6a.interleavedKey(Srp6a.bytes(SECRET));
        byte[] mixed = Srp6a.sha1(Srp6a.bytes(GROUP.prime));
        byte[] generator = Srp6a.sha1(new byte[] {2});
        for (int i = 0; i < 20; i++) mixed[i] ^= generator[i];
        byte[] expected = Srp6a.sha1(mixed, Srp6a.sha1("alice".getBytes()), SALT, a, b, key);
        byte[] proof = Srp6a.clientProof(GROUP, false, "alice", SALT, a, b, key);
        assertArrayEquals(expected, proof);
        assertFalse(java.util.Arrays.equals(proof,
                Srp6a.clientProof(GROUP, true, "alice", SALT, a, b, key)));
        assertArrayEquals(Srp6a.sha1(a, proof, key), Srp6a.serverProof(a, proof, key));
    }

    private static byte[] hex(String text) {
        byte[] bytes = new byte[text.length() / 2];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (byte) Integer.parseInt(text.substring(2 * i, 2 * i + 2), 16);
        }
        return bytes;
    }
}
