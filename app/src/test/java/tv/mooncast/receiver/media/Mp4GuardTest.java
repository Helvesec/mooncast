package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Random;
import org.junit.Test;

/**
 * The guard of an MP4 file, given files written here box by box and read the ways a
 * player reads them.
 */
public class Mp4GuardTest {
    // ---- Writing a file ----

    private static byte[] join(byte[]... parts) {
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        for (byte[] part : parts) all.write(part, 0, part.length);
        return all.toByteArray();
    }

    private static byte[] number(long value) {
        return new byte[] {(byte) (value >> 24), (byte) (value >> 16), (byte) (value >> 8),
                (byte) value};
    }

    private static byte[] box(String name, byte[]... inside) {
        byte[] held = join(inside);
        return join(number(8 + held.length), name.getBytes(StandardCharsets.US_ASCII), held);
    }

    /** A box whose length is the long number after its name. */
    private static byte[] longBox(String name, byte[] held) {
        return join(number(1), name.getBytes(StandardCharsets.US_ASCII), number(0),
                number(16 + held.length), held);
    }

    private static byte[] zeros(int count) { return new byte[count]; }

    /** The description of a track in clear: its coding, and what a decoder needs. */
    private static byte[] clear(String coding, int fields) {
        return box(coding, zeros(fields), box("avcC", zeros(20)));
    }

    /** The description of a protected track: what it was coded as, and the scheme. */
    private static byte[] locked(String name, int fields, String coding, String scheme) {
        return box(name, zeros(fields), box("avcC", zeros(20)),
                box("sinf", box("frma", coding.getBytes(StandardCharsets.US_ASCII)),
                        box("schm", zeros(4), scheme.getBytes(StandardCharsets.US_ASCII),
                                number(0x10000)),
                        box("schi", box("tenc", zeros(24)))));
    }

    private static byte[] track(byte[] description) {
        return box("trak", box("tkhd", zeros(84)),
                box("mdia", box("mdhd", zeros(24)), box("hdlr", zeros(25)),
                        box("minf", box("vmhd", zeros(12)),
                                box("stbl", box("stsd", zeros(4), number(1), description),
                                        box("stts", zeros(8)), box("stco", zeros(8))))));
    }

    /**
     * A track as a file has it: whether its head says it is played, its kind, how it is
     * coded and how many samples its table lists.
     */
    private static byte[] track(boolean played, String kind, String coding, int samples) {
        return box("trak", box("tkhd", number(played ? 3 : 2), zeros(80)),
                box("mdia", box("mdhd", zeros(24)),
                        box("hdlr", zeros(4), "mhlr".getBytes(StandardCharsets.US_ASCII),
                                kind.getBytes(StandardCharsets.US_ASCII), zeros(13)),
                        // As a QuickTime file has it: a second box of the same name, which
                        // says where the samples are fetched and nothing of the kind.
                        box("minf", box("hdlr", zeros(4),
                                        "dhlr".getBytes(StandardCharsets.US_ASCII),
                                        "alis".getBytes(StandardCharsets.US_ASCII), zeros(13)),
                                box("stbl", box("stsd", zeros(4), number(1),
                                                box(coding, zeros(28))),
                                        box("stts", zeros(8)),
                                        box("stsz", zeros(4), number(0), number(samples)),
                                        box("stco", zeros(8))))));
    }

    private static Mp4Guard.Described described(byte[] file, int step) {
        Mp4Guard guard = new Mp4Guard();
        read(guard, file, 0, step);
        return guard.described();
    }

    private static byte[] index(byte[]... tracks) {
        return box("moov", join(box("mvhd", zeros(100)), join(tracks), box("udta", zeros(30))));
    }

    private static final byte[] KIND = box("ftyp", "isom".getBytes(StandardCharsets.US_ASCII),
            zeros(4), "isomiso2avc1mp41".getBytes(StandardCharsets.US_ASCII));

    private static byte[] samples(int count) {
        byte[] noise = new byte[count];
        new Random(7).nextBytes(noise);
        return noise;
    }

