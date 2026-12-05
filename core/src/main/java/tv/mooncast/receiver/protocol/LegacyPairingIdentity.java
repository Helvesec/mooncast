package tv.mooncast.receiver.protocol;

import java.security.SecureRandom;
import java.util.Objects;
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters;
import org.bouncycastle.crypto.signers.Ed25519Signer;

/** Receiver-owned Ed25519 identity. Its seed must be kept in private app storage before use on wire. */
public final class LegacyPairingIdentity {
    public static final int SEED_BYTES = 32;
    public static final int PUBLIC_KEY_BYTES = 32;

    private final Ed25519PrivateKeyParameters privateKey;

    private LegacyPairingIdentity(Ed25519PrivateKeyParameters privateKey) {
        this.privateKey = privateKey;
    }

    public static LegacyPairingIdentity generate(SecureRandom random) {
        return new LegacyPairingIdentity(new Ed25519PrivateKeyParameters(
                Objects.requireNonNull(random, "random")));
    }

    public static LegacyPairingIdentity fromPrivateSeed(byte[] seed) {
        if (seed == null || seed.length != SEED_BYTES) {
            throw new IllegalArgumentException("Ed25519 seed must contain 32 bytes");
        }
        return new LegacyPairingIdentity(new Ed25519PrivateKeyParameters(seed, 0));
    }

    public byte[] publicKey() {
        return privateKey.generatePublicKey().getEncoded();
    }

    /** Returns a copy for an app-private identity store; never log or advertise this value. */
    public byte[] privateSeedForStorage() {
        return privateKey.getEncoded();
    }

    byte[] sign(byte[] message) {
        Ed25519Signer signer = new Ed25519Signer();
        signer.init(true, privateKey);
        signer.update(message, 0, message.length);
        return signer.generateSignature();
    }
}
