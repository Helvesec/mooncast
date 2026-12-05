package tv.mooncast.receiver.protocol;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertThrows;

import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.HexFormat;
import org.junit.Test;

public final class OpenPhairPlayMediaKeyExchangeTest {
    private static final HexFormat HEX = HexFormat.of();
    private static final byte[] M1 = HEX.parseHex("46504c590301010000000004020003bb");
    private static final byte[] M2 = HEX.parseHex(
            "46504c5903010200000000820203"
            + "9001e1727e0f57f9f5880db104a6257a23f5cfff1abbe1e93045251afb97e"
            + "b9fc0011ebe0f3a81df5b691d76acb2f7a5c708e3d328f56bb39dbde5f29"
            + "c8a17f481487e3ae863c678325422e6f78e166d18aa7fd636258bce28726f"
            + "661f738893ce44311e4be6c0535193e5ef72e8686233729c227d820c999445"
            + "d89246c8c359");
    private static final byte[] EKEY = HEX.parseHex(
            "46504c59010201000000003c00000000a5a5a5a5a5a5a5a5a5a5a5a5a5a5a5a5"
            + "0000001048f8fb001f9aca10d9561bc98f0c49dc38dfb21ad94e34d60623287e"
            + "7df6137b15e95b8d");
    private static final byte[] SECOND_EKEY = HEX.parseHex(
            "46504c59010201000000003c000000005a5a5a5a5a5a5a5a5a5a5a5a5a5a5a5a"
            + "000000108de29141c3b13781708682e4442a3b322be33c9acdece8e78f5f150db73"
            + "b814a531626f9");
    private static final byte[] FIRST_M3 = HEX.parseHex(
            "46504c590301030000000098038f1a9c0702896ec42fc4e183b3bd0231dc67629e"
            + "5afa0e94d13dc1c1dfb2704135fb899380df7276277b93a3e8147609f84dc51cd"
            + "122d4ab36a043855dddb1e0ca9157adaa0afe5d12566b9b49891e4e2c7ddc25"
            + "fb93da779d18851e6df06ed06962af25a8787292e5f5287775719f3b596cf9f5"
            + "b498af729260c5d8a448d77ffe3c6d5420cb47c1dd9634e969e1f84b3643156b"
            + "736eca");
    private static final byte[] SECOND_M3 = HEX.parseHex(
            "46504c590301030000000098038f1a9cef334e4a5e33069d62a15c66284dc2edd1"
            + "73efc47cc3c60fd047fded3a9c0c339e4d734fca4bf51d0dcc2a4c8dd328202a"
            + "dc8ec9364cf7489ebbe019291efdd4a5aba48506705a9a36e53e3f8a544b7c2c"
            + "dcb4310997409ac92e41a2b268ac852fce0556259ed8d249b0177b5538d4c5ff"
            + "ff932d7c4368f27f55309583500ce020371736f7d985574990f5eb419fd6f6c4ed"
            + "3f07");

    @Test public void twoActualApkConfirmationsAndFirstMediaKey() throws Exception {
        acceptedExchange((byte) 0x31, "5420cb47c1dd9634e969e1f84b3643156b736eca",
                FIRST_M3, EKEY, "202122232425262728292a2b2c2d2e2f");
        acceptedExchange((byte) 0x42, "20371736f7d985574990f5eb419fd6f6c4ed3f07",
                SECOND_M3, SECOND_EKEY, "404142434445464748494a4b4c4d4e4f");
    }

    @Test public void confirmationMutationAndOutOfOrderMessagesCloseExchange() throws Exception {
        try (OpenPhairPlayMediaKeyExchange exchange = new OpenPhairPlayMediaKeyExchange()) {
            assertThrows(GeneralSecurityException.class,
                    () -> exchange.acceptFpSetup(senderRecord((byte) 0x31,
                            "5420cb47c1dd9634e969e1f84b3643156b736eca")));
            assertThrows(GeneralSecurityException.class,
                    () -> exchange.acceptFpSetup(M1));
        }
        try (OpenPhairPlayMediaKeyExchange exchange = new OpenPhairPlayMediaKeyExchange()) {
            assertArrayEquals(M2, exchange.acceptFpSetup(M1));
            byte[] changed = senderRecord((byte) 0x31,
                    "5420cb47c1dd9634e969e1f84b3643156b736eca");
            changed[163] ^= 1;
            assertThrows(GeneralSecurityException.class,
                    () -> exchange.acceptFpSetup(changed));
            assertThrows(GeneralSecurityException.class,
                    () -> exchange.unwrapMediaKey(EKEY));
        }
    }

    @Test public void badEnvelopeCannotReleaseMediaKey() throws Exception {
        try (OpenPhairPlayMediaKeyExchange exchange = new OpenPhairPlayMediaKeyExchange()) {
            exchange.acceptFpSetup(M1);
            exchange.acceptFpSetup(senderRecord((byte) 0x31,
                    "5420cb47c1dd9634e969e1f84b3643156b736eca"));
            byte[] changed = EKEY.clone();
            changed[55] ^= 1;
            assertThrows(GeneralSecurityException.class,
                    () -> exchange.unwrapMediaKey(changed));
            assertThrows(GeneralSecurityException.class,
                    () -> exchange.unwrapMediaKey(EKEY));
        }
    }

    private static void acceptedExchange(byte senderFill, String confirmation,
            byte[] actualM3, byte[] envelope, String rawKey) throws Exception {
        try (OpenPhairPlayMediaKeyExchange exchange = new OpenPhairPlayMediaKeyExchange()) {
            assertArrayEquals(M2, exchange.acceptFpSetup(M1));
            assertArrayEquals(M2, exchange.acceptFpSetup(M1));
            byte[] expected = HEX.parseHex("46504c590301040000000014" + confirmation);
            assertArrayEquals(actualM3, senderRecord(senderFill, confirmation));
            assertArrayEquals(expected, exchange.acceptFpSetup(actualM3));
            assertArrayEquals(expected, exchange.acceptFpSetup(actualM3));
            assertArrayEquals(HEX.parseHex(rawKey), exchange.unwrapMediaKey(envelope));
            assertThrows(GeneralSecurityException.class,
                    () -> exchange.unwrapMediaKey(envelope));
        }
    }

    private static byte[] senderRecord(byte fill, String confirmation) {
        byte[] sender = new byte[128];
        sender[1] = 1;
        Arrays.fill(sender, 2, sender.length, fill);
        byte[] encrypted = OpenPhairPlayBlockTransform.encryptSap(sender);
        byte[] record = new byte[164];
        System.arraycopy(HEX.parseHex("46504c590301030000000098038f1a9c"),
                0, record, 0, 16);
        System.arraycopy(encrypted, 0, record, 16, 128);
        System.arraycopy(HEX.parseHex(confirmation), 0, record, 144, 20);
        Arrays.fill(sender, (byte) 0);
        Arrays.fill(encrypted, (byte) 0);
        return record;
    }
}