    // ---- Reading it ----

    /** Reads {@code file} from {@code from} to its end, {@code step} bytes at a time. */
    private static void read(Mp4Guard guard, byte[] file, int from, int step) {
        byte[] buffer = new byte[step + 3];
        for (int at = from; at < file.length; at += step) {
            int length = Math.min(step, file.length - at);
            // Not at the start of the buffer, as a player's buffer is filled.
            System.arraycopy(file, at, buffer, 3, length);
            guard.saw(at, buffer, 3, length);
        }
    }

    private static String whole(byte[] file, int step) {
        Mp4Guard guard = new Mp4Guard();
        read(guard, file, 0, step);
        return guard.protection();
    }

    @Test public void aFileInClearIsNotProtectedHoweverItIsRead() {
        byte[] file = join(KIND, index(track(clear("avc1", 78)), track(clear("mp4a", 28))),
                box("mdat", samples(5_000)));
        for (int step : new int[] {1, 7, 8, 9, 64, 4096, file.length}) {
            assertNull("read " + step + " bytes at a time", whole(file, step));
        }
    }

    @Test public void aFileWhoseIndexDescribesAProtectedTrackIsProtected() {
        byte[] file = join(KIND, index(track(locked("encv", 78, "avc1", "cenc")),
                track(locked("enca", 28, "mp4a", "cenc"))), box("mdat", samples(5_000)));
        for (int step : new int[] {1, 7, 8, 9, 64, 4096, file.length}) {
            assertEquals("read " + step + " bytes at a time",
                    "a track described as encv, scheme cenc", whole(file, step));
        }
    }

    @Test public void theSoundAloneProtectedIsEnough() {
        byte[] file = join(KIND, index(track(clear("avc1", 78)),
                track(locked("enca", 28, "mp4a", "cbcs"))), box("mdat", samples(100)));
        assertEquals("a track described as enca, scheme cbcs", whole(file, 4096));
    }

    @Test public void aProtectedTrackWithoutASchemeIsStillProtected() {
        byte[] file = join(KIND, index(track(box("encv", zeros(78), box("avcC", zeros(20))))));
        assertEquals("a track described as encv", whole(file, 4096));
    }

    /**
     * The index at the end, as a camera writes it: the player reads the start, sees how
     * long the samples are, and jumps to what follows them.
     */
    @Test public void anIndexAtTheEndIsFoundWhereThePlayerJumpsTo() {
        byte[] samples = box("mdat", samples(20_000));
        byte[] file = join(KIND, box("free", zeros(8)), samples,
                index(track(locked("encv", 78, "avc1", "cenc"))));
        int indexAt = KIND.length + 16 + samples.length;

        Mp4Guard guard = new Mp4Guard();
        // The start, and some of the samples, in pieces that cut the heads of the boxes.
        byte[] start = new byte[1_000];
        System.arraycopy(file, 0, start, 0, start.length);
        read(guard, start, 0, 13);
        assertNull(guard.protection());
        read(guard, file, indexAt, 13);
        assertEquals("a track described as encv, scheme cenc", guard.protection());
    }

    @Test public void samplesOfALengthWrittenAsALongNumberArePassedOver() {
        byte[] file = join(KIND, longBox("mdat", samples(3_000)),
                index(track(locked("encv", 78, "avc1", "cenc"))));
        assertEquals("a track described as encv, scheme cenc", whole(file, 11));
    }

    @Test public void whatIsReadTwiceOrOutOfTurnChangesNothing() {
        byte[] samples = box("mdat", samples(2_000));
        byte[] file = join(KIND, samples, index(track(locked("encv", 78, "avc1", "cenc"))));
        Mp4Guard guard = new Mp4Guard();
        // The middle of the samples first: not what the guard waits for.
        guard.saw(500, file, 500, 300);
        read(guard, file, 0, 10);
        assertEquals("a track described as encv, scheme cenc", guard.protection());
        // And the whole file again afterwards.
        read(guard, file, 0, 10);
        assertEquals("a track described as encv, scheme cenc", guard.protection());

        Mp4Guard again = new Mp4Guard();
        byte[] start = new byte[20];
        System.arraycopy(file, 0, start, 0, 20);
        read(again, start, 0, 20);
        read(again, start, 0, 20);
        read(again, file, 20, 50);
        assertEquals("a track described as encv, scheme cenc", again.protection());
    }

