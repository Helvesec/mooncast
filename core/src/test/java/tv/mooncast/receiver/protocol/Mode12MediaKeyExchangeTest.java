package tv.mooncast.receiver.protocol;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertThrows;

import java.security.GeneralSecurityException;
import java.util.HexFormat;
import org.junit.Test;

/** Distinct-sender direct-helper exchanges for the two remaining measured selectors. */
public final class Mode12MediaKeyExchangeTest {
    private static final HexFormat HEX = HexFormat.of();
    private static final byte[] MODE1_M1 = hex("46504c590301010000000004020001bb");
    private static final byte[] MODE1_M2 = hex(
            "46504c5903010200000000820201"
            + "cf32a25714b2524f8aa0ad7af164e37bcf4424e200047efc0ad67afcd95ded1c"
            + "2730bb591b962ed63a9c4ded88ba8fc78de64d91ccfd5c7b56da88e31f5cceaf"
            + "c7431995a01665a54e1939d25b94db64b9e45d8d063e1e6af07e9656162b0efa"
            + "404275ea5a44d9591c7256b9fbe6513898b80227721988571650942ad946688a");
    private static final byte[] MODE1_M3 = hex(
            "46504c590301030000000098018f1a9c30a5b8daa5e800b9f35b73fe9035e698"
            + "193af8ee8633ca3e11f4f73b39239b9b7a526e8577cc6ff5ec6e0591f6ae78d7"
            + "ff44c5040fb1e836025248c44259179cf78e31828f0d160936dfb0244400c144"
            + "f0aa13e666851ced8f4bccfab69750d7a914f27b37267241a3489ed5ed3a8e53"
            + "e4b50d64ed6f1c9a86b1dd6e4ad56a19dc69a77eb8188d4fec9f7def87008d00"
            + "f79cb1da");
    private static final byte[] MODE1_M4 = hex(
            "46504c590301040000000014dc69a77eb8188d4fec9f7def87008d00f79cb1da");
    private static final byte[] MODE1_EKEY = hex(
            "46504c59010201000000003c00000000c3c3c3c3c3c3c3c3c3c3c3c3c3c3c3c3"
            + "00000010196ff032cf6212dc444c40a4c6f1eacfed2550619eaf5dcae64d2df7"
            + "e9250db94dbdfe2e");
    private static final byte[] MODE1_KEY = hex("0102030405060708090a0b0c0d0e0f10");

    private static final byte[] MODE2_M1 = hex("46504c590301010000000004020002bb");
    private static final byte[] MODE2_M2 = hex(
            "46504c5903010200000000820202"
            + "c169a352eeed35b18cdd9c58d64f16c1519a89eb5317bd0d4336cd68f638ff9d"
            + "016a5b52b7fa9216b2b65482c78444118121a2c7fed83db7119e9182aad7d18c"
            + "7063e2a457555910af9e0efc76347d164043807f581ee4fbe42ca9dedc1b5eb2"
            + "a3aa3d2ecd59e7eee70b3629f22afd161d877353ddb99adc8e07006e56f850ce");
    private static final byte[] MODE2_M3 = hex(
            "46504c590301030000000098028f1a9c9e6a1489ef235fd2ce047e97ef43088d"
            + "09a7ff65a2cb4b8c07899108379cd38be8d33182f22b67a8f5dde43ed3d691f1"
            + "3e08a557e618da3cb0776dfee5840503f90fcb8302fda1ae5aceb47af1ae3426"
            + "28e4a28b8adb850193ec46f8c0bb2558b675ff1ea0f0353c484966a909b43d56"
            + "51ead9684eec718b3c420c888a900153b7a9878cb0237fd345f1aab731a6c28b"
            + "3c1c4c9f");
    private static final byte[] MODE2_M4 = hex(
            "46504c590301040000000014b7a9878cb0237fd345f1aab731a6c28b3c1c4c9f");
    private static final byte[] MODE2_EKEY = hex(
            "46504c59010201000000003c000000005c5c5c5c5c5c5c5c5c5c5c5c5c5c5c5c"
            + "00000010e24814a35531ce9c950ce4c53f34adf1243ecb58d9ce068a2f609a33"
            + "9ba3957e36a8f16c");
    private static final byte[] MODE2_KEY = hex("a0a1a2a3a4a5a6a7a8a9aaabacadaeaf");

