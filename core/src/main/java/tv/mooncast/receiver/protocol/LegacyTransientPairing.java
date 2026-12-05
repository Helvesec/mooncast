package tv.mooncast.receiver.protocol;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters;
import org.bouncycastle.crypto.params.X25519PrivateKeyParameters;
import org.bouncycastle.crypto.params.X25519PublicKeyParameters;
import org.bouncycastle.crypto.signers.Ed25519Signer;
import org.bouncycastle.math.ec.rfc8032.Ed25519;

/**
 * One-connection, no-PIN legacy pair-setup and pair-verify exchange.
 * Wire shape is based on public first-hand observations at
 * https://github.com/FDH2/UxPlay/wiki/crypto ; primitives follow RFC 8032 and RFC 7748.
 * The RTSP caller chooses the final pair-verify reply. The X25519 secret is exposed only after
 * the peer signature verifies and is erased with this connection.
 */
public final class LegacyTransientPairing implements AutoCloseable {
    public enum State { NEW, PAIRED, CHALLENGE_SENT, VERIFIED, FAILED, CLOSED }

    private static final byte[] KEY_LABEL = "Pair-Verify-AES-Key".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] IV_LABEL = "Pair-Verify-AES-IV".getBytes(StandardCharsets.US_ASCII);
    private static final int VERIFY_FIRST_BYTES = 68;
    private static final int VERIFY_REPLY_BYTES = 96;
    private static final int VERIFY_LAST_BYTES = 68;
    private static final int VERIFY_SIGNATURE_BYTES = 64;

    private final LegacyPairingIdentity identity;
    private final SecureRandom random;
    private State state = State.NEW;
    private byte[] peerIdentity;
    private byte[] peerEphemeral;
    private byte[] ownEphemeral;
    private byte[] pairKey;
    private byte[] pairIv;
    private byte[] pendingSecret;
    private byte[] verifiedSecret;

    public LegacyTransientPairing(LegacyPairingIdentity identity, SecureRandom random) {
        this.identity = Objects.requireNonNull(identity, "identity");
        this.random = Objects.requireNonNull(random, "random");
    }

    public synchronized State state() {
        return state;
    }

    /**
     * Returns a copy of the verified public key while this connection is live.
     * The key alone is not an authorization token for another connection; a
     * caller must also bind any later control or media session to this exchange.
     */
    public synchronized Optional<byte[]> verifiedPeerPublicKey() {
        return state == State.VERIFIED && peerIdentity != null
                ? Optional.of(peerIdentity.clone()) : Optional.empty();
    }

    /** A defensive copy for media setup on this verified control connection only. */
    public synchronized Optional<byte[]> verifiedPairSecret() {
        return state == State.VERIFIED && verifiedSecret != null
                ? Optional.of(verifiedSecret.clone()) : Optional.empty();
    }

    /** Checks the first verify message shape without changing this connection's pairing state. */
    public static boolean hasRecoverableFirstVerifyShape(byte[] request) {
        return request != null && request.length == VERIFY_FIRST_BYTES
                && request[0] == 1 && request[1] == 0
                && request[2] == 0 && request[3] == 0
                && Ed25519.validatePublicKeyFull(request, 36);
    }

    /** Accepts exactly one 32-byte Ed25519 public key and returns this receiver's public key. */
    public synchronized byte[] acceptPairSetup(byte[] request) throws LegacyPairingException {
        try {
            requireState(State.NEW);
            requireLength(request, LegacyPairingIdentity.PUBLIC_KEY_BYTES);
            if (!Ed25519.validatePublicKeyFull(request, 0)) {
                throw new LegacyPairingException(LegacyPairingException.Reason.INVALID_PUBLIC_KEY);
            }
            peerIdentity = request.clone();
            state = State.PAIRED;
            return identity.publicKey();
        } catch (LegacyPairingException failure) {
            failClosed();
            throw failure;
        }
    }

    /** Accepts 01 00 00 00 | X25519(client) | Ed25519(client); returns X25519(server) | encrypted signature. */
    public synchronized byte[] beginVerify(byte[] request) throws LegacyPairingException {
        byte[] shared = new byte[32];
        byte[] signed = null;
        byte[] signature = null;
        byte[] encrypted = null;
        try {
            requireLength(request, VERIFY_FIRST_BYTES);
            if (request[0] != 1 || request[1] != 0 || request[2] != 0 || request[3] != 0) {
                throw new LegacyPairingException(LegacyPairingException.Reason.INVALID_MESSAGE);
            }
            if (state == State.NEW) {
                // A sender that already knows this receiver skips pair-setup. Pair-setup takes
                // any valid key without proof, so the key claimed here deserves the same trust;
                // the signature checked in completeVerify() proves the sender holds it.
                if (!Ed25519.validatePublicKeyFull(request, 36)) {
                    throw new LegacyPairingException(
                            LegacyPairingException.Reason.INVALID_PUBLIC_KEY);
                }
                peerIdentity = Arrays.copyOfRange(request, 36, 68);
                state = State.PAIRED;
            }
            requireState(State.PAIRED);
            byte[] claimedIdentity = Arrays.copyOfRange(request, 36, 68);
            boolean matchingIdentity = MessageDigest.isEqual(peerIdentity, claimedIdentity);
            Arrays.fill(claimedIdentity, (byte) 0);
            if (!matchingIdentity) {
                throw new LegacyPairingException(LegacyPairingException.Reason.PEER_MISMATCH);
            }

            peerEphemeral = Arrays.copyOfRange(request, 4, 36);
            X25519PrivateKeyParameters ephemeralPrivate = new X25519PrivateKeyParameters(random);
            ownEphemeral = ephemeralPrivate.generatePublicKey().getEncoded();
            try {
                ephemeralPrivate.generateSecret(new X25519PublicKeyParameters(peerEphemeral, 0), shared, 0);
            } catch (IllegalStateException | IllegalArgumentException badPeerKey) {
                throw new LegacyPairingException(LegacyPairingException.Reason.KEY_AGREEMENT_FAILED);
            }

            pendingSecret = shared.clone();

            pairKey = derive(KEY_LABEL, shared);
            pairIv = derive(IV_LABEL, shared);
            signed = join(ownEphemeral, peerEphemeral);
            signature = identity.sign(signed);
            encrypted = crypt(Cipher.ENCRYPT_MODE, signature, 0);
            byte[] response = join(ownEphemeral, encrypted);
            if (response.length != VERIFY_REPLY_BYTES) {
                throw new LegacyPairingException(LegacyPairingException.Reason.CRYPTO_UNAVAILABLE);
            }
            state = State.CHALLENGE_SENT;
            return response;
        } catch (LegacyPairingException failure) {
            failClosed();
            throw failure;
        } catch (GeneralSecurityException failure) {
            failClosed();
            throw new LegacyPairingException(LegacyPairingException.Reason.CRYPTO_UNAVAILABLE);
        } finally {
            Arrays.fill(shared, (byte) 0);
            if (signed != null) Arrays.fill(signed, (byte) 0);
            if (signature != null) Arrays.fill(signature, (byte) 0);
            if (encrypted != null) Arrays.fill(encrypted, (byte) 0);
        }
    }

    /** Verifies 00 00 00 00 | encrypted Ed25519(client, X25519(client)|X25519(server)). */
    public synchronized void completeVerify(byte[] request) throws LegacyPairingException {
        byte[] signature = null;
        byte[] signed = null;
        byte[] encrypted = null;
        try {
            requireState(State.CHALLENGE_SENT);
            requireLength(request, VERIFY_LAST_BYTES);
            if (request[0] != 0 || request[1] != 0 || request[2] != 0 || request[3] != 0) {
                throw new LegacyPairingException(LegacyPairingException.Reason.INVALID_MESSAGE);
            }
            encrypted = Arrays.copyOfRange(request, 4, VERIFY_LAST_BYTES);
            // The first 64 CTR bytes encrypted our signature in beginVerify().
            signature = crypt(Cipher.DECRYPT_MODE, encrypted, VERIFY_SIGNATURE_BYTES);
            signed = join(peerEphemeral, ownEphemeral);
            Ed25519Signer verifier = new Ed25519Signer();
            verifier.init(false, new Ed25519PublicKeyParameters(peerIdentity, 0));
            verifier.update(signed, 0, signed.length);
            if (!verifier.verifySignature(signature)) {
                throw new LegacyPairingException(LegacyPairingException.Reason.INVALID_SIGNATURE);
            }
            verifiedSecret = pendingSecret;
            pendingSecret = null;
            clearEphemeralExchange();
            state = State.VERIFIED;
        } catch (LegacyPairingException failure) {
            failClosed();
            throw failure;
        } catch (GeneralSecurityException failure) {
            failClosed();
            throw new LegacyPairingException(LegacyPairingException.Reason.CRYPTO_UNAVAILABLE);
        } finally {
            if (signature != null) Arrays.fill(signature, (byte) 0);
            if (signed != null) Arrays.fill(signed, (byte) 0);
            if (encrypted != null) Arrays.fill(encrypted, (byte) 0);
        }
    }

    @Override
    public synchronized void close() {
        clearExchange();
        state = State.CLOSED;
    }

    private void requireState(State required) throws LegacyPairingException {
        if (state != required) {
            throw new LegacyPairingException(LegacyPairingException.Reason.WRONG_STATE);
        }
    }

    private static void requireLength(byte[] request, int expected) throws LegacyPairingException {
        if (request == null || request.length != expected) {
            throw new LegacyPairingException(LegacyPairingException.Reason.INVALID_MESSAGE);
        }
    }

    private byte[] crypt(int mode, byte[] input, int streamOffset) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/CTR/NoPadding");
        cipher.init(mode, new SecretKeySpec(pairKey, "AES"), new IvParameterSpec(pairIv));
        // CTR consumes the same counter bytes in both directions. Starting a new JCA Cipher
        // at the original IV requires consuming the server signature's 64-byte prefix again.
        byte[] prefixed = new byte[streamOffset + input.length];
        byte[] transformed = null;
        try {
            System.arraycopy(input, 0, prefixed, streamOffset, input.length);
            transformed = cipher.doFinal(prefixed);
            return Arrays.copyOfRange(transformed, streamOffset, transformed.length);
        } finally {
            wipe(prefixed);
            wipe(transformed);
        }
    }

    private static byte[] derive(byte[] label, byte[] shared) throws GeneralSecurityException {
        MessageDigest digest = MessageDigest.getInstance("SHA-512");
        digest.update(label);
        digest.update(shared);
        byte[] full = digest.digest();
        byte[] truncated = Arrays.copyOf(full, 16);
        Arrays.fill(full, (byte) 0);
        return truncated;
    }

    private static byte[] join(byte[] first, byte[] second) {
        byte[] result = Arrays.copyOf(first, first.length + second.length);
        System.arraycopy(second, 0, result, first.length, second.length);
        return result;
    }

    private void failClosed() {
        clearExchange();
        state = State.FAILED;
    }

    private void clearExchange() {
        wipe(peerIdentity);
        peerIdentity = null;
        clearEphemeralExchange();
        wipe(verifiedSecret);
        verifiedSecret = null;
    }

    private void clearEphemeralExchange() {
        wipe(peerEphemeral);
        wipe(ownEphemeral);
        wipe(pairKey);
        wipe(pairIv);
        wipe(pendingSecret);
        peerEphemeral = null;
        ownEphemeral = null;
        pairKey = null;
        pairIv = null;
        pendingSecret = null;
    }

    private static void wipe(byte[] bytes) {
        if (bytes != null) Arrays.fill(bytes, (byte) 0);
    }
}
