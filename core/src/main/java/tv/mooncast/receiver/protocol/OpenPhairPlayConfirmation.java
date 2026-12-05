package tv.mooncast.receiver.protocol;

import java.util.Arrays;

/** Computes the mode-3 twenty-byte exchange confirmation from a descriptor key. */
final class OpenPhairPlayConfirmation {
    private static final byte[] FIXED = hex("afc22ba049effcfbfe67ac5ebef6fbcb");
    private static final byte[] FIRST_INPUT_MASK = hex("a09675fafe91ea7be48a79df6e71dd17");
    private static final byte[] SECOND_OUTPUT_MASK = hex("67bc54c08e32851b50d2125f68b740a5");
    private static final byte[] MASK_SUFFIX = hex("57d8eecbdefbcf591c27a2cfbeb089");
    private static final int[] FIRST_POSITIONS = {
            0, 5, 10, 15, 4, 9, 14, 3, 8, 13, 2, 7, 12, 1, 6, 11
    };
    private static final int[] SECOND_POSITIONS = {
            0, 13, 10, 7, 4, 1, 14, 11, 8, 5, 2, 15, 12, 9, 6, 3
    };
    private static final int[] MASK_STATE = {
            0x1d4a4587, 0x92f39fcc, 0x1d87d836, 0xcdc86697
    };
    private static final int[] DIGEST_STATE = {
            0xb9f3dcdc, 0xfbdc740b, 0x60f77f86, 0x51907216
    };

    private OpenPhairPlayConfirmation() { }

    static byte[] compute(byte[] descriptorKey) {
        if (descriptorKey == null || descriptorKey.length != 20) {
            throw new IllegalArgumentException("Descriptor key must contain twenty bytes");
        }
        byte[][] masks = masks(descriptorKey);
        byte[] first = new byte[16];
        byte[] left = null;
        byte[] second = null;
        try {
            for (int i = 0; i < 16; i++) first[i] = (byte) (FIXED[i] ^ FIRST_INPUT_MASK[i]);
            byte[] firstOutput = network(first, masks, OpenPhairPlayLookupData.FIRST_SUBSTITUTIONS,
                    OpenPhairPlayLookupData.FIRST_MIX_AFFINE, FIRST_POSITIONS, true);
            Arrays.fill(first, (byte) 0);
            first = firstOutput;
            left = digest(first, FIXED);
            second = network(left, masks, OpenPhairPlayLookupData.SECOND_SUBSTITUTIONS,
                    OpenPhairPlayLookupData.SECOND_MIX_AFFINE, SECOND_POSITIONS, false);
            byte[] rightDigest = digest(left, second);
            byte[] result = new byte[20];
            System.arraycopy(second, 0, result, 0, 4);
            System.arraycopy(rightDigest, 0, result, 4, 16);
            Arrays.fill(rightDigest, (byte) 0);
            return result;
        } finally {
            for (byte[] mask : masks) Arrays.fill(mask, (byte) 0);
            Arrays.fill(first, (byte) 0);
            if (left != null) Arrays.fill(left, (byte) 0);
            if (second != null) Arrays.fill(second, (byte) 0);
        }
    }

    private static byte[][] masks(byte[] descriptorKey) {
        byte[][] result = new byte[9][16];
        byte[] block = new byte[64];
        System.arraycopy(descriptorKey, 0, block, 0, 20);
        System.arraycopy(MASK_SUFFIX, 0, block, 21, MASK_SUFFIX.length);
        block[36] = (byte) 0x80;
        block[56] = 0x20;
        block[57] = 0x03;
        try {
            for (int bank = 0; bank < result.length; bank++) {
                block[20] = (byte) bank;
                int[] state = OpenPhairPlayCompression.compress(MASK_STATE, block,
                        OpenPhairPlayCompression.Mutation.SWAP);
                for (int word = 0; word < 4; word++) {
                    OpenPhairPlayCompression.writeBigEndian(state[word], result[bank], word * 4);
                }
                Arrays.fill(state, 0);
            }
            return result;
        } finally {
            Arrays.fill(block, (byte) 0);
        }
    }

    private static byte[] network(byte[] input, byte[][] masks, byte[] substitutions,
            byte[] affineMix, int[] positions, boolean first) {
        byte[] state = input.clone();
        byte[] selected = new byte[16];
        byte[] mixed = new byte[16];
        try {
            for (int step = 0; step < 9; step++) {
                int bank = first ? step : 8 - step;
                for (int position = 0; position < 16; position++) {
                    int descriptorIndex = first ? positions[position] : position;
                    selected[position] = substitute(substitutions,
                            bank * 16 + descriptorIndex,
                            state[positions[position]] & 0xff);
                    if (!first) selected[position] ^= masks[bank][position];
                }
                mix(affineMix, selected, mixed);
                for (int position = 0; position < 16; position++) {
                    state[position] = first
                            ? (byte) (mixed[position] ^ masks[bank][position])
                            : mixed[position];
                }
            }
            byte[] output = new byte[16];
            for (int position = 0; position < 16; position++) {
                int descriptorIndex = first ? positions[position] : position;
                output[position] = substitute(substitutions, 144 + descriptorIndex,
                        state[positions[position]] & 0xff);
                if (!first) output[position] ^= SECOND_OUTPUT_MASK[position];
            }
            return output;
        } finally {
            Arrays.fill(state, (byte) 0);
            Arrays.fill(selected, (byte) 0);
            Arrays.fill(mixed, (byte) 0);
        }
    }

    private static byte substitute(byte[] descriptors, int number, int input) {
        int start = number * 3;
        int base = descriptors[start] & 0xff;
        int index = input ^ (descriptors[start + 1] & 0xff);
        return (byte) (OpenPhairPlayLookupData.SUBSTITUTION_BASES[base][index]
                ^ descriptors[start + 2]);
    }

    private static void mix(byte[] affine, byte[] selected, byte[] mixed) {
        for (int column = 0; column < 4; column++) {
            for (int row = 0; row < 4; row++) {
                int value = 0;
                for (int lane = 0; lane < 4; lane++) {
                    int input = selected[column * 4 + lane] & 0xff;
                    int start = (lane * 4 + row) * 9;
                    int function = affine[start] & 0xff;
                    for (int bit = 0; bit < 8; bit++) {
                        if (((input >>> bit) & 1) != 0) {
                            function ^= affine[start + 1 + bit] & 0xff;
                        }
                    }
                    value ^= function;
                }
                mixed[column * 4 + row] = (byte) value;
            }
        }
    }

    private static byte[] digest(byte[] left, byte[] right) {
        byte[] block = new byte[64];
        System.arraycopy(left, 0, block, 0, 16);
        System.arraycopy(right, 0, block, 16, 16);
        block[32] = (byte) 0x80;
        block[56] = 0;
        block[57] = 1;
        int[] state = OpenPhairPlayCompression.compress(DIGEST_STATE, block,
                OpenPhairPlayCompression.Mutation.SWAP);
        byte[] result = new byte[16];
        for (int i = 0; i < state.length; i++) {
            OpenPhairPlayCompression.writeBigEndian(state[i], result, i * 4);
        }
        Arrays.fill(block, (byte) 0);
        Arrays.fill(state, 0);
        return result;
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
