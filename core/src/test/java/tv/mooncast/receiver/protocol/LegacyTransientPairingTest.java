package tv.mooncast.receiver.protocol;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters;
import org.bouncycastle.crypto.params.X25519PrivateKeyParameters;
import org.bouncycastle.crypto.params.X25519PublicKeyParameters;
import org.bouncycastle.crypto.signers.Ed25519Signer;
import org.junit.Test;

public final class LegacyTransientPairingTest {
    private static final byte[] SERVER_SEED = hex(
            "9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60");
    private static final byte[] CLIENT_SEED = hex(
            "4ccd089b28ff96da9db6c346ec114e0f5b8a319f35aba624da8cf6ed4fb8a6fb");
    private static final byte[] CLIENT_X25519_SEED = hex(
            "77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a");
    private static final byte[] SERVER_X25519_SEED = hex(
            "5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb");

    @Test
    public void ed25519IdentityMatchesRfc8032VectorAndRestores() {
        LegacyPairingIdentity identity = LegacyPairingIdentity.fromPrivateSeed(SERVER_SEED);
        assertArrayEquals(hex("d75a980182b10ab7d54bfed3c964073a"
                + "0ee172f3daa62325af021a68f707511a"), identity.publicKey());
        assertArrayEquals(identity.publicKey(),
                LegacyPairingIdentity.generate(new FixedSecureRandom(SERVER_SEED)).publicKey());
        assertArrayEquals(hex("e5564300c360ac729086e2cc806e828a"
                + "84877f1eb8e5d974d873e06522490155"
                + "5fb8821590a33bacc61e39701cf9b46b"
                + "d25bf5f0595bbe24655141438e7a100b"), identity.sign(new byte[0]));
        byte[] stored = identity.privateSeedForStorage();
        assertArrayEquals(identity.publicKey(), LegacyPairingIdentity.fromPrivateSeed(stored).publicKey());
        Arrays.fill(stored, (byte) 0);
        assertArrayEquals(hex("d75a980182b10ab7d54bfed3c964073a"
                + "0ee172f3daa62325af021a68f707511a"), identity.publicKey());
        assertThrows(IllegalArgumentException.class, () -> LegacyPairingIdentity.fromPrivateSeed(new byte[31]));
    }

    @Test
    public void x25519AgreementMatchesRfc7748AliceAndBobVector() {
        X25519PrivateKeyParameters alice = new X25519PrivateKeyParameters(CLIENT_X25519_SEED, 0);
        X25519PrivateKeyParameters bob = new X25519PrivateKeyParameters(SERVER_X25519_SEED, 0);
        assertArrayEquals(hex("8520f0098930a754748b7ddcb43ef75a"
                + "0dbf3a0d26381af4eba4a98eaa9b4e6a"), alice.generatePublicKey().getEncoded());
        assertArrayEquals(hex("de9edb7d7b7dc1b4d35b61c2ece43537"
                + "3f8343c85b78674dadfc7e146f882b4f"), bob.generatePublicKey().getEncoded());
        byte[] shared = new byte[32];
        alice.generateSecret(bob.generatePublicKey(), shared, 0);
        assertArrayEquals(hex("4a5d9d5ba4ce2de1728e3bf480350f25"
                + "e07e21c947d19e3376f09b3c1e161742"), shared);
    }

