package tv.mooncast.receiver.protocol;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Locale;
import java.util.UUID;

/** Public, stable discovery fields derived from this installation's Ed25519 public key. */
public final class AirPlayPublicIdentity {
    private static final byte[] DEVICE_DOMAIN =
            "MoonCast AirPlay device ID v1".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] PAIRING_DOMAIN =
            "MoonCast AirPlay pairing ID v4".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] SYSTEM_PAIRING_DOMAIN =
            "MoonCast AirPlay diagnostic system pairing ID v1".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] GROUP_DOMAIN =
            "MoonCast AirPlay diagnostic group ID v1".getBytes(StandardCharsets.US_ASCII);
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    private final byte[] publicKey;
    private final String publicKeyHex;
    private final String pairingId;
    private final String systemPairingId;
    private final String groupId;
    private final String deviceId;

    public AirPlayPublicIdentity(byte[] ed25519PublicKey) {
        if (ed25519PublicKey == null || ed25519PublicKey.length != 32) {
            throw new IllegalArgumentException("Ed25519 public key must be 32 bytes");
        }
        publicKey = ed25519PublicKey.clone();
        publicKeyHex = hex(publicKey, 0, publicKey.length, false);
        byte[] device = digest(DEVICE_DOMAIN, publicKey);
        // A virtual receiver uses a locally administered, unicast EUI-48-shaped ID.
        device[0] = (byte) ((device[0] & 0xfc) | 0x02);
        deviceId = hex(device, 0, 6, true);
        Arrays.fill(device, (byte) 0);

        pairingId = pairingUuid(publicKey);
        systemPairingId = ownedUuid(SYSTEM_PAIRING_DOMAIN, publicKey);
        groupId = ownedUuid(GROUP_DOMAIN, publicKey);
    }

    public byte[] publicKey() { return publicKey.clone(); }

    /** 64 hexadecimal digits for the DNS-SD pk TXT value. */
    public String publicKeyHex() { return publicKeyHex; }

    /** Stable, lowercase version-4-shaped UUID for the DNS-SD pi TXT value. */
    public String pairingId() { return pairingId; }

    /** Diagnostic identifiers are local namespaces, not proof of system pairing. */
    public String systemPairingId() { return systemPairingId; }

    public String groupId() { return groupId; }

    /** Stable, locally administered unicast ID for DNS-SD and /info. */
    public String deviceId() { return deviceId; }

    private static String pairingUuid(byte[] key) {
        // The public key makes this deterministic; the version and variant are
        // encoded as UUID v4, but this value is not a random UUID.
        byte[] value = digest(PAIRING_DOMAIN, key);
        try {
            value[6] = (byte) ((value[6] & 0x0f) | 0x40);
            value[8] = (byte) ((value[8] & 0x3f) | 0x80);
            ByteBuffer bytes = ByteBuffer.wrap(value);
            return new UUID(bytes.getLong(), bytes.getLong()).toString();
        } finally {
            Arrays.fill(value, (byte) 0);
        }
    }

    private static String ownedUuid(byte[] domain, byte[] key) {
        byte[] name = new byte[domain.length + key.length];
        System.arraycopy(domain, 0, name, 0, domain.length);
        System.arraycopy(key, 0, name, domain.length, key.length);
        try {
            return UUID.nameUUIDFromBytes(name).toString().toUpperCase(Locale.ROOT);
        } finally {
            Arrays.fill(name, (byte) 0);
        }
    }

    private static byte[] digest(byte[] domain, byte[] key) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            sha.update(domain);
            return sha.digest(key);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    private static String hex(byte[] value, int offset, int count, boolean colonSeparated) {
        StringBuilder out = new StringBuilder(count * (colonSeparated ? 3 : 2));
        for (int i = 0; i < count; i++) {
            if (i > 0 && colonSeparated) out.append(':');
            int byteValue = value[offset + i] & 0xff;
            out.append(HEX[byteValue >>> 4]).append(HEX[byteValue & 0x0f]);
        }
        return out.toString();
    }
}
