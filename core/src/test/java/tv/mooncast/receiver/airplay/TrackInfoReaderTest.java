package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import org.junit.Test;

public final class TrackInfoReaderTest {
    @Test public void theThreeTextsAreReadFromTheListingItem() {
        TrackInfoReader.Reading reading = TrackInfoReader.read(listing(
                item("minm", "Étude n° 3"), item("asar", "Une artiste"), item("asal", "Album")));

        assertEquals(new TrackInfo("Étude n° 3", "Une artiste", "Album"), reading.track);
    }

    @Test public void itemsOutsideAListingItemAreReadToo() {
        TrackInfoReader.Reading reading = TrackInfoReader.read(join(item("asar", "Artist"),
                item("minm", "Title")));

        assertEquals(new TrackInfo("Title", "Artist", ""), reading.track);
    }

    @Test public void otherItemsAreSteppedOver() {
        TrackInfoReader.Reading reading = TrackInfoReader.read(listing(
                item("mikd", new byte[] {2}), item("minm", "Title"),
                item("astm", new byte[] {0, 3, 0x0d, 0x40}), item("asal", "Album")));

        assertEquals(new TrackInfo("Title", "", "Album"), reading.track);
    }

    @Test public void theLogLineNamesTheItemsAndTheLengthsNotTheTexts() {
        TrackInfoReader.Reading reading = TrackInfoReader.read(listing(
                item("minm", "A Private Title"), item("asar", "Somebody")));

        assertEquals("track information, title of 15, artist of 8, album of 0; "
                + "items mlit{minm asar}", reading.description);
    }

    @Test public void aBodyThatSaysNothingGivesAnEmptyTrack() {
        assertTrue(TrackInfoReader.read(new byte[0]).track.isEmpty());
        assertTrue(TrackInfoReader.read(listing()).track.isEmpty());
    }

    @Test public void aLengthThatRunsPastTheBodyEndsTheReadingWithWhatCameBefore() {
        byte[] body = join(item("minm", "Title"), new byte[] {'a', 's', 'a', 'r', 0, 0, 1, 0, 'x'});

        TrackInfoReader.Reading reading = TrackInfoReader.read(body);

        assertEquals(new TrackInfo("Title", "", ""), reading.track);
        assertTrue(reading.description, reading.description.endsWith("; not read to its end"));
    }

