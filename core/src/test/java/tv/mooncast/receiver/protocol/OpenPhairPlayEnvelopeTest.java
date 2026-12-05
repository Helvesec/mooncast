package tv.mooncast.receiver.protocol;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertThrows;

import java.security.GeneralSecurityException;
import java.util.HexFormat;
import org.junit.Test;

public final class OpenPhairPlayEnvelopeTest {
    @Test public void actualApkAcceptedMediaKeyAndTagMutation() throws Exception {
        HexFormat hex = HexFormat.of();
        byte[] envelope = hex.parseHex(
                "46504c59010201000000003c00000000a5a5a5a5a5a5a5a5a5a5a5a5a5a5a5a5"
                + "0000001048f8fb001f9aca10d9561bc98f0c49dc38dfb21ad94e34d60623287e"
                + "7df6137b15e95b8d");
        byte[] wrapping = hex.parseHex("993c1453ef86555814c958aa90434478");
        byte[] descriptor = hex.parseHex("bf119e1dcccb6eb691dda87f98dee8c9026fbe4d");
        assertArrayEquals(hex.parseHex("202122232425262728292a2b2c2d2e2f"),
                OpenPhairPlayEnvelope.unwrap(envelope, wrapping, descriptor));
        envelope[55] ^= 1;
        assertThrows(GeneralSecurityException.class,
                () -> OpenPhairPlayEnvelope.unwrap(envelope, wrapping, descriptor));
    }

    @Test public void refusesUnsupportedLength() {
        assertThrows(GeneralSecurityException.class,
                () -> OpenPhairPlayEnvelope.unwrap(new byte[71], new byte[16], new byte[20]));
    }
}
