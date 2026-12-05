package tv.mooncast.receiver.protocol;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;

public final class OpenPhairPlaySessionKeysTest {
    private static final String[] INPUT_HASHES = {
            "a9ec7909eb46fc6c9336091c8b1dfd79dd7ec496a8b8195759a96fba2022e357",
            "3138bb9bc78df27c473ecfd1410f7bd45ebac1f59cf3ff9cfe4db77aab7aedd3",
            "02cfb84ca4d2662022ac476e8c0c2c06e093731b0cd335d76995b4d879620a0e",
            "6b5e2a99dc3ecda39e1de27f2a28659dbb3bd2d53d76521420fa33c8cfb8bc30",
            "9f962d9c5ed6e4d939115cbf0a6d31df2d51c7ee71d823b095b238db2a28f8cf",
            "565b4155e8305df01b063e8cbca2ead929f8ac9f81d358cc234854c2180dc2f8",
            "3138bb9bc78df27c473ecfd1410f7bd45ebac1f59cf3ff9cfe4db77aab7aedd3",
            "02cfb84ca4d2662022ac476e8c0c2c06e093731b0cd335d76995b4d879620a0e",
            "6b5e2a99dc3ecda39e1de27f2a28659dbb3bd2d53d76521420fa33c8cfb8bc30",
            "0bafec5c751f84b55e3d806dd3865a653cb6473eac21de844c89262b6d2b6572"
    };
    private static final String[] OUTPUTS = {
            "4fbd82dbfc2ccd1f680afdcd7257a32e",
            "23105673d1416347273142aa30183cab",
            "c7ed813796b5805992f4b34fcf2c7294",
            "609cf51ef2e20115f02f1663fcbb6266",
            "c17a760998a7df0c0570e072ed91edb9",
            "b771f998428e6d80e72326b87889e081",
            "23105673d1416347273142aa30183cab",
            "c7ed813796b5805992f4b34fcf2c7294",
            "609cf51ef2e20115f02f1663fcbb6266",
            "6fa1a68dedf9046e74e5e338c8acfc78"
    };
    private static final String[] SECOND_OUTPUTS = {
            "8ae30ed55c7bcc41361b2a66f665fe10",
            "188ca973d2ce4a084854af9ad9a98f82",
            "2147370f9c1b38af0b3612d0704363cf",
            "609cf51ef2e20115f02f1663fcbb6266",
            "c17a760998a7df0c0570e072ed91edb9",
            "9f043077b7f9e0dd321f9aba5d98c0f7",
            "188ca973d2ce4a084854af9ad9a98f82",
            "2147370f9c1b38af0b3612d0704363cf",
            "609cf51ef2e20115f02f1663fcbb6266",
            "6fa1a68dedf9046e74e5e338c8acfc78"
    };

    @Test public void actualApkGCallsYieldBothObservedConsumerKeys() throws Exception {
        HexFormat hex = HexFormat.of();
        byte[] sender = new byte[128];
        sender[1] = 1;
        Arrays.fill(sender, 2, sender.length, (byte) 0x31);
        byte[] receiver = receiverSap();
        AtomicInteger called = new AtomicInteger();
        try (OpenPhairPlaySessionKeys.Result keys = OpenPhairPlaySessionKeys.derive(sender, receiver,
                block -> {
                    int index = called.getAndIncrement();
                    assertEquals(INPUT_HASHES[index], hex.formatHex(sha256(block)));
                    return hex.parseHex(OUTPUTS[index]);
                })) {
            assertEquals(10, called.get());
            assertArrayEquals(hex.parseHex("993c1453ef86555814c958aa90434478"),
                    keys.wrappingKey());
            assertArrayEquals(hex.parseHex("bf119e1dcccb6eb691dda87f98dee8c9026fbe4d"),
                    keys.descriptorKey());
        }
    }

    @Test public void secondApkExchangeHasDifferentConsumerKeys() {
        HexFormat hex = HexFormat.of();
        byte[] sender = new byte[128];
        sender[1] = 1;
        Arrays.fill(sender, 2, sender.length, (byte) 0x42);
        AtomicInteger called = new AtomicInteger();
        try (OpenPhairPlaySessionKeys.Result keys = OpenPhairPlaySessionKeys.derive(sender, receiverSap(),
                ignored -> hex.parseHex(SECOND_OUTPUTS[called.getAndIncrement()]))) {
            assertEquals(10, called.get());
            assertArrayEquals(hex.parseHex("119734ed5017d89e3b72667e11a4d574"),
                    keys.wrappingKey());
            assertArrayEquals(hex.parseHex("f149c51504dcb0a17a01a626b510e8c4adf46f6f"),
                    keys.descriptorKey());
        }
    }

    @Test public void originalHashDerivesBothObservedConsumerKeys() {
        HexFormat hex = HexFormat.of();
        for (int exchange = 0; exchange < 2; exchange++) {
            final int currentExchange = exchange;
            byte[] sender = new byte[128];
            sender[1] = 1;
            Arrays.fill(sender, 2, sender.length, (byte) (exchange == 0 ? 0x31 : 0x42));
            String[] expectedG = exchange == 0 ? OUTPUTS : SECOND_OUTPUTS;
            AtomicInteger calls = new AtomicInteger();
            try (OpenPhairPlaySessionKeys.Result keys = OpenPhairPlaySessionKeys.derive(
                    sender, receiverSap(), block -> {
                        int call = calls.getAndIncrement();
                        byte[] actual = OpenPhairPlaySapHash.hash(block);
                        assertArrayEquals("exchange " + currentExchange + " G call " + call,
                                hex.parseHex(expectedG[call]), actual);
                        return actual;
                    })) {
                assertEquals(10, calls.get());
                assertArrayEquals(hex.parseHex(exchange == 0
                        ? "993c1453ef86555814c958aa90434478"
                        : "119734ed5017d89e3b72667e11a4d574"), keys.wrappingKey());
                assertArrayEquals(hex.parseHex(exchange == 0
                        ? "bf119e1dcccb6eb691dda87f98dee8c9026fbe4d"
                        : "f149c51504dcb0a17a01a626b510e8c4adf46f6f"),
                        keys.descriptorKey());
            }
        }
    }

    private static byte[] receiverSap() {
        return HexFormat.of().parseHex(
                "0001cc342a5e5b1a6773c20e21b8224df862481864ef810aae2e3703c8819c"
                + "23539de5f5d749bc5b7a266c496283ce7f03937ae1f616de0c15ff338cca"
                + "ffb09eaabbe40f5d5f558fb97f1731f8f7da60a0ec6579c33ea98312c3b6"
                + "7135a6694ff82305d9ba5c615fa254d2b1834583cee42d4426c835a7a5f6c"
                + "8421c0da3f1c7");
    }

    @Test public void rejectsIncompleteGOutput() {
        assertThrows(IllegalArgumentException.class,
                () -> OpenPhairPlaySessionKeys.derive(new byte[128], new byte[128],
                        ignored -> new byte[15]));
    }

    @Test public void hashFailureErasesItsInputBlock() {
        byte[][] observed = new byte[1][];
        assertThrows(IllegalStateException.class,
                () -> OpenPhairPlaySessionKeys.derive(new byte[128], new byte[128],
                        block -> {
                            observed[0] = block;
                            throw new IllegalStateException("Synthetic G failure");
                        }));
        assertArrayEquals(new byte[64], observed[0]);
    }

    private static byte[] sha256(byte[] bytes) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(bytes);
        } catch (Exception unavailable) {
            throw new AssertionError(unavailable);
        }
    }
}
