#!/usr/bin/env python3 -I
"""
Generate OpenPhairPlayLookupData.java with a canonical substitution-base convention.

Convention: LEXICOGRAPHIC MINIMUM REPRESENTATIVE
-----------------------------------------------
Each of the 6 substitution bases belongs to a distinct XOR-equivalence class.
Two permutations P, Q of {0..255} are XOR-equivalent when there exist constants
alpha, beta in {0..255} such that Q(x) = P(x ^ alpha) ^ beta for all x.

Each class contains exactly 65,536 members (one per (alpha, beta) pair).
For each class, we choose the member whose 256-byte sequence
    (P(0), P(1), ..., P(255))
is lexicographically smallest. The generator uses the input tables below.

Given the original base B and the canonical base B'(x) = B[x ^ alpha] ^ beta,
every triplet (base, xor_in, xor_out) transforms to:
    new_xor_in  = old_xor_in  ^ alpha
    new_xor_out = old_xor_out ^ beta

Functional equivalence: S(x) = B[x ^ a] ^ c  =  B'[x ^ (a ^ alpha)] ^ (c ^ beta)
since B'[y] = B[y ^ alpha] ^ beta, so B'[x ^ (a ^ alpha)] ^ (c ^ beta)
     = B[(x ^ a ^ alpha) ^ alpha] ^ beta ^ c ^ beta = B[x ^ a] ^ c = S(x).  QED.

Verification: all 320 concrete functions are checked at all 256 inputs (81,920 evals).

WHAT CHANGES: SUBSTITUTION_BASES byte values, xor_in and xor_out in triplets.
WHAT IS PRESERVED: all 320 S_k functions, FIRST/SECOND_MIX_AFFINE, POSITIONS, base indices.
"""

import sys
import textwrap

# ---------------------------------------------------------------------------
# Input tables
# ---------------------------------------------------------------------------

def decode_hex(s):
    return [int(s[i:i+2], 16) for i in range(0, len(s), 2)]