    @Test public void whatIsNoMp4FileIsLetThrough() {
        // Noise, a stream of MPEG-TS packets, a sound with its label, a page.
        assertNull(whole(samples(10_000), 100));
        byte[] packets = new byte[188 * 20];
        for (int at = 0; at < packets.length; at += 188) packets[at] = 0x47;
        assertNull(whole(packets, 100));
        assertNull(whole(join("ID3".getBytes(StandardCharsets.US_ASCII), samples(500)), 100));
        assertNull(whole("<!DOCTYPE html><html><body>encv schm cenc moov</body></html>"
                .getBytes(StandardCharsets.US_ASCII), 100));
        assertNull(whole(new byte[0], 100));
        assertNull(whole(new byte[] {0, 0, 0}, 100));
    }

    @Test public void aFileCutShortOrBrokenIsLetThrough() {
        byte[] file = join(KIND, index(track(locked("encv", 78, "avc1", "cenc"))));
        // The index is not whole: nothing is said of it.
        byte[] cut = new byte[file.length - 1];
        System.arraycopy(file, 0, cut, 0, cut.length);
        assertNull(whole(cut, 64));
        // A box that says it is shorter than its own head.
        assertNull(whole(join(KIND, number(4), "moov".getBytes(StandardCharsets.US_ASCII),
                zeros(64)), 64));
        // A box in the index that says it is longer than the index.
        assertNull(whole(join(KIND, box("moov", number(5_000),
                "trak".getBytes(StandardCharsets.US_ASCII), zeros(64))), 64));
        // The words alone, outside any description of a track.
        assertNull(whole(join(KIND, box("moov", box("udta",
                "encv schm cenc".getBytes(StandardCharsets.US_ASCII)))), 64));
    }

    @Test public void anIndexLongerThanIsKeptIsLetThrough() {
        byte[] file = join(KIND, index(track(locked("encv", 78, "avc1", "cenc"))));
        Mp4Guard small = new Mp4Guard(200);
        read(small, file, 0, 64);
        assertNull(small.protection());
        Mp4Guard enough = new Mp4Guard(file.length);
        read(enough, file, 0, 64);
        assertEquals("a track described as encv, scheme cenc", enough.protection());
    }

    // ---- What the file holds to be played ----

    @Test public void whatAFileHoldsToBePlayedIsReadInItsIndexHoweverItIsRead() {
        byte[] file = join(KIND, index(track(true, "vide", "avc1", 300),
                track(true, "soun", "mp4a", 470)), box("mdat", samples(5_000)));
        for (int step : new int[] {1, 7, 8, 9, 64, 4096, file.length}) {
            Mp4Guard.Described held = described(file, step);
            assertEquals("read " + step + " bytes at a time", "avc1", held.pictures);
            assertEquals("read " + step + " bytes at a time", "mp4a", held.sound);
        }
    }

    /**
     * The two files of the bench that media3 played in part without a word: a sound
     * coded "ima4" under H.264 pictures, and pictures coded "jpeg" over an AAC sound.
     * media3 has no reader for either coding; the index names both.
     */
    @Test public void aTrackNoPlayerReadsIsDescribedAsTheFileNamesIt() {
        Mp4Guard.Described mute = described(join(KIND, index(
                track(true, "vide", "avc1", 240), track(true, "soun", "ima4", 5_513))), 64);
        assertEquals("avc1", mute.pictures);
        assertEquals("ima4", mute.sound);

        Mp4Guard.Described blind = described(join(KIND, index(
                track(true, "vide", "jpeg", 240), track(true, "soun", "mp4a", 345))), 64);
        assertEquals("jpeg", blind.pictures);
        assertEquals("mp4a", blind.sound);

        // A coding named with bytes that are no letters, and one that is a sound alone.
        Mp4Guard.Described odd = described(join(KIND, index(
                track(true, "soun", "ms\0\21", 100))), 64);
        assertNull(odd.pictures);
        assertEquals("ms??", odd.sound);
    }

