package tv.mooncast.receiver.protocol;

import static org.junit.Assert.assertArrayEquals;

import java.util.HexFormat;
import org.junit.Test;

public final class OpenPhairPlayCompressionTest {
    @Test public void firstConfirmationMaskMatchesApkAcceptedExchange() {
        byte[] macKey = HexFormat.of().parseHex(
                "bf119e1dcccb6eb691dda87f98dee8c9026fbe4d");
        byte[] suffix = HexFormat.of().parseHex("57d8eecbdefbcf591c27a2cfbeb089");
        byte[] block = new byte[64];
        System.arraycopy(macKey, 0, block, 0, 20);
        block[20] = 0; // Bank zero.
        System.arraycopy(suffix, 0, block, 21, suffix.length);
        block[36] = (byte) 0x80;
        block[56] = 0x20;
        block[57] = 0x03;
        int[] state = OpenPhairPlayCompression.compress(
                new int[] {0x1d4a4587, 0x92f39fcc, 0x1d87d836, 0xcdc86697},
                block, OpenPhairPlayCompression.Mutation.SWAP);
        byte[] mask = new byte[16];
        for (int i = 0; i < state.length; i++) {
            OpenPhairPlayCompression.writeBigEndian(state[i], mask, i * 4);
        }
        assertArrayEquals(HexFormat.of().parseHex("3e5a2bbf66a34434aa8db3a028efe00e"), mask);
    }
}
