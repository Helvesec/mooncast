package tv.mooncast.receiver.media;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads the index of an MP4 file the player itself fetches, from the bytes of the file
 * as the player reads them, and tells two things of it: whether the file is one of
 * protected content, and what it holds to be played ({@link Described}). Protected
 * content is never played and its key is never asked for: the video fails, and its
 * sender takes it back.
 *
 * <p>media3 would not say so by itself for a file that is not in fragments: it reads
 * the tracks as if they were in clear, and the decoders are fed noise. Measured on the
 * bench with a file of 10 s encrypted by ffmpeg ("cenc"): nothing shown, nothing heard,
 * the player never ready, and its sender on "loading" before a black screen for the 30 s
 * a video is given to load. A file in fragments is refused by media3 itself, in other
 * words; with this both are refused in the same ones.
 *
 * <p>An MP4 file is a row of boxes, each with its length and a name of four letters.
 * The box "moov" is its index: one "trak" for each track, and deep in it ("mdia",
 * "minf", "stbl", "stsd") the description of how the track is coded. A track of
 * protected content is described as "encv" (pictures), "enca" (sound), "enct" or "encs"
 * in place of the name of its coding, with the scheme of the protection in a box "schm"
 * (ISO/IEC 14496-12 and 23001-7). This follows the row to the index, wherever in the
 * file it is, keeps the index and reads the descriptions.
 *
 * <p>What the file holds is read in the same boxes, because media3 does not say all of
 * it. A track whose coding media3 has no reader for is left out by media3 without a
 * word, as if the file did not have it. Measured on the bench with a MOV file of H.264
 * pictures and a sound coded "ima4": the pictures played to their end without a sound and
 * the sender was told "playing"; and with one of pictures coded "jpeg" and an AAC sound:
 * the sound played over the screen of a sound alone. Whoever compares what the file
 * holds with what media3 read sees that a track is missing.
 *
 * <p>It is given every piece of the file the player reads, with where in the file the
 * piece is: the player reads on from the start, and jumps to the index when it is at
 * the end. It takes what it waits for and passes over the rest. What is no MP4 file,
 * what it does not understand, and an index longer than it keeps are let through: it
 * then says nothing, as for a file in clear. It knows nothing of media3 itself, so it is
 * tested without one.
 *
 * <p>Not thread-safe: called on the one thread that loads the file.
 */
final class Mp4Guard {
    /** The longest index that is kept; the one of a film of two hours is a few megabytes. */
    static final int LONGEST_INDEX = 32 * 1024 * 1024;

    private final int longestIndex;
    /** Where in the file the next byte this waits for is. */
    private long wanted;
    /** Where the box whose head is being read starts. */
    private long boxAt;
    /** The head of a box: its length and its name, and its long length when it has one. */
    private final byte[] head = new byte[16];
    private int headFilled;
    private int headLength = 8;
    /** What the index holds, once its head was read. */
    private byte[] index;
    private int indexFilled;
    /** Nothing more is looked at: the index was read, or the file is not understood. */
    private boolean over;
    private String protection;
    private Described described;

    /**
     * What the index of a file says the file holds to be played: for its pictures and
     * for its sound, how the first track of that kind is coded, by the four letters of
     * its description ("avc1", "mp4a", "ima4"), or null when the file has no such track.
     * A track counts when its head says it is to be played ("tkhd", the first flag: a
     * track of chapter pictures or a second language is there and not played), when it
     * is one of pictures ("vide") or of sound ("soun"), and when it holds samples, in
     * the index or in the fragments that follow it.
     */
    static final class Described {
        final String pictures;
        final String sound;

        Described(String pictures, String sound) {
            this.pictures = pictures;
            this.sound = sound;
        }
    }

    /** One track of the index, as far as its boxes were read. */
    private static final class Track {
        /** Its head says it is played; true as well when it has no head that says. */
        boolean played = true;
        /** "vide", "soun" or another kind of track; null when the index does not say. */
        String kind;
        /** The name of its first description. */
        String coding;
        /** How many samples its table lists; -1 when no table says. */
        long samples = -1;
    }

    Mp4Guard() {
        this(LONGEST_INDEX);
    }

    /** With the longest index that is kept, for a test. */
    Mp4Guard(int longestIndex) {
        this.longestIndex = longestIndex;
    }