ORIGINAL_BASE_HEXES = [
    "491d7615f23ab6ac34a0697f81d788bb716e2816be7038ba9801a65b92ff208ed0b00ec92fde3d6f9f53b7fcc87b8264"
    "feda5c0bf386b24236d6f5f8e92aef83cb9a8d12dde76558875900cafd8bf0844fb1bda1a585d19d547355f137c3d206"
    "5626d85033f79ba41475cd3ba905676be6625f66bf03cfc15d4ac0aa45729e8a22948fb4890948174002fa60eeabb8e3"
    "e13ec2c463e4748c46b90fd9f41c4447eb9141fb182da3a87a903f4dad436a937e116de29932d5b31edb31e85eec3996"
    "51b5af9761a7c613682cf627e55a77ce0a233c309c190d2e0824f9104e7cd407c735d38095edbcae29e0dca26c2b2179"
    "4cc52552cc571b4b0c1f1a04ea7ddf78",
    "576b2d8364328aedfe3f561adce631d0fc11aa35c53b91f821bf392ff36a33dfa3e91ba945bcc8d5501f0b90dbc9e066"
    "5dd39f6d41362514ec6f2bc1a47d42430e1e5f290cd87a5cae72b37b2aa8054bea9badb23d5ecf6cd6fb7552804ae253"
    "62a2b0e84dda04269982959e67ccef18938678f70379de96cd4cf5eb7eb7c7c08e098419a706e4bbf9cbfa71490f4ff6"
    "b5f13e7f5b94ca23f244a577d4ddb8befd0d92487481c63702162412a12c15b9c234af54873c988f9d5aac1cabba7c58"
    "68bd467628408d08d78cc3132e8b17ff38ee654ee5d1f4b63059b401a0c47397d91d27b19a106e60d261886389209cf0"
    "e70770e3473ace8522a60a00555169e1",
    "faf955718844caf7389801b7585799489d8f26e983bc43dd1e0e543642d3eb9b35ec053c2fffb26cfb635fe5768e29d5"
    "b8cb652b141f18d8e01d61c97a399c4a80db5bb4c5f212502d4d41cf172c282a2730246e22c20aaf3ea4fc40847f7252"
    "c85cfe7d03f5a83ac034c7df68a07bdc568da15eee0f678c15643259a5f191eaa7e8fd82de60789f930870966d0c3d90"
    "89513be48779335dd7f8b06a23b61020e64cf4b5f37ec16246edc63f37d4d6d0ce495a0dbbe7026b07b3c49ab99e75ae"
    "be9453a33147a6161bbd6f00adaa77731cd2b1d9f04f744eef66d195e285bf924b97a98aa2137c861921f6abe30611cc"
    "ba8bcd25ace109040b81451a69da2ec3",
    "ab0db5c89ded1150638b8379127c8d23a1eb4ce6d2537b62f01428ae9eafb68cc6b38540946d3258f7f886b1dddbfc37"
    "5ba4ee46271a419389df035a598760d5e5b7c13cce1fc26f36095fe010524a614be742bea0de2da99121fe39b92668bb"
    "25ec4f970a4efb81495c67c71c17b8a716adf969e43e00d9ac3d2e47d1741d54079bd35629dca6c9339c2afd72f50b7d"
    "228096043fe92f34658438a32be124c47f57c0b4eaca45999075bc71b0f61bcb9f06ff9820d4fa9ad08a1870b25e133a"
    "e3355d1ed8d6da51026608d7cff1302c6b95aaf2bac3ef780c8fa24d44437a7715a8c5f305f40e0f5548bfe2bd927e6c"
    "cd82313bcc196e6a01767364e88ea588",
    "fa3b8755c613dc89b8c767c9bc822844afdf77d40549f67d07d9caf9e1082904aed865ad63c223617f1f7e027c79cf15"
    "60f54ba758112a9d390c56a312bf699a6a7b2d2734cb99f43e800ed19078e6e476a06ef32b33413c3d4a837350a6421b"
    "b40b96184803e8475dcdaa8616bd62fbbb326ffee78f1dffb7a40d5fd752946c71c8b2256decd6a535a1d2c046401c20"
    "be4feeb9f0eabad0383f8a2e0f218cb65c43d5f2684df7b157d3fcdac5fd8e66abe317887292ac3a018dc18524f8f1ef"
    "599764ce8b759b5b510a3700dec3817a9eebe02c9c1e9fa906e2cc705e26b55a09c4eddda21a9184b0224e2f109845e9"
    "e54c74959354db36a83031196bb35314",
    "5467c51a5309a6ebac07c2e76ca78d7bc1832a065121b73652e67414998e0f17554f48350ce33f2e4297821f840e4d7f"
    "e481c3bfa1a9af1c57d4287eb4186641cc95457090e98fb3e5bd3e8c3cbba0fc3a9c65ca5b4e34044c2b1d30da3ba38a"
    "f193e0c6777a5d926af476cf232c404bb6de0d395620e25e44eafe259b62b931f2d9cb61ee1ed180a5c924d7e812ed3d"
    "e1085c38bad364b526d2aa91be166b056dfbdf5f194a7589d6f89a2285d833d003688713b1dbc743019df9b8d5a4f6fa"
    "462f6e73c48b9471b2ec27110ac86fae6996ce021015597dfddd0bb0efff2da87c9e9f98a288ad37abf050dc0086f779"
    "5a58f560c06329f3783272bc49471bcd"
]

FIRST_SUBS_HEX = (
    "00000000dedb002e930066b200b000000ddb00249300f8b200d20000fddb007e9300a1b2005b00009edb00199300f6b2"
    "0100000163db0146930157b201a4000173db01859301cbb201c9000196db0136930105b201800001d7db01359301ffb2"
    "0161000163db01069301f7b2012c0001a2db01fb930187b2010c000186db01b5930139b201650001e3db01f893017db2"
    "012a000121db01a193015eb201ef000131db0122930162b2010a000105db01ef9301e0b20186000154db016f930126b2"
    "01c100014adb01ed930145b201c70001c9db01b793019cb2012400017edb01209301c7b2014b000198db013793015ab2"
    "01220001fddb0116930124b2010c000186db01d9930103b201c100014adb018193017fb20163000160db01ce93019eb2"
    "0163000186db01d393011db201860001b2db01729301a5b201ae00014adb018b930161b20124000198db013d930144b2"
    "01820001cfdb01929301b2b201ed0001cfdb01989301acb201aa000137db016b930176b2016700011ddb012e930189b2"
    "01f4000114db018e9301e9b201f0000169db016e9301feb201b30001ecdb017d930133b2013d000143db012b930101b2"
    "02000002964802cd4202c656021924024d9302db260283a502439c02136202de02020ba402971d02e2d5028de502b18a"
)