    @Test
    public void completeExchangeRetainsVerifiedPeerOnlyForLiveConnection() throws Exception {
        LegacyPairingIdentity serverIdentity = LegacyPairingIdentity.fromPrivateSeed(SERVER_SEED);
        LegacyPairingIdentity clientIdentity = LegacyPairingIdentity.fromPrivateSeed(CLIENT_SEED);
        // Fixed randomness is confined to this RFC vector test; production always supplies SecureRandom.
        LegacyTransientPairing session = new LegacyTransientPairing(serverIdentity,
                new FixedSecureRandom(SERVER_X25519_SEED));
        assertTrue(session.verifiedPeerPublicKey().isEmpty());

        assertArrayEquals(serverIdentity.publicKey(), session.acceptPairSetup(clientIdentity.publicKey()));
        assertTrue(session.verifiedPeerPublicKey().isEmpty());
        byte[] first = firstVerify(clientIdentity.publicKey());
        byte[] challenge = session.beginVerify(first);
        assertTrue(session.verifiedPeerPublicKey().isEmpty());
        assertTrue(session.verifiedPairSecret().isEmpty());
        assertEquals(96, challenge.length);
        byte[] serverEphemeral = Arrays.copyOfRange(challenge, 0, 32);
        assertArrayEquals(hex("de9edb7d7b7dc1b4d35b61c2ece43537"
                + "3f8343c85b78674dadfc7e146f882b4f"), serverEphemeral);
        byte[] clientEphemeral = Arrays.copyOfRange(first, 4, 36);
        byte[] shared = sharedWithServer(serverEphemeral);
        assertArrayEquals(hex("4a5d9d5ba4ce2de1728e3bf480350f25"
                + "e07e21c947d19e3376f09b3c1e161742"), shared);
        byte[] key = sha512First16("Pair-Verify-AES-Key", shared);
        byte[] iv = sha512First16("Pair-Verify-AES-IV", shared);
        assertArrayEquals(hex("65159ef3958b9633e5f0f271a1f265a1"), key);
        assertArrayEquals(hex("13e95ccbb5d5298ef056c6b75658d8ae"), iv);

        byte[] serverSignature = aesCtr(Cipher.DECRYPT_MODE, key, iv,
                Arrays.copyOfRange(challenge, 32, 96));
        assertTrue(verify(serverIdentity.publicKey(), join(serverEphemeral, clientEphemeral), serverSignature));
        assertFalse(verify(serverIdentity.publicKey(), join(clientEphemeral, serverEphemeral), serverSignature));

        byte[] clientSignature = clientIdentity.sign(join(clientEphemeral, serverEphemeral));
        byte[] second = new byte[68];
        byte[] clientCiphertext = aesCtrAfterServerSignature(key, iv, clientSignature);
        assertArrayEquals(hex("d8e9ac29b55d21debc77fe35bac9d8d1"
                + "2c5541150d4cfc666f9257d43c71a3d5"
                + "e810bdfb7c1e9c9280c8116318ecc3ff"
                + "9ccf44fbef1e3d3a3cbcc4d4bfbfa92c"), clientCiphertext);
        System.arraycopy(clientCiphertext, 0, second, 4, 64);
        session.completeVerify(second);
        assertEquals(LegacyTransientPairing.State.VERIFIED, session.state());
        assertArrayEquals(shared, session.verifiedPairSecret().orElseThrow());
        byte[] exposedSecret = session.verifiedPairSecret().orElseThrow();
        exposedSecret[0] ^= 1;
        assertArrayEquals(shared, session.verifiedPairSecret().orElseThrow());
        byte[] verifiedPeer = session.verifiedPeerPublicKey().orElseThrow();
        assertArrayEquals(clientIdentity.publicKey(), verifiedPeer);
        verifiedPeer[0] ^= 1;
        assertArrayEquals(clientIdentity.publicKey(),
                session.verifiedPeerPublicKey().orElseThrow());

        LegacyTransientPairing otherConnection = new LegacyTransientPairing(
                serverIdentity, new SecureRandom());
        assertEquals(LegacyTransientPairing.State.NEW, otherConnection.state());
        assertTrue(otherConnection.verifiedPeerPublicKey().isEmpty());

        LegacyTransientPairing closedConnection = new LegacyTransientPairing(
                serverIdentity, new FixedSecureRandom(SERVER_X25519_SEED));
        closedConnection.acceptPairSetup(clientIdentity.publicKey());
        closedConnection.beginVerify(first);
        closedConnection.completeVerify(second);
        byte[] retained = internalBytes(closedConnection, "verifiedSecret");
        assertArrayEquals(clientIdentity.publicKey(),
                closedConnection.verifiedPeerPublicKey().orElseThrow());
        closedConnection.close();
        assertEquals(LegacyTransientPairing.State.CLOSED, closedConnection.state());
        assertTrue(closedConnection.verifiedPeerPublicKey().isEmpty());
        assertTrue(closedConnection.verifiedPairSecret().isEmpty());
        assertArrayEquals(new byte[32], retained);

        LegacyPairingException replay = assertThrows(LegacyPairingException.class,
                () -> session.completeVerify(second));
        assertEquals(LegacyPairingException.Reason.WRONG_STATE, replay.reason());
        assertEquals(LegacyTransientPairing.State.FAILED, session.state());
        assertTrue(session.verifiedPeerPublicKey().isEmpty());
        assertTrue(session.verifiedPairSecret().isEmpty());
        session.close();
        assertEquals(LegacyTransientPairing.State.CLOSED, session.state());
        assertTrue(session.verifiedPeerPublicKey().isEmpty());

        otherConnection.close();
        assertTrue(otherConnection.verifiedPeerPublicKey().isEmpty());

        // A sender that already knows the receiver reconnects without pair-setup: the key it
        // claims in pair-verify is adopted, and its signature still has to verify.
        LegacyTransientPairing nextConnection = new LegacyTransientPairing(
                serverIdentity, new FixedSecureRandom(SERVER_X25519_SEED));
        assertEquals(LegacyTransientPairing.State.NEW, nextConnection.state());
        nextConnection.beginVerify(first);
        assertEquals(LegacyTransientPairing.State.CHALLENGE_SENT, nextConnection.state());
        nextConnection.completeVerify(second);
        assertEquals(LegacyTransientPairing.State.VERIFIED, nextConnection.state());
        assertArrayEquals(clientIdentity.publicKey(),
                nextConnection.verifiedPeerPublicKey().orElseThrow());

        LegacyTransientPairing forgedConnection = new LegacyTransientPairing(
                serverIdentity, new FixedSecureRandom(SERVER_X25519_SEED));
        byte[] forged = second.clone();
        forged[10] ^= 1;
        forgedConnection.beginVerify(first);
        assertEquals(LegacyPairingException.Reason.INVALID_SIGNATURE,
                assertThrows(LegacyPairingException.class,
                        () -> forgedConnection.completeVerify(forged)).reason());
        assertEquals(LegacyTransientPairing.State.FAILED, forgedConnection.state());
    }

