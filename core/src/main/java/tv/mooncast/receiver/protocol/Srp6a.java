package tv.mooncast.receiver.protocol;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;

/**
 * The arithmetic of SRP-6a over SHA-1: how two ends that share a short code agree on a long
 * secret without either sending the code, or anything the code can be guessed from at leisure.
 *
 * <p>Every formula here is the one of RFC 5054 section 2.6 (the multiplier, the scrambler,
 * the private key, the premaster secret, with the padding that RFC defines) or of RFC 2945
 * section 3 (the two proofs and the interleaved session key). Nothing in this class is
 * specific to a sender or to a receiver: both halves are here, so that the test vectors of
 * RFC 5054 appendix B check them against each other.
 */
public final class Srp6a {
    /** A prime and its generator, from RFC 5054 appendix A. */
    public static final class Group {
        public static final Group RFC5054_1024 = new Group(
                "EEAF0AB9ADB38DD69C33F80AFA8FC5E86072618775FF3C0B9EA2314C"
                + "9C256576D674DF7496EA81D3383B4813D692C6E0E0D5D8E250B98BE4"
                + "8E495C1D6089DAD15DC7D7B46154D6B6CE8EF4AD69B15D4982559B29"
                + "7BCF1885C529F566660E57EC68EDBC3C05726CC02FD4CBF4976EAA9A"
                + "FD5138FE8376435B9FC61D2FC0EB06E3", 2);
        public static final Group RFC5054_2048 = new Group(
                "AC6BDB41324A9A9BF166DE5E1389582FAF72B6651987EE07FC319294"
                + "3DB56050A37329CBB4A099ED8193E0757767A13DD52312AB4B03310D"
                + "CD7F48A9DA04FD50E8083969EDB767B0CF6095179A163AB3661A05FB"
                + "D5FAAAE82918A9962F0B93B855F97993EC975EEAA80D740ADBF4FF74"
                + "7359D041D5C33EA71D281E446B14773BCA97B43A23FB801676BD207A"
                + "436C6481F1D2B9078717461A5B9D32E688F87748544523B524B0D57D"
                + "5EA77A2775D2ECFA032CFBDBF52FB3786160279004E57AE6AF874E73"
                + "03CE53299CCC041C7BC308D82A5698F3A8D0C38271AE35F8E9DBFBB6"
                + "94B5C803D89F7AE435DE236D525F54759B65E372FCD68EF20FA7111F"
                + "9E4AFF73", 2);

        final BigInteger prime;
        final BigInteger generator;
        /** The length of the prime in bytes, to which {@link Srp6a#pad} pads. */
        final int bytes;

        private Group(String primeHex, int generator) {
            this.prime = new BigInteger(primeHex, 16);
            this.generator = BigInteger.valueOf(generator);
            this.bytes = (prime.bitLength() + 7) / 8;
        }

        /** The length of the prime, and so of a padded public value, in bytes. */
        public int bytes() { return bytes; }
    }

    public static final int HASH_BYTES = 20;

    private Srp6a() {}

    /** A number as bytes, most significant first, without a leading zero. */
    public static byte[] bytes(BigInteger value) {
        byte[] signed = value.toByteArray();
        return signed.length > 1 && signed[0] == 0
                ? Arrays.copyOfRange(signed, 1, signed.length) : signed;
    }

    /** PAD(): a number as bytes, left-padded with zeros to the length of the prime. */
    public static byte[] pad(Group group, BigInteger value) {
        byte[] plain = bytes(value);
        if (plain.length >= group.bytes) return plain;
        byte[] padded = new byte[group.bytes];
        System.arraycopy(plain, 0, padded, group.bytes - plain.length, plain.length);
        return padded;
    }

    public static BigInteger number(byte[] bytes) {
        return new BigInteger(1, bytes);
    }

    /** k = SHA1(N | PAD(g)). */
    public static BigInteger multiplier(Group group) {
        return number(sha1(bytes(group.prime), pad(group, group.generator)));
    }

    /** x = SHA1(s | SHA1(I | ":" | P)). */
    public static BigInteger privateKey(byte[] salt, String user, String password) {
        byte[] inner = sha1((user + ':' + password).getBytes(StandardCharsets.UTF_8));
        return number(sha1(salt, inner));
    }

