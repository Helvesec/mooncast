package tv.mooncast.receiver.protocol;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;

/**
 * One whole pairing by code against values computed outside this project. The sender's half
 * of every other test is made with the classes the receiver uses, and so only shows that
 * they agree with each other. Here the sender's messages and the receiver's expected answers
 * are constants, computed by a program that uses nothing of the project: the Python standard
 * library for SHA-1, SHA-512 and the modular powers, and an AES-GCM written from FIPS 197
 * and NIST SP 800-38D, checked first against the vectors those publish. The formulas are
 * those of RFC 5054 and RFC 2945, and for what follows the proof the supposed ones of
 * {@link PinPairingKeys}: the vector fixes the calculation, it does not confirm the shape.
 *
 * <p>Fixed: the code 4071, the name 0123456789ABCDEF, the salt 10..1f, the receiver's
 * secret 20..3f, the sender's secret 40..5f, and for the keys the public keys of the first
 * two test vectors of RFC 8032.
 */
public final class PinPairingVectorTest {
    private static final String CODE = "4071";
    private static final String USER = "0123456789ABCDEF";
    /** The private seed of test 1 of RFC 8032 section 7.1, and the public key it gives. */
    private static final String RECEIVER_SEED =
            "9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60";
    private static final String RECEIVER_KEY =
            "d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a";
    /** The public key of test 2 of RFC 8032 section 7.1. */
    private static final String SENDER_KEY =
            "3d4017c3e843895a92b70aa74d1b7ebc9c982ccf2ec4968cc0cd55f12af4660c";

    private static final String RECEIVER_PUBLIC_VALUE =
            "4ebb3991d2bd6c1073804414636b61975a7089958a4e8077ac772c35afafd73b"
            + "a845e6bb3a4a3061394722f9cbc3ee8cb09138500df398d2ed5ea7b3dfa12040"
            + "1deb838bf0fe23d5bab08a877062427a4621eda0a33e84acc79559b516ed4912"
            + "ce9922fd74b8a8713bedfda42b84db2f0f572a9b7389370dd89333591b5f4aac"
            + "26c2a882a44a870d85153bf90a153c4b3d48a57136eaccb39bc8d0e371cf42e1"
            + "1fde13b24185381dea4860c93e963572568f910476757ee77eb4391353ae9722"
            + "5eebc7980a6e7f9ec3a19c87c11d62a3ceb468a14f688a8deb26504684f2408a"
            + "c877f9efee76b6c90da0addcf48207a990fb937ddc17877b405521c0a9999b22";
    private static final String SENDER_PUBLIC_VALUE =
            "937c7b0538da06d03f23cdbc517a103be9e9bcc12d10ff4739a6d2ad4bf4659d"
            + "15a34d340b4ebfff7004fbc2eed5572552bd03e4fdfc3be08cbf9156eff56637"
            + "34e1a012a2a155e09259571d4f4541211480155063258c3861a98625b843d775"
            + "206031fa1aa00d919ea734c984ac067654baca3007677125bcb4b187979306a5"
            + "24c6b231a665dec628a7a03cd4cf4078e794a3d76b9f9134523adbf66393ec43"
            + "49b38888d198159b7200abdb1383870fced29e72c8a79f04bab0cd39d5dc1bad"
            + "e5ee28b627f22ef6078f72be3b583e799ac199bb6c7fd411debd53ceb120f5c5"
            + "8c14ec4b58d5b26a6fb2c906d4f10ebc1acbd92793a4c86e341cafbf6bfa41f1";
    private static final String SENDER_PROOF = "358b04ae8f2433819f08dd23a6da4b4c42f5901d";
    private static final String RECEIVER_PROOF = "4812746ef6ff5c02387b89b5a0f9ef7bfbc6c6c1";
    private static final String SENDER_SEALED_KEY =
            "939af3bd07f293d8c8cf4d4730a6fcc1d61308088457e7ebc0f67de70dabf2ff";
    private static final String SENDER_TAG = "83af5a36ff9aa171592c206e2233cc79";
    private static final String RECEIVER_SEALED_KEY =
            "8a31bb54fcbb5803288adea8adf00073ff52cffb746a09aec644a4c8ec8eb43a";
    private static final String RECEIVER_TAG = "8eda5f081ecbadd65de93135e802fe92";

