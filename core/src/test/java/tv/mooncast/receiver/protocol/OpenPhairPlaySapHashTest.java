package tv.mooncast.receiver.protocol;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertThrows;

import java.util.HexFormat;
import org.junit.Test;

/** Direct input/output vectors measured at the isolated APK G boundary. */
public final class OpenPhairPlaySapHashTest {
    private static final HexFormat HEX = HexFormat.of();

    @Test public void fiveIndependentNativeBoundaryVectors() {
        String[][] vectors = {
                { "00".repeat(64), "43c47c142dbc88badb51f54d3ff1e1ec" },
                { "03020100070605040b0a09080f0e0d0c13121110171615141b1a19181f1e1d1c"
                        + "23222120272625242b2a29282f2e2d2c33323130373635343b3a39383f3e3d3c",
                        "160018b00a9797d6d76b4a63ffdc84e1" },
                { "ff".repeat(64), "63a4497a24b707a249c808e787d446d1" },
                { "0000000100000000000000000000000000000000000000000000000000000000"
                        + "0000000000000000000000000000000000000000000000000000000000000000",
                        "9eb396d1891b975c68cda1dd07575bed" },
                { "0000000000000000000000000000000000000000000000000000000000000000"
                        + "0000000000000000000000000000000000000000000000000000000080000000",
                        "58eaaa4ba52644e058e9ca6936ca1fa2" }
        };
        for (String[] vector : vectors) {
            assertArrayEquals(HEX.parseHex(vector[1]), OpenPhairPlaySapHash.hash(HEX.parseHex(vector[0])));
        }
    }

    @Test public void onlyCompleteBlocksAreAccepted() {
        assertThrows(IllegalArgumentException.class, () -> OpenPhairPlaySapHash.hash(null));
        assertThrows(IllegalArgumentException.class, () -> OpenPhairPlaySapHash.hash(new byte[63]));
    }
}
