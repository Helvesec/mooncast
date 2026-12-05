package tv.mooncast.receiver.protocol;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.UUID;
import org.junit.Test;

public final class AirPlayPublicIdentityTest {
    @Test public void stableFieldsAndDefensivePublicKey() {
        byte[] key = new byte[32];
        key[0] = (byte) 0xa5;
        key[31] = 7;
        AirPlayPublicIdentity identity = new AirPlayPublicIdentity(key);
        key[0] = 0;

        assertEquals(64, identity.publicKeyHex().length());
        assertTrue(identity.publicKeyHex().matches("[0-9A-F]{64}"));
        assertEquals("A5", identity.publicKeyHex().substring(0, 2));
        assertEquals(17, identity.deviceId().length());
        assertTrue(identity.deviceId().matches("([0-9A-F]{2}:){5}[0-9A-F]{2}"));
        int first = Integer.parseInt(identity.deviceId().substring(0, 2), 16);
        assertEquals(0x02, first & 0x03); // unicast and locally administered
        UUID pairing = UUID.fromString(identity.pairingId());
        assertEquals(identity.pairingId(), pairing.toString());
        assertEquals(4, pairing.version());
        assertEquals(2, pairing.variant());
        assertTrue(identity.pairingId().matches(
                "[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}"));

        byte[] fetched = identity.publicKey();
        fetched[0] = 0;
        assertEquals((byte) 0xa5, identity.publicKey()[0]);
        assertArrayEquals(identity.publicKey(), new AirPlayPublicIdentity(identity.publicKey()).publicKey());
        assertEquals(identity.deviceId(), new AirPlayPublicIdentity(identity.publicKey()).deviceId());
        assertEquals(identity.pairingId(), new AirPlayPublicIdentity(identity.publicKey()).pairingId());
        assertEquals(identity.systemPairingId(),
                new AirPlayPublicIdentity(identity.publicKey()).systemPairingId());
        assertEquals(identity.groupId(),
                new AirPlayPublicIdentity(identity.publicKey()).groupId());
        assertNotEquals(identity.pairingId(), identity.systemPairingId());
        assertNotEquals(identity.pairingId(), identity.groupId());
        assertNotEquals(identity.systemPairingId(), identity.groupId());
        assertEquals(identity.groupId(), UUID.fromString(identity.groupId()).toString().toUpperCase());
    }

    @Test public void differentKeysChangeBothIdsAndInvalidKeysFail() {
        byte[] first = new byte[32];
        byte[] second = new byte[32];
        second[0] = 1;
        AirPlayPublicIdentity a = new AirPlayPublicIdentity(first);
        AirPlayPublicIdentity b = new AirPlayPublicIdentity(second);
        assertNotEquals(a.deviceId(), b.deviceId());
        assertNotEquals(a.pairingId(), b.pairingId());
        assertNotEquals(a.systemPairingId(), b.systemPairingId());
        assertNotEquals(a.groupId(), b.groupId());
        assertFalse(a.publicKeyHex().equals(b.publicKeyHex()));
        assertThrows(IllegalArgumentException.class, () -> new AirPlayPublicIdentity(null));
        assertThrows(IllegalArgumentException.class, () -> new AirPlayPublicIdentity(new byte[31]));
    }

    @Test public void domainSeparatedIdsMatchTheirPublishedVector() {
        byte[] key = new byte[32];
        for (int index = 0; index < key.length; index++) key[index] = (byte) index;
        AirPlayPublicIdentity identity = new AirPlayPublicIdentity(key);
        assertEquals("BA:33:C2:69:4D:B9", identity.deviceId());
        assertEquals("7067384c-3c97-49fa-82ea-0531e117e8e0", identity.pairingId());
        assertEquals("A829DD2D-D0A9-363E-BDDA-9E72AE7BB155",
                identity.systemPairingId());
        assertEquals("AA958265-E439-38B9-B9AD-A9A1ED2B81E9", identity.groupId());
    }
}