    @Test public void aWholeExchangeGivesTheValuesComputedOutsideTheProject() throws Exception {
        LegacyPairingIdentity identity = LegacyPairingIdentity.fromPrivateSeed(hex(RECEIVER_SEED));
        assertArrayEquals(hex(RECEIVER_KEY), identity.publicKey());
        PairedSenders paired = PairedSenders.inMemory();
        List<String> log = new ArrayList<>();
        Screen screen = new Screen();
        // What the receiver draws, in the order it draws it: the code, the salt, its secret.
        Scripted random = new Scripted(Integer.parseInt(CODE), range(0x10, 16), range(0x20, 32));
        Object connection = new Object();
        try (PinPairingDesk desk = new PinPairingDesk(identity, paired, screen,
                PairingClock.SYSTEM, random, log::add)) {
            desk.showCode(connection);
            assertEquals(CODE, screen.code);

            Map<String, Object> begin = new LinkedHashMap<>();
            begin.put("method", "pin");
            begin.put("user", USER);
            Map<String, Object> challenge = BplistCodec.readDictionary(
                    desk.accept(connection, BplistCodec.write(begin)));
            assertArrayEquals(range(0x10, 16), (byte[]) challenge.get("salt"));
            assertArrayEquals(hex(RECEIVER_PUBLIC_VALUE), (byte[]) challenge.get("pk"));

            Map<String, Object> prove = new LinkedHashMap<>();
            prove.put("pk", hex(SENDER_PUBLIC_VALUE));
            prove.put("proof", hex(SENDER_PROOF));
            Map<String, Object> proved = BplistCodec.readDictionary(
                    desk.accept(connection, BplistCodec.write(prove)));
            assertArrayEquals(hex(RECEIVER_PROOF), (byte[]) proved.get("proof"));
            assertNull(screen.code);
            assertTrue(log.toString(), log.contains(
                    "Code pairing: the code was proved (counted key, generator unpadded)"));

            Map<String, Object> handOver = new LinkedHashMap<>();
            handOver.put("epk", hex(SENDER_SEALED_KEY));
            handOver.put("authTag", hex(SENDER_TAG));
            Map<String, Object> handedOver = BplistCodec.readDictionary(
                    desk.accept(connection, BplistCodec.write(handOver)));
            assertArrayEquals(hex(RECEIVER_SEALED_KEY), (byte[]) handedOver.get("epk"));
            assertArrayEquals(hex(RECEIVER_TAG), (byte[]) handedOver.get("authTag"));
            assertTrue("the sender is remembered by the key it sealed",
                    paired.contains(hex(SENDER_KEY)));
        }
        assertTrue("everything scripted was drawn", random.bytes.isEmpty());
    }

    private static byte[] range(int first, int count) {
        byte[] bytes = new byte[count];
        for (int i = 0; i < count; i++) bytes[i] = (byte) (first + i);
        return bytes;
    }

    private static byte[] hex(String text) {
        byte[] bytes = new byte[text.length() / 2];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (byte) Integer.parseInt(text.substring(2 * i, 2 * i + 2), 16);
        }
        return bytes;
    }

    private static final class Screen implements PairingCodeListener {
        volatile String code;

        @Override public void onCodeShown(String shown) { code = shown; }

        @Override public void onCodeHidden() { code = null; }
    }

    /** Gives the receiver the numbers the vector was computed with, in place of chance. */
    private static final class Scripted extends SecureRandom {
        private final int code;
        final Deque<byte[]> bytes = new ArrayDeque<>();

        Scripted(int code, byte[]... draws) {
            this.code = code;
            for (byte[] draw : draws) bytes.add(draw);
        }

        @Override public int nextInt(int bound) {
            return code;
        }

        @Override public void nextBytes(byte[] filled) {
            byte[] next = bytes.remove();
            assertEquals(next.length, filled.length);
            System.arraycopy(next, 0, filled, 0, next.length);
        }
    }
}
