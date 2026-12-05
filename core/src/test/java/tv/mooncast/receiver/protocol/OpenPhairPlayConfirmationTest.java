package tv.mooncast.receiver.protocol;

import static org.junit.Assert.assertArrayEquals;

import java.util.HexFormat;
import org.junit.Test;

public final class OpenPhairPlayConfirmationTest {
    @Test public void twoAcceptedApkConfirmations() {
        HexFormat hex = HexFormat.of();
        assertArrayEquals(hex.parseHex("5420cb47c1dd9634e969e1f84b3643156b736eca"),
                OpenPhairPlayConfirmation.compute(hex.parseHex(
                        "bf119e1dcccb6eb691dda87f98dee8c9026fbe4d")));
        assertArrayEquals(hex.parseHex("20371736f7d985574990f5eb419fd6f6c4ed3f07"),
                OpenPhairPlayConfirmation.compute(hex.parseHex(
                        "f149c51504dcb0a17a01a626b510e8c4adf46f6f")));
    }
}
