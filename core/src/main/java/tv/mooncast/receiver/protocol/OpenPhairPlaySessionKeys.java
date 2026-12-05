package tv.mooncast.receiver.protocol;

import java.util.Arrays;
import java.util.Objects;

/** Derives the two exchange keys from both 128-byte SAP records and a 64-byte hash. */
final class OpenPhairPlaySessionKeys {
    @FunctionalInterface
    interface Hash64 {
        byte[] apply(byte[] block);
    }

    static final class Result implements AutoCloseable {
        private byte[] wrappingKey;
        private byte[] descriptorKey;

        Result(byte[] wrappingKey, byte[] descriptorKey) {
            this.wrappingKey = wrappingKey;
            this.descriptorKey = descriptorKey;
        }

        byte[] wrappingKey() {
            if (wrappingKey == null) throw new IllegalStateException("Exchange keys erased");
            return wrappingKey.clone();
        }

        byte[] descriptorKey() {
            if (descriptorKey == null) throw new IllegalStateException("Exchange keys erased");
            return descriptorKey.clone();
        }

        @Override public void close() {
            if (wrappingKey != null) Arrays.fill(wrappingKey, (byte) 0);
            if (descriptorKey != null) Arrays.fill(descriptorKey, (byte) 0);
            wrappingKey = null;
            descriptorKey = null;
        }
    }

    private static final byte[] INITIAL = hex("dcdcf3b90b74dcfb867ff76016729051");
    private static final byte[] WRAP_PREFIX = hex("fa9cad4d4b68268c7ff38899de922e951e");
    private static final byte[] WRAP_SUFFIX = hex("ec4e275efdf2e83097ae70fbe0003f1c39");
    private static final byte[] DESCRIPTOR_PREFIX = hex("a0449c4d09e4bd7f6ec5d0cc359da7467a");
    private static final byte[] DESCRIPTOR_SUFFIX = hex("97b50f84e2155a9c24991cf43a09635547");

    private OpenPhairPlaySessionKeys() { }

    static Result derive(byte[] senderSap, byte[] receiverSap, Hash64 hash) {
        if (senderSap == null || senderSap.length != 128 || receiverSap == null
                || receiverSap.length != 128) {
            throw new IllegalArgumentException("Both SAP records must be 128 bytes");
        }
        Objects.requireNonNull(hash, "hash");
        byte[] wrapping = key(senderSap, receiverSap, WRAP_PREFIX, WRAP_SUFFIX, hash, false);
        try {
            byte[] descriptor = key(senderSap, receiverSap, DESCRIPTOR_PREFIX,
                    DESCRIPTOR_SUFFIX, hash, true);
            return new Result(wrapping, descriptor);
        } catch (RuntimeException failure) {
            Arrays.fill(wrapping, (byte) 0);
            throw failure;
        }
    }

    private static byte[] key(byte[] sender, byte[] receiver, byte[] prefix,
            byte[] suffix, Hash64 hash, boolean descriptor) {
        byte[] message = padded(sender, receiver, prefix, suffix);
        int[] state = initialWords();
        int firstFinal = 0;
        try {
            for (int offset = 0; offset < message.length; offset += 64) {
                byte[] block = Arrays.copyOfRange(message, offset, offset + 64);
                byte[] hashed = null;
                try {
                    hashed = hash.apply(block);
                    if (hashed == null || hashed.length != 16) {
                        throw new IllegalArgumentException("G must return sixteen bytes");
                    }
                    if (descriptor) {
                        for (int i = 0; i < 4; i++) state[i] += littleEndian(hashed, 4 * i);
                        int[] next = OpenPhairPlayCompression.compress(state, block,
                                OpenPhairPlayCompression.Mutation.CYCLE);
                        Arrays.fill(state, 0);
                        state = next;
                        if (offset == message.length - 64) {
                            firstFinal = state[0];
                            next = OpenPhairPlayCompression.compress(state, block,
                                    OpenPhairPlayCompression.Mutation.CYCLE);
                            Arrays.fill(state, 0);
                            state = next;
                        }
                    } else {
                        int[] compressed = OpenPhairPlayCompression.compress(state, block,
                                OpenPhairPlayCompression.Mutation.KDF);
                        for (int i = 0; i < 4; i++) {
                            state[i] = compressed[i] + littleEndian(hashed, 4 * i);
                        }
                        Arrays.fill(compressed, 0);
                    }
                } finally {
                    Arrays.fill(block, (byte) 0);
                    if (hashed != null) Arrays.fill(hashed, (byte) 0);
                }
            }
            byte[] result = new byte[descriptor ? 20 : 16];
            int start = 0;
            if (descriptor) {
                OpenPhairPlayCompression.writeBigEndian(firstFinal, result, 0);
                start = 4;
            }
            for (int i = 0; i < 4; i++) {
                OpenPhairPlayCompression.writeBigEndian(state[i], result, start + 4 * i);
            }
            return result;
        } finally {
            Arrays.fill(message, (byte) 0);
            Arrays.fill(state, 0);
        }
    }

    private static byte[] padded(byte[] sender, byte[] receiver, byte[] prefix,
            byte[] suffix) {
        byte[] result = new byte[320];
        int next = 0;
        System.arraycopy(prefix, 0, result, next, prefix.length);
        next += prefix.length;
        System.arraycopy(sender, 0, result, next, sender.length);
        next += sender.length;
        System.arraycopy(receiver, 0, result, next, receiver.length);
        next += receiver.length;
        System.arraycopy(suffix, 0, result, next, suffix.length);
        next += suffix.length;
        if (next != 290) throw new AssertionError("Invalid descriptor length");
        result[next] = (byte) 0x80;
        long bitLength = (long) next * 8;
        for (int i = 0; i < 8; i++) result[312 + i] = (byte) (bitLength >>> (8 * i));
        return result;
    }

    private static int[] initialWords() {
        int[] words = new int[4];
        for (int i = 0; i < 4; i++) words[i] = littleEndian(INITIAL, 4 * i);
        return words;
    }

    private static int littleEndian(byte[] bytes, int offset) {
        return (bytes[offset] & 0xff) | (bytes[offset + 1] & 0xff) << 8
                | (bytes[offset + 2] & 0xff) << 16 | (bytes[offset + 3] & 0xff) << 24;
    }

    private static byte[] hex(String encoded) {
        byte[] decoded = new byte[encoded.length() / 2];
        for (int i = 0; i < decoded.length; i++) {
            decoded[i] = (byte) ((Character.digit(encoded.charAt(2 * i), 16) << 4)
                    | Character.digit(encoded.charAt(2 * i + 1), 16));
        }
        return decoded;
    }
}
