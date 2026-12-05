package tv.mooncast.receiver.protocol;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertThrows;

import java.util.HexFormat;
import org.junit.Test;

public final class OpenPhairPlayBlockTransformTest {
    // Receiver SAP and encrypted payload from two fresh runs of the pinned ARM32 helper.
    private static final byte[] RECEIVER_SAP = HexFormat.of().parseHex(
            "0001cc342a5e5b1a6773c20e21b8224df862481864ef810aae2e3703c8819c"
            + "23539de5f5d749bc5b7a266c496283ce7f03937ae1f616de0c15ff338cca"
            + "ffb09eaabbe40f5d5f558fb97f1731f8f7da60a0ec6579c33ea98312c3b6"
            + "7135a6694ff82305d9ba5c615fa254d2b1834583cee42d4426c835a7a5f6c"
            + "8421c0da3f1c7");
    private static final byte[] ENCRYPTED_SAP = HexFormat.of().parseHex(
            "9001e1727e0f57f9f5880db104a6257a23f5cfff1abbe1e93045251afb97e"
            + "b9fc0011ebe0f3a81df5b691d76acb2f7a5c708e3d328f56bb39dbde5f29"
            + "c8a17f481487e3ae863c678325422e6f78e166d18aa7fd636258bce28726f"
            + "661f738893ce44311e4be6c0535193e5ef72e8686233729c227d820c999445"
            + "d89246c8c359");
    private static final byte[] MODE0_ENCRYPTED_SAP = HexFormat.of().parseHex(
            "0f9f3f9e0a2521dbdf312ab2bfb29e8d232b6376a8c818701d22ae93d82737f"
            + "eaf9db4fdf41c2dba9d1f49caaabf6591ac1f7bc6f7e0663d21afe01565953ea"
            + "b81f418ceed095adb7c3d0e254909a79831d49c3982973434facb42c63a1cd91"
            + "1a6fe941a8a6d4a743b46c3a7649e44c78955e49d8155009549c4e2f7a3f6d5ba");
    private static final byte[] MODE1_ENCRYPTED_SAP = HexFormat.of().parseHex(
            "cf32a25714b2524f8aa0ad7af164e37bcf4424e200047efc0ad67afcd95ded1c"
            + "2730bb591b962ed63a9c4ded88ba8fc78de64d91ccfd5c7b56da88e31f5cceaf"
            + "c7431995a01665a54e1939d25b94db64b9e45d8d063e1e6af07e9656162b0efa"
            + "404275ea5a44d9591c7256b9fbe6513898b80227721988571650942ad946688a");
    private static final byte[] MODE2_ENCRYPTED_SAP = HexFormat.of().parseHex(
            "c169a352eeed35b18cdd9c58d64f16c1519a89eb5317bd0d4336cd68f638ff9d"
            + "016a5b52b7fa9216b2b65482c78444118121a2c7fed83db7119e9182aad7d18c"
            + "7063e2a457555910af9e0efc76347d164043807f581ee4fbe42ca9dedc1b5eb2"
            + "a3aa3d2ecd59e7eee70b3629f22afd161d877353ddb99adc8e07006e56f850ce");

    @Test public void actualApkSapRoundTrip() {
        assertArrayEquals(RECEIVER_SAP, OpenPhairPlayBlockTransform.decryptSap(ENCRYPTED_SAP));
        assertArrayEquals(ENCRYPTED_SAP, OpenPhairPlayBlockTransform.encryptSap(RECEIVER_SAP));
    }

    @Test public void actualMode0ApkSapRoundTrip() {
        assertArrayEquals(RECEIVER_SAP,
                OpenPhairPlayBlockTransform.decryptSap(MODE0_ENCRYPTED_SAP, 0));
        assertArrayEquals(MODE0_ENCRYPTED_SAP,
                OpenPhairPlayBlockTransform.encryptSap(RECEIVER_SAP, 0));
    }

    @Test public void actualMode1AndMode2ApkSapRoundTrip() {
        assertArrayEquals(RECEIVER_SAP,
                OpenPhairPlayBlockTransform.decryptSap(MODE1_ENCRYPTED_SAP, 1));
        assertArrayEquals(MODE1_ENCRYPTED_SAP,
                OpenPhairPlayBlockTransform.encryptSap(RECEIVER_SAP, 1));
        assertArrayEquals(RECEIVER_SAP,
                OpenPhairPlayBlockTransform.decryptSap(MODE2_ENCRYPTED_SAP, 2));
        assertArrayEquals(MODE2_ENCRYPTED_SAP,
                OpenPhairPlayBlockTransform.encryptSap(RECEIVER_SAP, 2));
    }

    @Test public void rejectsPartialSap() {
        assertThrows(IllegalArgumentException.class,
                () -> OpenPhairPlayBlockTransform.decryptSap(new byte[127]));
        assertThrows(IllegalArgumentException.class,
                () -> OpenPhairPlayBlockTransform.decryptSap(ENCRYPTED_SAP, -1));
        assertThrows(IllegalArgumentException.class,
                () -> OpenPhairPlayBlockTransform.decryptSap(ENCRYPTED_SAP, 4));
    }
}