    @Test public void bothDistinctSenderExchangesMatchDirectHelper() throws Exception {
        acceptedExchange(MODE1_M1, MODE1_M2, MODE1_M3, MODE1_M4,
                MODE1_EKEY, MODE1_KEY);
        acceptedExchange(MODE2_M1, MODE2_M2, MODE2_M3, MODE2_M4,
                MODE2_EKEY, MODE2_KEY);
    }

    @Test public void bothSelectorsRejectBadConfirmationAndMediaTag() throws Exception {
        rejectsBadConfirmationAndTag(MODE1_M1, MODE1_M3, MODE1_EKEY);
        rejectsBadConfirmationAndTag(MODE2_M1, MODE2_M3, MODE2_EKEY);
    }

    @Test public void crossSelectorAndInvalidStartCloseExchange() throws Exception {
        try (OpenPhairPlayMediaKeyExchange exchange = new OpenPhairPlayMediaKeyExchange()) {
            exchange.acceptFpSetup(MODE1_M1);
            assertThrows(GeneralSecurityException.class,
                    () -> exchange.acceptFpSetup(MODE2_M1));
            assertThrows(GeneralSecurityException.class,
                    () -> exchange.acceptFpSetup(MODE1_M3));
        }
        try (OpenPhairPlayMediaKeyExchange exchange = new OpenPhairPlayMediaKeyExchange()) {
            exchange.acceptFpSetup(MODE1_M1);
            assertThrows(GeneralSecurityException.class,
                    () -> exchange.acceptFpSetup(MODE2_M3));
            assertThrows(GeneralSecurityException.class,
                    () -> exchange.acceptFpSetup(MODE1_M3));
        }
        for (int invalid : new int[] {4, 255}) {
            byte[] m1 = MODE1_M1.clone();
            m1[14] = (byte) invalid;
            try (OpenPhairPlayMediaKeyExchange exchange = new OpenPhairPlayMediaKeyExchange()) {
                assertThrows(GeneralSecurityException.class,
                        () -> exchange.acceptFpSetup(m1));
            }
        }
        byte[] shortM1 = new byte[15];
        System.arraycopy(MODE1_M1, 0, shortM1, 0, shortM1.length);
        byte[] badMagic = MODE1_M1.clone();
        badMagic[0] ^= 1;
        for (byte[] invalid : new byte[][] {shortM1, badMagic}) {
            try (OpenPhairPlayMediaKeyExchange exchange = new OpenPhairPlayMediaKeyExchange()) {
                assertThrows(GeneralSecurityException.class,
                        () -> exchange.acceptFpSetup(invalid));
                assertThrows(GeneralSecurityException.class,
                        () -> exchange.acceptFpSetup(MODE1_M1));
            }
        }
    }

    private static void acceptedExchange(byte[] m1, byte[] m2, byte[] m3,
            byte[] m4, byte[] ekey, byte[] rawKey) throws Exception {
        try (OpenPhairPlayMediaKeyExchange exchange = new OpenPhairPlayMediaKeyExchange()) {
            assertArrayEquals(m2, exchange.acceptFpSetup(m1));
            assertArrayEquals(m2, exchange.acceptFpSetup(m1));
            assertArrayEquals(m4, exchange.acceptFpSetup(m3));
            assertArrayEquals(m4, exchange.acceptFpSetup(m3));
            assertArrayEquals(rawKey, exchange.unwrapMediaKey(ekey));
            assertThrows(GeneralSecurityException.class,
                    () -> exchange.unwrapMediaKey(ekey));
        }
    }

    private static void rejectsBadConfirmationAndTag(byte[] m1, byte[] m3,
            byte[] ekey) throws Exception {
        try (OpenPhairPlayMediaKeyExchange exchange = new OpenPhairPlayMediaKeyExchange()) {
            exchange.acceptFpSetup(m1);
            byte[] changed = m3.clone();
            changed[changed.length - 1] ^= 1;
            assertThrows(GeneralSecurityException.class,
                    () -> exchange.acceptFpSetup(changed));
            assertThrows(GeneralSecurityException.class,
                    () -> exchange.acceptFpSetup(m3));
        }
        try (OpenPhairPlayMediaKeyExchange exchange = new OpenPhairPlayMediaKeyExchange()) {
            exchange.acceptFpSetup(m1);
            exchange.acceptFpSetup(m3);
            byte[] changed = ekey.clone();
            changed[55] ^= 1;
            assertThrows(GeneralSecurityException.class,
                    () -> exchange.unwrapMediaKey(changed));
            assertThrows(GeneralSecurityException.class,
                    () -> exchange.unwrapMediaKey(ekey));
        }
    }

    private static byte[] hex(String value) {
        return HEX.parseHex(value);
    }
}