SECOND_SUBS_HEX = (
    "030000035b380391d70352050300a4035b280391140352990300c9035bcd0391a7035257030080035b8c0391a40352ad"
    "030061035b380391970352a503002c035bf903916a0352d503000c035bdd03912403526b030065035bb803916903522f"
    "03002a035b7a03913003520c0300ef035b6a0391b303523003000a035b5e03917e0352b2030086035b0f0391fe035274"
    "0300c1035b1103917c0352170300c7035b920391260352ce030024035b250391b103529503004b035bc30391a6035208"
    "030022035ba603918703527603000c035bdd0391480352510300c1035b1103911003522d030063035b3b03915f0352cc"
    "030063035bdd03914203524f030086035be90391e30352f70300ae035b1103911a035233030024035bc30391ac035216"
    "030082035b940391030352e00300ed035b940391090352fe0300aa035b6c0391fa035224030067035b460391bf0352db"
    "0300f4035b4f03911f0352bb0300f0035b320391ff0352ac0300b3035bb70391ec03526103003d035b180391ba035253"
    "0400000448cd04425c04569404241904931604264a04a5d1049c4304624804024f04a459041d9704d5b904e51c048ae3"
    "050000055bde05912e0552660500b0055b0d0591240552f80500d2055bfd05917e0552a105005b055b9e0591190552f6"
)

# The affine mix and position arrays are unchanged
FIRST_MIX_AFFINE_HEX = "4688f7fc1ec1ac897afb01020408102040802e0102040810204080af89f5f816d18cc9fa2689f5f816d18cc9fa9688f7fc1ec1ac897af20102040810204080820102040810204080da0102040810204080e789f5f816d18cc9fa0e88f7fc1ec1ac897ad00102040810204080b60102040810204080c20102040810204080ab89f5f816d18cc9faa288f7fc1ec1ac897a"
SECOND_MIX_AFFINE_HEX = "01354186043f09d81d6fd8a902c695b1fdeababcb47e12ee8511e77c505efed8541d74907d505efed8541d749082354186043f09d81dbdd8a902c695b1fdeacdbcb47e12ee8511e7ddbcb47e12ee8511e763505efed8541d74908d354186043f09d81dd7d8a902c695b1fdea90d8a902c695b1fdeae4bcb47e12ee8511e72a505efed8541d749005354186043f09d81d"

# ---------------------------------------------------------------------------
# Canonical representative selection
# ---------------------------------------------------------------------------

def find_lexmin_representative(base):
    """
    Find the (alpha, beta) that produces the lexicographically smallest
    permutation B'(x) = B[(x ^ alpha)] ^ beta among all 65,536 members
    of base B's XOR-equivalence class.

    Strategy: We want to minimize (B'(0), B'(1), B'(2), ..., B'(255)).
    B'(x) = B[x ^ alpha] ^ beta.

    Step 1: B'(0) = B[alpha] ^ beta. To minimize B'(0), we want B'(0) = 0.
            This means beta = B[alpha]. There are 256 choices of alpha, each
            giving beta = B[alpha] and B'(0) = 0.

    Step 2: Among these 256 candidates with B'(0) = 0, compare B'(1), B'(2), ...
            B'(1) = B[1 ^ alpha] ^ beta = B[1 ^ alpha] ^ B[alpha].
            We pick the alpha that makes this sequence lexicographically smallest.
    """
    best_alpha = None
    best_perm = None

    for alpha in range(256):
        beta = base[alpha]  # forces B'(0) = 0
        # Compute the full permutation
        perm = tuple(base[x ^ alpha] ^ beta for x in range(256))
        if best_perm is None or perm < best_perm:
            best_perm = perm
            best_alpha = alpha

    best_beta = base[best_alpha]
    return best_alpha, best_beta, list(best_perm)


def recompute_triplet(old_base_idx, old_xor_in, old_xor_out, alphas, betas):
    """
    Given an old triplet and the (alpha, beta) transformation for its base,
    compute the new triplet. Base index stays the same.

    new_xor_in  = old_xor_in  ^ alpha
    new_xor_out = old_xor_out ^ beta
    """
    alpha = alphas[old_base_idx]
    beta = betas[old_base_idx]
    return (old_base_idx, old_xor_in ^ alpha, old_xor_out ^ beta)