    /**
     * Why the file is one of protected content, in words fit for the log; null when it
     * is not, or when not enough of it was seen to tell.
     */
    String protection() { return protection; }

    /**
     * What the file holds to be played; null as long as its index was not read whole,
     * and for what is no MP4 file or is not understood.
     */
    Described described() { return described; }

    /**
     * The player read a piece of the file.
     *
     * @param at where in the file the piece starts
     * @param data what holds the piece, from {@code offset} and for {@code length} bytes
     */
    void saw(long at, byte[] data, int offset, int length) {
        long end = at + length;
        while (!over && wanted >= at && wanted < end) {
            int from = offset + (int) (wanted - at);
            int there = (int) (end - wanted);
            if (index != null) {
                int taken = Math.min(there, index.length - indexFilled);
                System.arraycopy(data, from, index, indexFilled, taken);
                indexFilled += taken;
                wanted += taken;
                if (indexFilled == index.length) {
                    indexRead();
                    over = true;
                }
            } else {
                int taken = Math.min(there, headLength - headFilled);
                System.arraycopy(data, from, head, headFilled, taken);
                headFilled += taken;
                wanted += taken;
                if (headFilled == headLength) headRead();
            }
        }
    }

    private void headRead() {
        long length = number(head, 0);
        if (length == 1 && headLength == 8) {
            // Its length is the long number after its name.
            headLength = 16;
            return;
        }
        if (length == 1) {
            long high = number(head, 8);
            // More than anything that is a file.
            if (high > Integer.MAX_VALUE) {
                over = true;
                return;
            }
            length = high << 32 | number(head, 12);
        }
        // A length of 0 is a box that goes to the end of the file: nothing follows it.
        if (!isName(head, 4) || length < headLength) {
            over = true;
            return;
        }
        if (isNamed(head, 4, "moov")) {
            long held = length - headLength;
            if (held == 0 || held > longestIndex) {
                over = true;
            } else {
                index = new byte[(int) held];
            }
            return;
        }
        boxAt += length;
        wanted = boxAt;
        headFilled = 0;
        headLength = 8;
    }

    private void indexRead() {
        List<Track> tracks = new ArrayList<>();
        boolean[] inFragments = new boolean[1];
        protection = inBoxes(index, 0, index.length, 0, "moov", null, tracks, inFragments);
        String pictures = null;
        String sound = null;
        for (Track track : tracks) {
            boolean holdsSamples = inFragments[0] || track.samples > 0;
            if (!track.played || track.coding == null || !holdsSamples) continue;
            if (pictures == null && "vide".equals(track.kind)) pictures = track.coding;
            if (sound == null && "soun".equals(track.kind)) sound = track.coding;
        }
        described = new Described(pictures, sound);
    }

    /**
     * Reads the boxes in {@code data} from {@code from} to {@code to}, and those inside
     * the ones that lead to the description of a track.
     *
     * @param depth how deep in the index these boxes are: 0 for the tracks, 4 for the
     *        description of one; nothing is followed deeper than that
     * @param parent the name of the box these are in
     * @param track the track these boxes are of, null outside any
     * @param tracks where each track met is noted
     * @param inFragments its one value is set when the index says that samples follow
     *        it in fragments ("mvex")
     * @return what protects a track, or null
     */
    private static String inBoxes(byte[] data, int from, int to, int depth, String parent,
            Track track, List<Track> tracks, boolean[] inFragments) {
        for (int at = from; to - at >= 8; ) {
            long length = number(data, at);
            int inside = at + 8;
            if (length == 1) {
                if (to - at < 16 || number(data, at + 8) != 0) return null;
                length = number(data, at + 12);
                inside = at + 16;
            } else if (length == 0) {
                length = to - at;
            }
            if (length < inside - at || length > to - at) return null;
            int end = at + (int) length;
            if (isNamed(data, at + 4, "stsd")) {
                // After its name: four bytes of version, and how many descriptions follow.
                String found = inDescriptions(data, inside + 8, end, track);
                if (found != null) return found;
            } else if (depth < 4 && (isNamed(data, at + 4, "trak")
                    || isNamed(data, at + 4, "mdia") || isNamed(data, at + 4, "minf")
                    || isNamed(data, at + 4, "stbl"))) {
                Track of = track;
                if (isNamed(data, at + 4, "trak")) {
                    of = new Track();
                    tracks.add(of);
                }
                String found = inBoxes(data, inside, end, depth + 1, name(data, at + 4), of,
                        tracks, inFragments);
                if (found != null) return found;
            } else if (depth == 0 && isNamed(data, at + 4, "mvex")) {
                inFragments[0] = true;
            } else if (track != null) {
                aboutItsTrack(data, at + 4, inside, end, parent, track);
            }
            at = end;
        }
        return null;
    }