    /**
     * What is in the file and is not played does not count: the pictures of the chapters
     * of a book read aloud, a second sound, a track without a sample, the text and the
     * time code a camera writes.
     */
    @Test public void aTrackThatIsNotToBePlayedOrHoldsNothingIsNotDescribed() {
        Mp4Guard.Described book = described(join(KIND, index(
                track(true, "soun", "mp4a", 9_000), track(false, "vide", "jpeg", 12),
                track(false, "text", "text", 12))), 64);
        assertNull(book.pictures);
        assertEquals("mp4a", book.sound);

        Mp4Guard.Described twoSounds = described(join(KIND, index(
                track(true, "vide", "avc1", 240), track(false, "soun", "ima4", 100),
                track(true, "soun", "mp4a", 345))), 64);
        assertEquals("mp4a", twoSounds.sound);

        Mp4Guard.Described empty = described(join(KIND, index(
                track(true, "vide", "avc1", 240), track(true, "soun", "ima4", 0),
                track(true, "tmcd", "tmcd", 1))), 64);
        assertEquals("avc1", empty.pictures);
        assertNull(empty.sound);
    }

    /** A file in fragments lists no sample in its index: they follow it, and count. */
    @Test public void theTracksOfAFileInFragmentsCountWithoutASampleInTheIndex() {
        byte[] file = join(KIND, box("moov", box("mvhd", zeros(100)),
                track(true, "vide", "avc1", 0), track(true, "soun", "ima4", 0),
                box("mvex", box("trex", zeros(24)), box("trex", zeros(24)))),
                box("moof", zeros(100)), box("mdat", samples(1_000)));
        Mp4Guard.Described held = described(file, 64);
        assertEquals("avc1", held.pictures);
        assertEquals("ima4", held.sound);
    }

    @Test public void nothingIsDescribedUntilTheIndexIsReadWholeNorOfWhatIsNoMp4File() {
        byte[] samples = box("mdat", samples(20_000));
        byte[] file = join(KIND, samples, index(track(true, "vide", "avc1", 240),
                track(true, "soun", "ima4", 100)));
        Mp4Guard guard = new Mp4Guard();
        byte[] start = new byte[KIND.length + 500];
        System.arraycopy(file, 0, start, 0, start.length);
        read(guard, start, 0, 64);
        assertNull(guard.described());
        byte[] untilTheLastByte = new byte[file.length - 1];
        System.arraycopy(file, 0, untilTheLastByte, 0, untilTheLastByte.length);
        read(guard, untilTheLastByte, KIND.length + samples.length, 100);
        assertNull(guard.described());
        guard.saw(file.length - 1, file, file.length - 1, 1);
        assertNotNull(guard.described());
        assertEquals("ima4", guard.described().sound);

        assertNull(described(samples(10_000), 100));
        assertNull(described("<!DOCTYPE html><html><body>moov trak</body></html>"
                .getBytes(StandardCharsets.US_ASCII), 100));
        Mp4Guard small = new Mp4Guard(200);
        read(small, file, 0, 64);
        assertNull(small.described());
    }

    /** A protected file is refused for that, whatever else its index describes. */
    @Test public void aProtectedFileIsStillProtectedAndItsOtherTracksStillDescribed() {
        byte[] file = join(KIND, index(track(true, "vide", "avc1", 240),
                track(locked("enca", 28, "mp4a", "cenc"))));
        Mp4Guard guard = new Mp4Guard();
        read(guard, file, 0, 64);
        assertEquals("a track described as enca, scheme cenc", guard.protection());
        assertEquals("avc1", guard.described().pictures);
    }
}
