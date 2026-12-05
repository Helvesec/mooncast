package tv.mooncast.receiver.protocol;

import java.util.Arrays;

/** The 64-round, schedule-mutating compression defined by the mode-3 contract. */
final class OpenPhairPlayCompression {
    enum Mutation { KDF, CYCLE, SWAP }

    private static final int[] ROTATIONS = new int[64];
    private static final int[] SINE = new int[64];
    private static final int[][] ROTATION_GROUPS = {
            { 7, 12, 17, 22 }, { 5, 9, 14, 20 },
            { 4, 11, 16, 23 }, { 6, 10, 15, 21 }
    };

    static {
        for (int round = 0; round < 64; round++) {
            ROTATIONS[round] = ROTATION_GROUPS[round / 16][round & 3];
            SINE[round] = (int) (long) Math.floor(Math.abs(Math.sin(round + 1))
                    * 0x1_0000_0000L);
        }
    }

    private OpenPhairPlayCompression() { }

    static int[] compress(int[] initial, byte[] block, Mutation mutation) {
        if (initial == null || initial.length != 4 || block == null || block.length != 64
                || mutation == null) {
            throw new IllegalArgumentException("Compression requires four words and one block");
        }
        int[] words = new int[16];
        for (int i = 0; i < words.length; i++) words[i] = readBigEndian(block, i * 4);
        int a = initial[0];
        int b = initial[1];
        int c = initial[2];
        int d = initial[3];
        try {
            for (int round = 0; round < 64; round++) {
                int function;
                int index;
                if (round < 16) {
                    function = (b & c) | (~b & d);
                    index = round;
                } else if (round < 32) {
                    function = (d & b) | (~d & c);
                    index = (5 * round + 1) & 15;
                } else if (round < 48) {
                    function = b ^ c ^ d;
                    index = (3 * round + 5) & 15;
                } else {
                    function = c ^ (b | ~d);
                    index = (7 * round) & 15;
                }
                int next = b + Integer.rotateLeft(
                        a + function + SINE[round] + words[index], ROTATIONS[round]);
                a = d;
                d = c;
                c = b;
                b = next;
                if (round == 31) mutate(words, a, b, c, d, mutation);
            }
            return new int[] {
                    initial[0] + a, initial[1] + b,
                    initial[2] + c, initial[3] + d
            };
        } finally {
            Arrays.fill(words, 0);
        }
    }

    private static void mutate(int[] words, int a, int b, int c, int d,
            Mutation mutation) {
        int[] positions = {
                nibble(a, 0), nibble(b, 0), nibble(c, 0), nibble(d, 0),
                nibble(a, 1), nibble(b, 1), nibble(c, 1), nibble(d, 1)
        };
        if (mutation == Mutation.KDF) {
            exchange(words, positions[0], positions[1]);
            exchange(words, positions[2], positions[3]);
            for (int n = 1; n <= 3; n++) exchange(words, nibble(a, n), nibble(b, n));
        } else if (mutation == Mutation.CYCLE) {
            int first = words[positions[0]];
            for (int i = 0; i < positions.length - 1; i++) {
                words[positions[i]] = words[positions[i + 1]];
            }
            words[positions[positions.length - 1]] = first;
        } else {
            for (int i = 0; i < positions.length; i++) {
                exchange(words, i, positions[i]);
            }
        }
    }

    private static int nibble(int word, int index) {
        return (word >>> (index * 4)) & 15;
    }

    private static void exchange(int[] values, int left, int right) {
        int value = values[left];
        values[left] = values[right];
        values[right] = value;
    }

    private static int readBigEndian(byte[] bytes, int start) {
        return (bytes[start] & 0xff) << 24 | (bytes[start + 1] & 0xff) << 16
                | (bytes[start + 2] & 0xff) << 8 | (bytes[start + 3] & 0xff);
    }

    static void writeBigEndian(int value, byte[] bytes, int start) {
        bytes[start] = (byte) (value >>> 24);
        bytes[start + 1] = (byte) (value >>> 16);
        bytes[start + 2] = (byte) (value >>> 8);
        bytes[start + 3] = (byte) value;
    }
}
