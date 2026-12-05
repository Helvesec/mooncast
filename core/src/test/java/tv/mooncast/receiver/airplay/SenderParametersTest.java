package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public final class SenderParametersTest implements SenderParameters.Listener {
    private static final String TARGET = "SET_PARAMETER rtsp://host/1 RTSP/1.0";
    private static final byte[] JPEG = {(byte) 0xff, (byte) 0xd8, (byte) 0xff, (byte) 0xe0, 1, 2};

    private final List<String> lines = new ArrayList<>();
    private final List<String> told = new ArrayList<>();
    private TrackInfo track;
    private byte[] artwork;
    private final SenderParameters parameters = new SenderParameters(
            new SenderJournal(new ReceiverLog() {
                @Override public void info(String message) { lines.add(message); }
                @Override public void warn(String message, Throwable cause) { lines.add(message); }
            }), this);

    @Override public void onVolume(double decibels) { told.add("volume " + decibels); }

    @Override public void onTrackInfo(TrackInfoReader.Reading reading) {
        track = reading.track;
        told.add("track");
    }

    @Override public void onTrackArtwork(byte[] image) {
        artwork = image;
        told.add(image == null ? "no artwork" : "artwork of " + image.length);
    }

    @Override public void onTrackProgress(long start, long current, long end) {
        told.add("progress " + start + " " + current + " " + end);
    }

    @Override public void onTrackPlaybackState(TrackPlaybackState state) {
        told.add("state " + state);
    }

    @Test public void aStateOnlyUpdateKeepsTheTrackAndTellsEachKnownState() throws Exception {
        accept("application/x-dmap-tagged", TrackInfoReaderTest.listing(
                TrackInfoReaderTest.item("minm", "Title")));
        told.clear();
        for (int state : new int[] {1, 2, 1, 3, 4}) {
            accept("application/x-dmap-tagged", TrackInfoReaderTest.listing(
                    TrackInfoReaderTest.item("caps", new byte[] {(byte) state})));
        }
        assertEquals(List.of("state PLAYING", "state STOPPED", "state PLAYING",
                "state PAUSED", "state PLAYING"), told);
        assertEquals("Title", track.title);
        assertTrue(lines.toString(), lines.get(1).contains("; caps 1"));
        assertTrue(lines.toString(), lines.get(2).contains("; caps 2"));
    }

    @Test public void aSheetIsToldBeforeThePlaybackStateItCarries() throws Exception {
        for (String title : new String[] {"Title", ""}) {
            told.clear();
            accept("application/x-dmap-tagged", TrackInfoReaderTest.listing(
                    TrackInfoReaderTest.item("minm", title),
                    TrackInfoReaderTest.item("caps", new byte[] {2})));
            assertEquals(List.of("track", "state STOPPED"), told);
            assertEquals(title, track.title);
        }
    }

    @Test public void unknownAndBrokenStateUpdatesDoNotTellAPlayerState() throws Exception {
        for (byte[] value : new byte[][] {{}, {0}, {5}, {-1}, {3, 0}}) {
            accept("application/x-dmap-tagged", TrackInfoReaderTest.item("caps", value));
        }
        accept("application/x-dmap-tagged", TrackInfoReaderTest.join(
                TrackInfoReaderTest.item("caps", new byte[] {3}), new byte[] {1}));
        assertTrue(told.toString(), told.isEmpty());
    }

    @Test public void aVolumeIsTold() throws Exception {
        accept("text/parameters", ascii("volume: -11.123877\r\n"));

        assertEquals(List.of("volume -11.123877"), told);
    }

    /**
     * The line of the log is a measure: it says "unreadable" of the values the receiver
     * leaves alone and of no other, whatever the form a sender gave them.
     */
    @Test public void theLineOfAVolumeSaysWhatWasDoneWithIt() throws Exception {
        String[][] cases = {
                {"-8.500000", "volume -8.5", "volume -8.500000 dB"},
                {"-1e1", "volume -10.0", "volume -10.0 dB, written in another form"},
                {"-8.5000000000", "volume -8.5", "volume -8.5 dB, written in another form"},
                {"+3", "volume 3.0", "volume 3.0 dB, written in another form"},
                {"0x1p3", "volume 8.0", "volume 8.0 dB, written in another form"},
                {"NaN", null, "volume unreadable"},
                {"-Infinity", null, "volume unreadable"},
                {"loud", null, "volume unreadable"},
                {"", null, "volume unreadable"},
        };
        for (String[] each : cases) {
            told.clear();
            lines.clear();

            accept("text/parameters", ascii("volume: " + each[0] + "\r\n"));

            assertEquals(each[0], each[1] == null ? List.of() : List.of(each[1]), told);
            assertTrue(each[0] + " -> " + lines, lines.get(0).endsWith(" bytes: " + each[2]));
        }
    }

    @Test public void theLineOfAProgressSaysWhatWasDoneWithIt() throws Exception {
        String[][] cases = {
                {"1 / 2 / 3", "progress 1 2 3", "progress 1/2/3"},
                {"+1/2/3", "progress 1 2 3", "progress 1/2/3"},
                {"1/2/3/", "progress 1 2 3", "progress 1/2/3"},
                {"0000000001/2/3", "progress 1 2 3", "progress 1/2/3"},
                {"9999999999/1/2", null, "progress unreadable"},
                {"1/2/3/4", null, "progress unreadable"},
                {"1/-2/3", null, "progress unreadable"},
        };
        for (String[] each : cases) {
            told.clear();
            lines.clear();

            accept("text/parameters", ascii("progress: " + each[0] + "\r\n"));

            assertEquals(each[0], each[1] == null ? List.of() : List.of(each[1]), told);
            assertTrue(each[0] + " -> " + lines, lines.get(0).endsWith(" bytes: " + each[2]));
        }
    }

    @Test public void aProgressIsToldWithItsThreePositions() throws Exception {
        accept("text/parameters", ascii("progress: 1146221540/1146549156/1195701740\r\n"));

        assertEquals(List.of("progress 1146221540 1146549156 1195701740"), told);
        assertEquals(List.of("SET_PARAMETER text/parameters, 44 bytes: "
                + "progress 1146221540/1146549156/1195701740"), lines);
    }

    @Test public void aProgressThatIsNotThreeStreamPositionsIsLeftAlone() throws Exception {
        accept("text/parameters", ascii("progress: 1/2\r\n"));
        accept("text/parameters", ascii("progress: 1/2/3/4\r\n"));
        accept("text/parameters", ascii("progress: 1/-2/3\r\n"));
        accept("text/parameters", ascii("progress: 1/4294967296/3\r\n"));
        accept("text/parameters", ascii("progress: 1/two/3\r\n"));
        accept("text/parameters", ascii("progress: 1//3\r\n"));

        assertEquals(List.of(), told);
    }

    /**
     * Anybody may send such a body, before any pairing: eight megabytes of it once made a
     * line of fifty million characters for the log, and the app that hosts the receiver
     * died of it.
     */
    @Test public void parametersOverTheLimitAreNotReadAndTheirLineStaysShort() throws Exception {
        byte[] body = ascii("volume: -3\r\n" + "a:\n".repeat(1 << 18));

        accept("text/parameters", body);

        assertEquals(List.of(), told);
        assertEquals(List.of("SET_PARAMETER text/parameters, " + body.length
                + " bytes: parameters not read: over 4096 bytes"), lines);
    }

    @Test public void parametersAtTheLimitAreRead() throws Exception {
        String volume = "volume: -3\r\n";

        accept("text/parameters", ascii(volume
                + " ".repeat(TextParameters.MAX_BYTES - volume.length())));

        assertEquals(List.of("volume -3.0"), told);
    }

    @Test public void noMoreThanAFewParametersAreReadOfOneBody() throws Exception {
        accept("text/parameters", ascii("a:\n".repeat(ParameterLines.MAX_LINES - 1)
                + "volume: -3\r\n"));

        assertEquals(List.of(), told);
        assertEquals(1, lines.size());
        assertTrue(lines.get(0), lines.get(0).endsWith(
                "other parameter (0 characters) and 48 more, not read"));
        assertTrue(lines.get(0), lines.get(0).length() < 600);
    }

    /**
     * Lines are cut by what cuts those of a play request, which makes nothing of a body
     * of more lines than parameters have: a volume is then not set, not even by the
     * first line, and the log says why.
     */
    @Test public void parametersOfMoreLinesThanAreCutAreNotRead() throws Exception {
        byte[] body = ascii("volume: -3\r\n" + "a:\n".repeat(ParameterLines.MAX_LINES));

        accept("text/parameters", body);

        assertEquals(List.of(), told);
        assertEquals(List.of("SET_PARAMETER text/parameters, " + body.length
                + " bytes: parameters not read: over 64 lines"), lines);
    }

    @Test public void theTrackIsReadFromItsDescription() throws Exception {
        accept("application/x-dmap-tagged", TrackInfoReaderTest.listing(
                TrackInfoReaderTest.item("minm", "Title"),
                TrackInfoReaderTest.item("asar", "Artist"),
                TrackInfoReaderTest.item("asal", "Album")));

        assertEquals(List.of("track"), told);
        assertEquals(new TrackInfo("Title", "Artist", "Album"), track);
        assertEquals(List.of("SET_PARAMETER application/x-dmap-tagged, 48 bytes: track "
                + "information, title of 5, artist of 6, album of 5; items mlit{minm asar asal}"),
                lines);
    }

    /**
     * Eight thousand empty items once took the title off the screen: a description that
     * cannot be read to its end and gave no text says nothing of a new track.
     */
    @Test public void aDescriptionThatBreaksBeforeAnyTextLeavesTheTrackBefore() throws Exception {
        ByteArrayOutputStream many = new ByteArrayOutputStream();
        byte[] empty = TrackInfoReaderTest.item("zzzz", new byte[0]);
        for (int i = 0; i < 8_000; i++) many.writeBytes(empty);

        accept("application/x-dmap-tagged", many.toByteArray());
        accept("application/x-dmap-tagged", new byte[] {'m', 'l', 'i', 't',
                (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, 1, 2, 3});

        assertEquals(List.of(), told);
        assertEquals(2, lines.size());
        for (String line : lines) {
            assertTrue(line, line.endsWith("; not read to its end; the track before stays"));
        }
    }

    /** What was read before the break is still the word of the sender on its new track. */
    @Test public void aDescriptionThatBreaksAfterATextIsToldWithWhatItGave() throws Exception {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.writeBytes(TrackInfoReaderTest.item("minm", "Title"));
        body.writeBytes(new byte[] {'a', 's', 'a', 'r', 0, 0, 1, 0, 'x'});

        accept("application/x-dmap-tagged", body.toByteArray());

        assertEquals(List.of("track"), told);
        assertEquals(new TrackInfo("Title", "", ""), track);
        assertTrue(lines.get(0), lines.get(0).endsWith("; not read to its end"));
    }

    /** A sender that describes a track without a name does say that the track changed. */
    @Test public void aDescriptionReadToItsEndWithoutATextTakesThePlaceOfTheTrack()
            throws Exception {
        accept("application/x-dmap-tagged", TrackInfoReaderTest.listing(
                TrackInfoReaderTest.item("zzzz", new byte[4])));

        assertEquals(List.of("track"), told);
        assertTrue(track.isEmpty());
    }

    @Test public void aDescriptionTooLargeIsNotReadAndTheTrackStays() throws Exception {
        accept("application/x-dmap-tagged", new byte[TrackInfoReader.MAX_BYTES + 1]);

        assertEquals(List.of(), told);
        assertEquals(List.of("SET_PARAMETER application/x-dmap-tagged, 65537 bytes: track "
                + "information not read: over 65536 bytes"), lines);
    }

    @Test public void theCoverIsHandedOverAsItCame() throws Exception {
        accept("image/jpeg", JPEG);

        assertEquals(List.of("artwork of 6"), told);
        assertArrayEquals(JPEG, artwork);
        assertEquals(List.of("SET_PARAMETER image/jpeg, 6 bytes: artwork, JPEG"), lines);
    }

    @Test public void aPngCoverIsKeptToo() throws Exception {
        accept("image/png", new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n', 0});

        assertEquals(List.of("artwork of 9"), told);
    }

    @Test public void anImageOfNoBytesSaysThatTheTrackHasNoCover() throws Exception {
        accept("image/none", new byte[0]);

        assertEquals(List.of("no artwork"), told);
    }

    @Test public void aCoverOverTheLimitIsNotKeptAndTheOldOneGoes() throws Exception {
        byte[] large = new byte[TrackInfo.MAX_ARTWORK_BYTES + 1];
        System.arraycopy(JPEG, 0, large, 0, JPEG.length);

        accept("image/jpeg", large);

        assertEquals(List.of("no artwork"), told);
        assertNull(artwork);
        assertEquals(List.of("SET_PARAMETER image/jpeg, 4194305 bytes: artwork not kept: over "
                + "4194304 bytes"), lines);
    }

    @Test public void aCoverAtTheLimitIsKept() throws Exception {
        byte[] large = new byte[TrackInfo.MAX_ARTWORK_BYTES];
        System.arraycopy(JPEG, 0, large, 0, JPEG.length);

        accept("image/jpeg", large);

        assertEquals(List.of("artwork of " + TrackInfo.MAX_ARTWORK_BYTES), told);
    }

    @Test public void bytesThatAreNoImageFileAreNotKeptWhateverTheirTypeSays() throws Exception {
        accept("image/jpeg", ascii("<svg onload=...>"));

        assertEquals(List.of("no artwork"), told);
        assertTrue(lines.get(0), lines.get(0).endsWith("neither a JPEG nor a PNG file"));
    }

    @Test public void aBodyOfAnotherTypeIsToldToTheLogAndToNobodyElse() throws Exception {
        accept("application/octet-stream", new byte[100]);
        accept(null, ascii("volume: -3\r\n"));

        assertEquals(List.of(), told);
        assertEquals(List.of("SET_PARAMETER application/octet-stream, 100 bytes: not read",
                "SET_PARAMETER without a type, 12 bytes: not read"), lines);
    }

    private void accept(String type, byte[] body) throws Exception {
        parameters.accept(SenderJournalTest.request(TARGET, type, body));
    }

    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }
}
