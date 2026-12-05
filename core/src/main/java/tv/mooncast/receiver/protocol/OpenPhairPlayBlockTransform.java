package tv.mooncast.receiver.protocol;

import java.util.Arrays;

/** The measured four-mode permutations and eight-block CBC SAP framing. */
final class OpenPhairPlayBlockTransform {
    private static final byte[] MODE0_IV = hex("5752f1b7549d8f870c10485a6088cadb");
    private static final byte[] MODE1_IV = hex("df7b1563f005587752a90402b9a39295");
    private static final byte[] MODE2_IV = hex("68b54611fb04de676c968efb8c9db0c9");
    private static final byte[] IV = hex("27078b2123361e7adc9d0b115354690d");
    private static final byte[] FIRST = hex("d30dfdb563def72b012ead72884dca25");
    private static final byte[] LAST = hex("cd5ecf47e9af289b51188f68d085eb69");
    private static final byte[][] MIDDLE = {
            hex("f6a223b4f01d8a7927a7c965de554de0"),
            hex("0cd1515d43246c87fc2f494364a4cfbc"),
            hex("d66e3bdd6c7f1b811f90291984b5eaee"),
            hex("530d7ae85b3040569f13130f18fbb1e5"),
            hex("0784c47a9fe10f3d5ea5432ecdd9f585"),
            hex("b9b0368eb7d134d90ebd1b94b255a4fb"),
            hex("b2a4352534066fdec1ce38db3d8c3b85"),
            hex("0b317a942520622d89578e9fe5a13fc3"),
            hex("bdf569e6befc1d2fc08baf733f1d176a")
    };
    private static final byte[][] MODE0_MIDDLE = {
            hex("6af008a6ae5118268acccb4357d1e711"),
            hex("c6b579e0dfce8114d41d91c868513be3"),
            hex("bafc24065ebc9cf6131652de75afd0de"),
            hex("81a8b516836ee6493cccc125db99e0ec"),
            hex("781b6ceb300cfe8f3c0c54c92dc7e2a3"),
            hex("594cc871ad4a3dd851a884b0ed048f5c"),
            hex("afea245eae1f2de557bb511b17ddcc3d"),
            hex("8e7a945569c09856533872ca6a3a00de"),
            hex("f3ca31810cb6201b24b5c7e4ee108bc0")
    };
    private static final byte[][] MODE1_MIDDLE = {
            hex("1b9018bea49613e86ab413627c84a766"),
            hex("c94c1dc55c8bbb04a940f640f420eba5"),
            hex("d5664239df63981372b7a8b2360b160b"),
            hex("462cd7af87b8005a47157e32644557cf"),
            hex("f0c0ac26f01988a8573d39e298f97f6a"),
            hex("9407abf947788ceada25ee558333edb6"),
            hex("3f820f9ed823ce2f7722c4bab1d2e335"),
            hex("71fca0ff354f8991109961878bfa7cfb"),
            hex("566c98381eedcfe7954f7213f61fc87e")
    };
    private static final byte[][] MODE2_MIDDLE = {
            hex("2ab2ebe11496a9655dd1b28a9910ee30"),
            hex("9cbc01d64fa41ca1f705a0ef7fb47934"),
            hex("08f02908920c5b348d32d3470b07705b"),
            hex("8735404470486fa4a42b04fbfde11e3c"),
            hex("d8eba4780f69653dfc7d2b4fbfb1ac68"),
            hex("a74a7a6696be42e1b884e1acff1311a4"),
            hex("cc7a007cd8a3f330d3f17ba3437d52cd"),
            hex("1edeff958a6254b20114cfddc02a48f8"),
            hex("3a36f4e069e1907b2c8c779be7336c09")
    };
    private static final byte[] BOX = new byte[256];
    private static final byte[] INVERSE_BOX = new byte[256];

    static {
        for (int n = 0; n < 256; n++) {
            int inverse = n == 0 ? 0 : power(n, 254);
            int value = inverse ^ rotateByte(inverse, 1) ^ rotateByte(inverse, 2)
                    ^ rotateByte(inverse, 3) ^ rotateByte(inverse, 4) ^ 0x63;
            BOX[n] = (byte) value;
            INVERSE_BOX[value] = (byte) n;
        }
    }

    private OpenPhairPlayBlockTransform() { }

    static byte[] encryptSap(byte[] clear) {
        return encryptSap(clear, 3);
    }

    static byte[] encryptSap(byte[] clear, int mode) {
        return cbc(clear, true, mode);
    }

    static byte[] decryptSap(byte[] encrypted) {
        return decryptSap(encrypted, 3);
    }

    static byte[] decryptSap(byte[] encrypted, int mode) {
        return cbc(encrypted, false, mode);
    }