    /** v = g^x % N: what a server keeps in place of the password. */
    public static BigInteger verifier(Group group, BigInteger privateKey) {
        return group.generator.modPow(privateKey, group.prime);
    }

    /** A = g^a % N. */
    public static BigInteger clientPublic(Group group, BigInteger a) {
        return group.generator.modPow(a, group.prime);
    }

    /** B = k*v + g^b % N. */
    public static BigInteger serverPublic(Group group, BigInteger verifier, BigInteger b) {
        return multiplier(group).multiply(verifier)
                .add(group.generator.modPow(b, group.prime)).mod(group.prime);
    }

    /** A public value an end must refuse: one that is zero modulo the prime. */
    public static boolean isUsable(Group group, BigInteger publicValue) {
        return publicValue.signum() > 0 && publicValue.mod(group.prime).signum() != 0;
    }

    /** u = SHA1(PAD(A) | PAD(B)). */
    public static BigInteger scrambler(Group group, BigInteger clientPublic,
            BigInteger serverPublic) {
        return number(sha1(pad(group, clientPublic), pad(group, serverPublic)));
    }

    /** The premaster secret as the client finds it: (B - (k * g^x)) ^ (a + (u * x)) % N. */
    public static BigInteger clientSecret(Group group, BigInteger serverPublic,
            BigInteger privateKey, BigInteger a, BigInteger scrambler) {
        BigInteger base = serverPublic.subtract(
                multiplier(group).multiply(verifier(group, privateKey))).mod(group.prime);
        return base.modPow(a.add(scrambler.multiply(privateKey)), group.prime);
    }

    /** The premaster secret as the server finds it: (A * v^u) ^ b % N. */
    public static BigInteger serverSecret(Group group, BigInteger clientPublic,
            BigInteger verifier, BigInteger scrambler, BigInteger b) {
        return clientPublic.multiply(verifier.modPow(scrambler, group.prime))
                .mod(group.prime).modPow(b, group.prime);
    }

    /**
     * SHA_Interleave of RFC 2945 section 3.1: the session key of SRP-SHA1, 40 bytes drawn
     * from the two halves of the premaster secret.
     */
    public static byte[] interleavedKey(byte[] secret) {
        int start = 0;
        while (start < secret.length && secret[start] == 0) start++;
        if (((secret.length - start) & 1) == 1) start++;
        int half = (secret.length - start) / 2;
        byte[] even = new byte[half];
        byte[] odd = new byte[half];
        for (int i = 0; i < half; i++) {
            even[i] = secret[start + 2 * i];
            odd[i] = secret[start + 2 * i + 1];
        }
        byte[] first = sha1(even);
        byte[] second = sha1(odd);
        byte[] key = new byte[2 * HASH_BYTES];
        for (int i = 0; i < HASH_BYTES; i++) {
            key[2 * i] = first[i];
            key[2 * i + 1] = second[i];
        }
        Arrays.fill(even, (byte) 0);
        Arrays.fill(odd, (byte) 0);
        return key;
    }

    /**
     * M = H(H(N) XOR H(g) | H(U) | s | A | B | K), the client's proof of RFC 2945. The RFC
     * does not say how long g is when it is hashed: {@code paddedGenerator} hashes it padded
     * to the length of the prime, and otherwise as the one byte it is. The public values are
     * hashed as the bytes given, which are those that travelled.
     */
    public static byte[] clientProof(Group group, boolean paddedGenerator, String user,
            byte[] salt, byte[] clientPublic, byte[] serverPublic, byte[] sessionKey) {
        byte[] mixed = sha1(bytes(group.prime));
        byte[] generator = sha1(paddedGenerator ? pad(group, group.generator)
                : bytes(group.generator));
        for (int i = 0; i < mixed.length; i++) mixed[i] ^= generator[i];
        return sha1(mixed, sha1(user.getBytes(StandardCharsets.UTF_8)), salt, clientPublic,
                serverPublic, sessionKey);
    }

    /** H(A | M | K), the server's proof of RFC 2945. */
    public static byte[] serverProof(byte[] clientPublic, byte[] clientProof,
            byte[] sessionKey) {
        return sha1(clientPublic, clientProof, sessionKey);
    }

    static byte[] sha1(byte[]... parts) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-1");
            for (byte[] part : parts) digest.update(part);
            return digest.digest();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-1 unavailable", impossible);
        }
    }
}
