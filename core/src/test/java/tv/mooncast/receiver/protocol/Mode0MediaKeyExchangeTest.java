package tv.mooncast.receiver.protocol;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertThrows;

import java.security.GeneralSecurityException;
import java.util.HexFormat;
import org.junit.Test;

public final class Mode0MediaKeyExchangeTest {
    private static final HexFormat HEX = HexFormat.of();
    // Native Mac M1 and direct pinned-helper M2, M3, M4, and ekey observations.
    private static final byte[] M1 = HEX.parseHex("46504c590301010000000004020000bb");
    private static final byte[] M2 = HEX.parseHex(
            "46504c5903010200000000820200"
            + "0f9f3f9e0a2521dbdf312ab2bfb29e8d232b6376a8c818701d22ae93d82737f"
            + "eaf9db4fdf41c2dba9d1f49caaabf6591ac1f7bc6f7e0663d21afe01565953ea"
            + "b81f418ceed095adb7c3d0e254909a79831d49c3982973434facb42c63a1cd91"
            + "1a6fe941a8a6d4a743b46c3a7649e44c78955e49d8155009549c4e2f7a3f6d5ba");
    private static final byte[] M3 = HEX.parseHex(
            "46504c590301030000000098008f1a9c"
            + "44c2de74fccc942d9f1ee29ee1f9351dfe8e40b72dc6cba65e0159787e83fd4"
            + "ca517ee2a1fa15c6b325f47087baede795911eaa8400cc5bf10bee57bae0b2c3"
            + "eef2319a3c0f4c308a9c0de76da860c2305e653587cf48973d03fa7b77155c1"
            + "1ef7b31e52e824cd3390a85bce8996ccbb075ec652e08b76e9c3f5a67edf464"
            + "0a320371736f7d985574990f5eb419fd6f6c4ed3f07");
    private static final byte[] M4 = HEX.parseHex(
            "46504c59030104000000001420371736f7d985574990f5eb419fd6f6c4ed3f07");
    private static final byte[] EKEY = HEX.parseHex(
            "46504c59010201000000003c000000005a5a5a5a5a5a5a5a5a5a5a5a5a5a5a5a"
            + "000000108de29141c3b13781708682e4442a3b322be33c9acdece8e78f5f150d"
            + "b73b814a531626f9");

    @Test public void actualHelperExchangeWithIndependentSenderSap() throws Exception {
        try (OpenPhairPlayMediaKeyExchange exchange = new OpenPhairPlayMediaKeyExchange()) {
            assertArrayEquals(M2, exchange.acceptFpSetup(M1));
            assertArrayEquals(M2, exchange.acceptFpSetup(M1));
            assertArrayEquals(M4, exchange.acceptFpSetup(M3));
            assertArrayEquals(M4, exchange.acceptFpSetup(M3));
            assertArrayEquals(HEX.parseHex("404142434445464748494a4b4c4d4e4f"),
                    exchange.unwrapMediaKey(EKEY));
            assertThrows(GeneralSecurityException.class,
                    () -> exchange.unwrapMediaKey(EKEY));
        }
    }

    @Test public void tamperedConfirmationAndCrossModeStartCloseExchange() throws Exception {
        try (OpenPhairPlayMediaKeyExchange exchange = new OpenPhairPlayMediaKeyExchange()) {
            assertArrayEquals(M2, exchange.acceptFpSetup(M1));
            byte[] changed = M3.clone();
            changed[changed.length - 1] ^= 1;
            assertThrows(GeneralSecurityException.class,
                    () -> exchange.acceptFpSetup(changed));
            assertThrows(GeneralSecurityException.class,
                    () -> exchange.unwrapMediaKey(EKEY));
        }
        try (OpenPhairPlayMediaKeyExchange exchange = new OpenPhairPlayMediaKeyExchange()) {
            assertArrayEquals(M2, exchange.acceptFpSetup(M1));
            assertThrows(GeneralSecurityException.class,
                    () -> exchange.acceptFpSetup(
                            HEX.parseHex("46504c590301010000000004020003bb")));
            assertThrows(GeneralSecurityException.class,
                    () -> exchange.acceptFpSetup(M3));
        }
        try (OpenPhairPlayMediaKeyExchange exchange = new OpenPhairPlayMediaKeyExchange()) {
            assertArrayEquals(M2, exchange.acceptFpSetup(M1));
            byte[] crossMode = M3.clone();
            crossMode[12] = 3;
            assertThrows(GeneralSecurityException.class,
                    () -> exchange.acceptFpSetup(crossMode));
            assertThrows(GeneralSecurityException.class,
                    () -> exchange.acceptFpSetup(M3));
        }
    }
}