    @Test
    public void setupRejectsInvalidPointAndWrongLength() {
        LegacyPairingIdentity receiver = LegacyPairingIdentity.fromPrivateSeed(SERVER_SEED);
        LegacyTransientPairing invalidPoint = new LegacyTransientPairing(receiver, new SecureRandom());
        LegacyPairingException point = assertThrows(LegacyPairingException.class,
                () -> invalidPoint.acceptPairSetup(new byte[32]));
        assertEquals(LegacyPairingException.Reason.INVALID_PUBLIC_KEY, point.reason());
        assertEquals(LegacyTransientPairing.State.FAILED, invalidPoint.state());

        LegacyTransientPairing shortMessage = new LegacyTransientPairing(receiver, new SecureRandom());
        LegacyPairingException length = assertThrows(LegacyPairingException.class,
                () -> shortMessage.acceptPairSetup(new byte[31]));
        assertEquals(LegacyPairingException.Reason.INVALID_MESSAGE, length.reason());
        assertThrows(LegacyPairingException.class,
                () -> shortMessage.acceptPairSetup(LegacyPairingIdentity.fromPrivateSeed(CLIENT_SEED).publicKey()));
    }

    @Test
    public void verifyRejectsMismatchedIdentityLowOrderPointAndTamperedSignature() throws Exception {
        LegacyPairingIdentity receiver = LegacyPairingIdentity.fromPrivateSeed(SERVER_SEED);
        LegacyPairingIdentity client = LegacyPairingIdentity.fromPrivateSeed(CLIENT_SEED);
        byte[] first = firstVerify(client.publicKey());

        LegacyTransientPairing wrongPeer = paired(receiver, client);
        byte[] changedIdentity = first.clone();
        System.arraycopy(receiver.publicKey(), 0, changedIdentity, 36, 32);
        assertEquals(LegacyPairingException.Reason.PEER_MISMATCH,
                assertThrows(LegacyPairingException.class, () -> wrongPeer.beginVerify(changedIdentity)).reason());
        assertEquals(LegacyTransientPairing.State.FAILED, wrongPeer.state());

        LegacyTransientPairing lowOrder = paired(receiver, client);
        byte[] zeroX25519 = first.clone();
        Arrays.fill(zeroX25519, 4, 36, (byte) 0);
        assertEquals(LegacyPairingException.Reason.KEY_AGREEMENT_FAILED,
                assertThrows(LegacyPairingException.class, () -> lowOrder.beginVerify(zeroX25519)).reason());

        LegacyTransientPairing badSignature = paired(receiver, client);
        badSignature.beginVerify(first);
        byte[] pending = internalBytes(badSignature, "pendingSecret");
        byte[] finalMessage = new byte[68];
        finalMessage[4] = 1;
        assertEquals(LegacyPairingException.Reason.INVALID_SIGNATURE,
                assertThrows(LegacyPairingException.class, () -> badSignature.completeVerify(finalMessage)).reason());
        assertEquals(LegacyTransientPairing.State.FAILED, badSignature.state());
        assertTrue(badSignature.verifiedPeerPublicKey().isEmpty());
        assertTrue(badSignature.verifiedPairSecret().isEmpty());
        assertArrayEquals(new byte[32], pending);
    }