    /**
     * Reads what a box other than the description says of its track: whether it is
     * played, of what kind it is, how many samples it holds.
     *
     * @param nameAt where the name of the box is; what it holds goes from {@code inside}
     *        to {@code end}
     */
    private static void aboutItsTrack(byte[] data, int nameAt, int inside, int end,
            String parent, Track track) {
        if (parent.equals("trak") && isNamed(data, nameAt, "tkhd") && end - inside >= 4) {
            // One byte of version, then three of flags: the lowest says "played".
            track.played = (data[inside + 3] & 1) != 0;
        } else if (parent.equals("mdia") && isNamed(data, nameAt, "hdlr")
                && end - inside >= 12) {
            // Four bytes of version, four of what a QuickTime file calls it, its kind.
            track.kind = name(data, inside + 8);
        } else if (parent.equals("stbl") && isNamed(data, nameAt, "stsz")
                && end - inside >= 12) {
            // Four bytes of version, the size of every sample or 0, how many there are.
            track.samples = number(data, inside + 8);
        } else if (parent.equals("stbl") && isNamed(data, nameAt, "stz2")
                && end - inside >= 12) {
            track.samples = number(data, inside + 8);
        }
    }

    /**
     * @param track the track these descriptions are of, to note how it is coded; null
     *        outside any
     */
    private static String inDescriptions(byte[] data, int from, int to, Track track) {
        for (int at = from; to - at >= 8; ) {
            long length = number(data, at);
            if (length < 8 || length > to - at) return null;
            int end = at + (int) length;
            if (track != null && track.coding == null) track.coding = words(data, at + 4);
            if (isNamed(data, at + 4, "encv") || isNamed(data, at + 4, "enca")
                    || isNamed(data, at + 4, "enct") || isNamed(data, at + 4, "encs")) {
                String named = name(data, at + 4);
                // The scheme: in a box "schm", after its name and four bytes of version.
                for (int i = at + 8; i + 12 <= end; i++) {
                    if (isNamed(data, i, "schm") && isName(data, i + 8)) {
                        return "a track described as " + named + ", scheme "
                                + name(data, i + 8).trim();
                    }
                }
                return "a track described as " + named;
            }
            at = end;
        }
        return null;
    }

    /** The number of four bytes at {@code at}, the first the highest. */
    private static long number(byte[] data, int at) {
        return (data[at] & 0xFFL) << 24 | (data[at + 1] & 0xFFL) << 16
                | (data[at + 2] & 0xFFL) << 8 | (data[at + 3] & 0xFFL);
    }

    /** True for four bytes that can be the name of a box: letters, digits, spaces. */
    private static boolean isName(byte[] data, int at) {
        for (int i = at; i < at + 4; i++) {
            int c = data[i] & 0xFF;
            boolean fits = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == ' ';
            if (!fits) return false;
        }
        return true;
    }

    private static boolean isNamed(byte[] data, int at, String name) {
        for (int i = 0; i < 4; i++) {
            if (data[at + i] != (byte) name.charAt(i)) return false;
        }
        return true;
    }

    private static String name(byte[] data, int at) {
        return new String(data, at, 4, StandardCharsets.US_ASCII);
    }

    /**
     * The four bytes at {@code at} as a name fit for the log: a coding may be named
     * with bytes that are no letters ("ms" and a number of two bytes), written "?" here.
     */
    private static String words(byte[] data, int at) {
        StringBuilder name = new StringBuilder(4);
        for (int i = at; i < at + 4; i++) {
            int c = data[i] & 0xFF;
            name.append(c > ' ' && c < 0x7F ? (char) c : c == ' ' ? ' ' : '?');
        }
        String trimmed = name.toString().trim();
        return trimmed.isEmpty() ? "?" : trimmed;
    }
}