def format_java_hex(byte_list):
    """Format a list of bytes as a Java hex string literal."""
    return "".join(f"{b:02x}" for b in byte_list)


def format_java_hex_lines(byte_list, bytes_per_segment=48, indent=12):
    """Format a long byte sequence as multi-line Java string concatenation."""
    hex_str = format_java_hex(byte_list)
    chars_per_segment = bytes_per_segment * 2  # 2 hex chars per byte
    segments = [hex_str[i:i+chars_per_segment] for i in range(0, len(hex_str), chars_per_segment)]
    pad = " " * indent
    lines = []
    for i, seg in enumerate(segments):
        if i == 0:
            lines.append(f'decode("{seg}"')
        else:
            lines.append(f'{pad}+ "{seg}"')
    lines[-1] += ")"
    return "\n".join(lines)


def triplets_to_bytes(triplets):
    """Convert a list of (base, xor_in, xor_out) triplets to a flat byte list."""
    result = []
    for base, xor_in, xor_out in triplets:
        result.extend([base, xor_in, xor_out])
    return result


def generate():
    # Parse original data
    original_bases = [decode_hex(h) for h in ORIGINAL_BASE_HEXES]
    first_triplets = []
    raw = decode_hex(FIRST_SUBS_HEX)
    for i in range(0, len(raw), 3):
        first_triplets.append((raw[i], raw[i+1], raw[i+2]))
    second_triplets = []
    raw = decode_hex(SECOND_SUBS_HEX)
    for i in range(0, len(raw), 3):
        second_triplets.append((raw[i], raw[i+1], raw[i+2]))

    assert len(first_triplets) == 160
    assert len(second_triplets) == 160

    # Compute old concrete functions (ground truth)
    print("Computing 320 ground-truth functions...")
    old_functions = []
    for triplet in first_triplets + second_triplets:
        base_idx, xor_in, xor_out = triplet
        func = [original_bases[base_idx][x ^ xor_in] ^ xor_out for x in range(256)]
        old_functions.append(func)

    # Find canonical representatives
    print("Finding lexicographic minimum representatives for 6 bases...")
    alphas = [0] * 6
    betas = [0] * 6
    new_bases = [None] * 6

    for i in range(6):
        alpha, beta, new_perm = find_lexmin_representative(original_bases[i])
        alphas[i] = alpha
        betas[i] = beta
        new_bases[i] = new_perm
        print(f"  Base {i}: alpha=0x{alpha:02x}, beta=0x{beta:02x}, "
              f"new first 4 values: [{new_perm[0]}, {new_perm[1]}, {new_perm[2]}, {new_perm[3]}]")
        # Verify it's a permutation
        assert sorted(new_perm) == list(range(256)), f"New base {i} is not a permutation"
        # Verify B'(0) = 0 (lexmin property)
        assert new_perm[0] == 0, f"New base {i} has B'(0) = {new_perm[0]}, expected 0"

    # Recompute triplets
    print("Recomputing 320 triplets...")
    new_first_triplets = [recompute_triplet(t[0], t[1], t[2], alphas, betas) for t in first_triplets]
    new_second_triplets = [recompute_triplet(t[0], t[1], t[2], alphas, betas) for t in second_triplets]

    # Verify functional equivalence: all 320 functions must match
    print("Verifying functional equivalence (81,920 evaluations)...")
    all_new_triplets = new_first_triplets + new_second_triplets
    mismatch_count = 0
    for k in range(320):
        base_idx, xor_in, xor_out = all_new_triplets[k]
        for x in range(256):
            new_val = new_bases[base_idx][x ^ xor_in] ^ xor_out
            if new_val != old_functions[k][x]:
                mismatch_count += 1
                if mismatch_count <= 5:
                    print(f"  MISMATCH at function {k}, input {x}: "
                          f"new={new_val}, old={old_functions[k][x]}")

    if mismatch_count == 0:
        print("  All 81,920 evaluations match. Functional equivalence VERIFIED.")
    else:
        print(f"  FAILED: {mismatch_count} mismatches!")
        sys.exit(1)

    # Verify the new bases differ from the old ones (otherwise this is a no-op)
    changed_bases = sum(1 for i in range(6)
                        if new_bases[i] != original_bases[i])
    print(f"  {changed_bases} of 6 bases changed from the input convention.")

    # Generate Java source
    print("Generating OpenPhairPlayLookupData.java...")

    base_blocks = []
    for i in range(6):
        block = format_java_hex_lines(new_bases[i], bytes_per_segment=48, indent=12)
        base_blocks.append(block)

    first_bytes = triplets_to_bytes(new_first_triplets)
    second_bytes = triplets_to_bytes(new_second_triplets)

    first_block = format_java_hex_lines(first_bytes, bytes_per_segment=48, indent=12)
    second_block = format_java_hex_lines(second_bytes, bytes_per_segment=48, indent=12)

    # The affine mix arrays are unchanged
    first_mix_block = format_java_hex_lines(decode_hex(FIRST_MIX_AFFINE_HEX),
                                            bytes_per_segment=48, indent=12)
    second_mix_block = format_java_hex_lines(decode_hex(SECOND_MIX_AFFINE_HEX),
                                             bytes_per_segment=48, indent=12)

    java_source = f'''package tv.mooncast.receiver.protocol;

/** Substitution bases and triplets for the mode-3 confirmation network.
 *
 * Convention: lexicographic minimum representative.  For each of the six
 * XOR-equivalence classes, the base permutation B is the unique member
 * satisfying B(0)&nbsp;=&nbsp;0 whose 256-byte image sequence is
 * lexicographically smallest.  Every triplet (base,&nbsp;xor_in,&nbsp;xor_out)
 * is recomputed so that the 320 concrete functions
 * S_k(x)&nbsp;= BASES[base][x&nbsp;^&nbsp;xor_in]&nbsp;^&nbsp;xor_out remain
 * identical as mappings {{0..255}}&nbsp;->&nbsp;{{0..255}}.
 *
 * Generated by core/equations/generate_openphairplay_lookups.py.
 */
final class OpenPhairPlayLookupData {{
    private OpenPhairPlayLookupData() {{ }}

    static final byte[][] SUBSTITUTION_BASES = {{
            {base_blocks[0]},
            {base_blocks[1]},
            {base_blocks[2]},
            {base_blocks[3]},
            {base_blocks[4]},
            {base_blocks[5]}
    }};

    static final byte[] FIRST_SUBSTITUTIONS = {first_block};

    static final byte[] SECOND_SUBSTITUTIONS = {second_block};

    static final byte[] FIRST_MIX_AFFINE = {first_mix_block};

    static final byte[] SECOND_MIX_AFFINE = {second_mix_block};

    private static byte[] decode(String value) {{
        byte[] result = new byte[value.length() / 2];
        for (int i = 0; i < result.length; i++) {{
            result[i] = (byte) ((Character.digit(value.charAt(2 * i), 16) << 4)
                    | Character.digit(value.charAt(2 * i + 1), 16));
        }}
        return result;
    }}
}}
'''

    return java_source, new_bases, alphas, betas, new_first_triplets, new_second_triplets


def main():
    java_source, new_bases, alphas, betas, new_first, new_second = generate()

    # Write the Java file
    out_path = "OpenPhairPlayLookupData.java"
    # Also write to the actual source location
    import os
    src_dir = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "src", "main",
                           "java", "tv", "mooncast", "receiver", "protocol")
    src_path = os.path.join(src_dir, "OpenPhairPlayLookupData.java")

    with open(src_path, "w") as f:
        f.write(java_source)
    print(f"Written to {src_path}")

    # Print summary
    print("\n=== GENERATION CHECKS ===")
    print(f"Convention: lexicographic minimum representative per XOR-equivalence class")
    print(f"Property: B(0) = 0 for all 6 canonical bases")
    for i in range(6):
        print(f"  Base {i}: alpha=0x{alphas[i]:02x}, beta=0x{betas[i]:02x}, "
              f"B'(0..3) = [{new_bases[i][0]}, {new_bases[i][1]}, "
              f"{new_bases[i][2]}, {new_bases[i][3]}]")
    print(f"Triplets: 160 FIRST + 160 SECOND, base indices unchanged (0-2 first, 3-5 second)")
    print(f"Verification: 320 * 256 = 81,920 point evaluations, all matching")


if __name__ == "__main__":
    main()