    private static LegacyTransientPairing paired(LegacyPairingIdentity server,
                                                  LegacyPairingIdentity client) throws Exception {
        LegacyTransientPairing session = new LegacyTransientPairing(server, new SecureRandom());
        session.acceptPairSetup(client.publicKey());
        return session;
    }

    private static byte[] firstVerify(byte[] clientIdentityPublic) {
        X25519PrivateKeyParameters x = new X25519PrivateKeyParameters(CLIENT_X25519_SEED, 0);
        byte[] result = new byte[68];
        result[0] = 1;
        System.arraycopy(x.generatePublicKey().getEncoded(), 0, result, 4, 32);
        System.arraycopy(clientIdentityPublic, 0, result, 36, 32);
        return result;
    }

    private static byte[] sharedWithServer(byte[] serverEphemeral) {
        X25519PrivateKeyParameters x = new X25519PrivateKeyParameters(CLIENT_X25519_SEED, 0);
        byte[] shared = new byte[32];
        x.generateSecret(new X25519PublicKeyParameters(serverEphemeral, 0), shared, 0);
        return shared;
    }

    private static byte[] sha512First16(String label, byte[] shared) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-512");
        digest.update(label.getBytes(StandardCharsets.US_ASCII));
        digest.update(shared);
        return Arrays.copyOf(digest.digest(), 16);
    }

    private static byte[] aesCtr(int mode, byte[] key, byte[] iv, byte[] payload) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/CTR/NoPadding");
        cipher.init(mode, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
        return cipher.doFinal(payload);
    }

    private static byte[] aesCtrAfterServerSignature(byte[] key, byte[] iv, byte[] signature)
            throws Exception {
        // One CTR stream covers the server's 64-byte signature, then the client's signature.
        byte[] streamInput = new byte[64 + signature.length];
        System.arraycopy(signature, 0, streamInput, 64, signature.length);
        byte[] encrypted = aesCtr(Cipher.ENCRYPT_MODE, key, iv, streamInput);
        return Arrays.copyOfRange(encrypted, 64, encrypted.length);
    }

    private static boolean verify(byte[] publicKey, byte[] message, byte[] signature) {
        Ed25519Signer verifier = new Ed25519Signer();
        verifier.init(false, new Ed25519PublicKeyParameters(publicKey, 0));
        verifier.update(message, 0, message.length);
        return verifier.verifySignature(signature);
    }

    private static byte[] join(byte[] left, byte[] right) {
        byte[] result = Arrays.copyOf(left, left.length + right.length);
        System.arraycopy(right, 0, result, left.length, right.length);
        return result;
    }

    private static byte[] internalBytes(LegacyTransientPairing pairing, String field)
            throws Exception {
        java.lang.reflect.Field reflected = LegacyTransientPairing.class.getDeclaredField(field);
        reflected.setAccessible(true);
        return (byte[]) reflected.get(pairing);
    }

    private static byte[] hex(String value) {
        byte[] result = new byte[value.length() / 2];
        for (int i = 0; i < result.length; i++) {
            result[i] = (byte) Integer.parseInt(value.substring(2 * i, 2 * i + 2), 16);
        }
        return result;
    }

    private static final class FixedSecureRandom extends SecureRandom {
        private final byte[] fixed;

        FixedSecureRandom(byte[] fixed) {
            this.fixed = fixed.clone();
        }

        @Override
        public void nextBytes(byte[] bytes) {
            if (bytes.length != fixed.length) throw new AssertionError("unexpected test random length");
            System.arraycopy(fixed, 0, bytes, 0, bytes.length);
        }
    }
}