    private static byte[] cbc(byte[] input, boolean encrypt, int mode) {
        if (input == null || input.length != 128) {
            throw new IllegalArgumentException("SAP must contain eight complete blocks");
        }
        byte[] initial;
        byte[][] middle;
        switch (mode) {
            case 0:
                initial = MODE0_IV;
                middle = MODE0_MIDDLE;
                break;
            case 1:
                initial = MODE1_IV;
                middle = MODE1_MIDDLE;
                break;
            case 2:
                initial = MODE2_IV;
                middle = MODE2_MIDDLE;
                break;
            case 3:
                initial = IV;
                middle = MIDDLE;
                break;
            default:
                throw new IllegalArgumentException("Unsupported SAP mode");
        }
        byte[] output = new byte[128];
        byte[] previous = initial.clone();
        byte[] block = new byte[16];
        try {
            for (int offset = 0; offset < input.length; offset += 16) {
                System.arraycopy(input, offset, block, 0, 16);
                if (encrypt) {
                    xor(block, previous);
                    permute(block, true, middle);
                    System.arraycopy(block, 0, output, offset, 16);
                    System.arraycopy(block, 0, previous, 0, 16);
                } else {
                    permute(block, false, middle);
                    xor(block, previous);
                    System.arraycopy(block, 0, output, offset, 16);
                    System.arraycopy(input, offset, previous, 0, 16);
                }
            }
            return output;
        } finally {
            Arrays.fill(previous, (byte) 0);
            Arrays.fill(block, (byte) 0);
        }
    }

    private static void permute(byte[] block, boolean encrypt, byte[][] middle) {
        if (encrypt) {
            xor(block, FIRST);
            substituteAndShift(block, false);
            for (byte[] key : middle) {
                columns(block, false);
                xor(block, key);
                substituteAndShift(block, false);
            }
            xor(block, LAST);
        } else {
            xor(block, LAST);
            for (int round = middle.length - 1; round >= 0; round--) {
                substituteAndShift(block, true);
                xor(block, middle[round]);
                columns(block, true);
            }
            substituteAndShift(block, true);
            xor(block, FIRST);
        }
    }

    private static void substituteAndShift(byte[] state, boolean inverse) {
        byte[] original = state.clone();
        try {
            for (int row = 0; row < 4; row++) {
                for (int column = 0; column < 4; column++) {
                    int sourceColumn = inverse ? (column + 4 - row) & 3 : (column + row) & 3;
                    int source = original[4 * sourceColumn + row] & 0xff;
                    state[4 * column + row] = inverse
                            ? INVERSE_BOX[source] : BOX[source];
                }
            }
        } finally {
            Arrays.fill(original, (byte) 0);
        }
    }

    private static void columns(byte[] state, boolean inverse) {
        for (int column = 0; column < 4; column++) {
            int start = 4 * column;
            int a = state[start] & 0xff;
            int b = state[start + 1] & 0xff;
            int c = state[start + 2] & 0xff;
            int d = state[start + 3] & 0xff;
            if (inverse) {
                state[start] = (byte) (multiply(a, 14) ^ multiply(b, 11)
                        ^ multiply(c, 13) ^ multiply(d, 9));
                state[start + 1] = (byte) (multiply(a, 9) ^ multiply(b, 14)
                        ^ multiply(c, 11) ^ multiply(d, 13));
                state[start + 2] = (byte) (multiply(a, 13) ^ multiply(b, 9)
                        ^ multiply(c, 14) ^ multiply(d, 11));
                state[start + 3] = (byte) (multiply(a, 11) ^ multiply(b, 13)
                        ^ multiply(c, 9) ^ multiply(d, 14));
            } else {
                state[start] = (byte) (multiply(a, 2) ^ multiply(b, 3) ^ c ^ d);
                state[start + 1] = (byte) (a ^ multiply(b, 2) ^ multiply(c, 3) ^ d);
                state[start + 2] = (byte) (a ^ b ^ multiply(c, 2) ^ multiply(d, 3));
                state[start + 3] = (byte) (multiply(a, 3) ^ b ^ c ^ multiply(d, 2));
            }
        }
    }

    private static int multiply(int a, int b) {
        int result = 0;
        for (int bit = 0; bit < 8; bit++) {
            if ((b & 1) != 0) result ^= a;
            a = ((a << 1) ^ ((a & 0x80) != 0 ? 0x1b : 0)) & 0xff;
            b >>>= 1;
        }
        return result;
    }

    private static int power(int base, int exponent) {
        int value = 1;
        for (int bit = 7; bit >= 0; bit--) {
            value = multiply(value, value);
            if (((exponent >>> bit) & 1) != 0) value = multiply(value, base);
        }
        return value;
    }

    private static int rotateByte(int value, int shift) {
        return ((value << shift) | (value >>> (8 - shift))) & 0xff;
    }

    private static void xor(byte[] target, byte[] mask) {
        for (int i = 0; i < target.length; i++) target[i] ^= mask[i];
    }

    private static byte[] hex(String value) {
        byte[] decoded = new byte[value.length() / 2];
        for (int i = 0; i < decoded.length; i++) {
            decoded[i] = (byte) ((Character.digit(value.charAt(i * 2), 16) << 4)
                    | Character.digit(value.charAt(i * 2 + 1), 16));
        }
        return decoded;
    }
}
