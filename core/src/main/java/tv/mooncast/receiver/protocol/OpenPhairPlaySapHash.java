package tv.mooncast.receiver.protocol;

import java.util.Arrays;

/** Self-contained mode 3 SAP hash over one logical 64-byte protocol block. */
final class OpenPhairPlaySapHash {
    private static final byte[] HASH_INITIAL = hex("965fc653f846cc18dfbeb2f838d7ec2203d1208f");
    private static final byte[] MATRIX_INITIAL = hex(
            "4354627a18c3d6b39a56f61c143f0c1d3b3683b139514aaa093efe44afdec3209d423a");
    private static final byte[] SEED = hex("ed25d1bbbc279f02a2a911000cb352c0bde31b49c7");

    private OpenPhairPlaySapHash() { }

    static byte[] hash(byte[] block) {
        if (block == null || block.length != 64) {
            throw new IllegalArgumentException("Mode 3 hash needs one 64-byte block");
        }
        byte[] hash = HASH_INITIAL.clone();
        byte[] matrix = MATRIX_INITIAL.clone();
        byte[] work = new byte[210];
        byte[] aux = null;
        try {
            for (int i = 0; i < work.length; i++) work[i] = block[(i & 63) ^ 3];
            scramble(work);
            aux = OpenPhairPlayDirectComputation.apply(hash, matrix, work, SEED);
            return finish(hash, matrix, work, aux);
        } finally {
            Arrays.fill(hash, (byte) 0);
            Arrays.fill(matrix, (byte) 0);
            Arrays.fill(work, (byte) 0);
            if (aux != null) Arrays.fill(aux, (byte) 0);
        }
    }

    private static void scramble(byte[] work) {
        for (int i = 0; i < 840; i++) {
            int x = work[Integer.remainderUnsigned(i - 155, 210)] & 0xff;
            int y = work[Integer.remainderUnsigned(i - 57, 210)] & 0xff;
            int z = work[Integer.remainderUnsigned(i - 13, 210)] & 0xff;
            int at = i % 210;
            int current = work[at] & 0xff;
            work[at] = (byte) (rotate(y, 5) + (rotate(z, 3) ^ current)
                    - rotate(x, 7));
        }
    }

    private static byte[] finish(byte[] hash, byte[] matrix, byte[] work, byte[] aux) {
        if (aux.length != 10) throw new IllegalStateException("Invalid mode 3 auxiliary state");
        byte[] output = new byte[16];
        Arrays.fill(output, (byte) 0xe1);
        for (int i = 0; i < 3; i++) output[i] = (byte) ((aux[i] & 0xff) + 0xe1);
        output[3] = 0x3d;
        for (int i = 4; i < 11; i++) output[i] = (byte) ((aux[i - 1] & 0xff) + 0xe1);
        for (int i = 0; i < hash.length; i++) output[i & 15] ^= hash[i];
        for (int i = 0; i < matrix.length; i++) output[i & 15] ^= matrix[i];
        for (int i = 0; i < work.length; i++) output[i & 15] ^= work[i];
        for (int i = 0; i < 256; i++) {
            int at = i & 15;
            output[at] ^= (byte) (rotate(output[(i - 7) & 15] & 0xff, 1)
                    ^ rotate(output[(i - 5) & 15] & 0xff, 6)
                    ^ rotate(output[(i - 1) & 15] & 0xff, 5));
        }
        return output;
    }

    private static int rotate(int value, int amount) {
        return ((value << amount) | (value >>> (8 - amount))) & 0xff;
    }

    private static byte[] hex(String encoded) {
        byte[] result = new byte[encoded.length() / 2];
        for (int i = 0; i < result.length; i++) {
            result[i] = (byte) ((Character.digit(encoded.charAt(2 * i), 16) << 4)
                    | Character.digit(encoded.charAt(2 * i + 1), 16));
        }
        return result;
    }
}