    @Test public void aLengthOfFourGigabytesIsNotFollowed() {
        byte[] body = {'m', 'i', 'n', 'm', (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, 'x'};

        TrackInfoReader.Reading reading = TrackInfoReader.read(body);

        assertTrue(reading.track.isEmpty());
        assertTrue(reading.description, reading.description.endsWith("; not read to its end"));
    }

    @Test public void aListingItemThatLiesAboutItsLengthDoesNotReachWhatFollowsIt() {
        // The inner item claims 64 bytes; its container holds only the 13 of "minm" + "Title".
        byte[] inner = join(new byte[] {'m', 'i', 'n', 'm', 0, 0, 0, 64}, ascii("Title"));
        byte[] body = join(item("mlit", inner), item("asar", "x".repeat(64)));

        TrackInfoReader.Reading reading = TrackInfoReader.read(body);

        assertEquals("", reading.track.title);
    }

    @Test public void aFewStrayBytesAtTheEndAreToldAndHarmless() {
        byte[] body = join(listing(item("minm", "Title")), new byte[] {1, 2, 3});

        TrackInfoReader.Reading reading = TrackInfoReader.read(body);

        assertEquals("Title", reading.track.title);
        assertTrue(reading.description, reading.description.endsWith("; not read to its end"));
    }

    @Test public void aTextIsCutAtWhatAScreenShows() {
        TrackInfoReader.Reading reading = TrackInfoReader.read(listing(
                item("minm", "é".repeat(5_000))));

        assertEquals("é".repeat(TrackInfo.MAX_TEXT_CHARS), reading.track.title);
    }

    @Test public void aTextIsShownOnOneLineWithoutControlCharacters() {
        TrackInfoReader.Reading reading = TrackInfoReader.read(listing(
                item("minm", "  One\r\nTwo\u0000\u0007Three\t ")));

        assertEquals("One Two Three", reading.track.title);
    }

    /**
     * A sender must not choose the order in which a screen draws its title: with a
     * right-to-left override before it, a title in Latin letters was drawn backwards.
     */
    @Test public void aTextCarriesNoCharacterThatTurnsItsDirection() {
        TrackInfoReader.Reading reading = TrackInfoReader.read(listing(
                item("minm", "\u202Eeltit A\u202C"),
                item("asar", "\u202A\u202B\u202D\u2066\u2067\u2068Some\u2069body"),
                item("asal", "\u05E9\u05DC\u05D5\u05DD\u200F 1\u200D2")));

        assertEquals("eltit A", reading.track.title);
        assertEquals("Somebody", reading.track.artist);
        // Letters that run from right to left, the marks and the joiners of a script stay.
        assertEquals("\u05E9\u05DC\u05D5\u05DD\u200F 1\u200D2", reading.track.album);
    }

    @Test public void bytesThatAreNoTextDoNotBreakTheReading() {
        TrackInfoReader.Reading reading = TrackInfoReader.read(listing(
                item("minm", new byte[] {(byte) 0xff, (byte) 0xfe, 'A', (byte) 0xc3}),
                item("asar", "Artist")));

        assertEquals("Artist", reading.track.artist);
        assertFalse(reading.track.title.isEmpty());
    }

    @Test public void aListingItemInsideAnotherIsNotOpened() {
        TrackInfoReader.Reading reading = TrackInfoReader.read(listing(
                item("mlit", item("minm", "Deep")), item("asar", "Artist")));

        assertEquals(new TrackInfo("", "Artist", ""), reading.track);
    }

    @Test public void theFirstOfTwoNamesIsKept() {
        TrackInfoReader.Reading reading = TrackInfoReader.read(listing(
                item("minm", "First"), item("minm", "Second")));

        assertEquals("First", reading.track.title);
    }

    @Test public void aBodyOfManyEmptyItemsIsReadWithinBounds() {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        for (int i = 0; i < 2_000; i++) body.writeBytes(item("zzzz", new byte[0]));
        body.writeBytes(item("minm", "Too far"));

        TrackInfoReader.Reading reading = TrackInfoReader.read(body.toByteArray());

        assertTrue(reading.track.isEmpty());
        assertTrue(reading.description, reading.description.contains(" and 488 more"));
        assertTrue(reading.description.length() < 400);
    }

    @Test public void aBodyTooLargeToBeATrackIsNotRead() {
        assertNull(TrackInfoReader.read(new byte[TrackInfoReader.MAX_BYTES + 1]));
    }

    @Test public void aCodeThatIsNoLetterIsNotCopiedIntoTheLog() {
        TrackInfoReader.Reading reading = TrackInfoReader.read(
                item("a\n\u0001b", new byte[0]));

        assertTrue(reading.description, reading.description.endsWith("items a??b"));
    }

    @Test public void playerStatesAreReadAsOneUnsignedByteAndLogged() {
        TrackPlaybackState[] states = {TrackPlaybackState.PLAYING, TrackPlaybackState.STOPPED,
                TrackPlaybackState.PAUSED, TrackPlaybackState.PLAYING};
        for (int value = 1; value <= 4; value++) {
            TrackInfoReader.Reading reading = TrackInfoReader.read(listing(
                    item("minm", "Title"), item("caps", new byte[] {(byte) value})));
            assertEquals("caps " + value, states[value - 1], reading.playbackState);
            assertTrue(reading.description, reading.description.endsWith("; caps " + value));
            assertEquals("Title", reading.track.title);
        }
        TrackInfoReader.Reading unknown = TrackInfoReader.read(item("caps", new byte[] {-1}));
        assertNull(unknown.playbackState);
        assertTrue(unknown.description, unknown.description.endsWith("; caps 255"));
    }

    @Test public void absentUnknownAndMalformedPlayerStatesHaveNoEffect() {
        assertNull(TrackInfoReader.read(listing(item("minm", "Title"))).playbackState);
        for (byte[] value : new byte[][] {{}, {0}, {5}, {6}, {3, 0}}) {
            assertNull(TrackInfoReader.read(listing(item("caps", value))).playbackState);
        }
        TrackInfoReader.Reading wrongSize = TrackInfoReader.read(item("caps", new byte[] {3, 0}));
        assertTrue(wrongSize.description, wrongSize.description.endsWith("; caps unreadable"));
        assertNull(TrackInfoReader.read(new byte[] {'c','a','p','s',0,0,0,1}).playbackState);
        assertNull(TrackInfoReader.read(join(item("caps", new byte[] {3}),
                new byte[] {1})).playbackState);
    }

    static byte[] listing(byte[]... items) {
        return item("mlit", join(items));
    }

    static byte[] item(String code, String text) {
        return item(code, text.getBytes(StandardCharsets.UTF_8));
    }

    static byte[] item(String code, byte[] value) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(code.getBytes(StandardCharsets.ISO_8859_1));
        out.write(value.length >>> 24);
        out.write(value.length >>> 16);
        out.write(value.length >>> 8);
        out.write(value.length);
        out.writeBytes(value);
        return out.toByteArray();
    }

    static byte[] join(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) out.writeBytes(part);
        return out.toByteArray();
    }

    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }
}
