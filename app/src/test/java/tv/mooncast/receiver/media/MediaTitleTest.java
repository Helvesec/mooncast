package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Which title is shown for a video or a sound, from what the media says of itself. */
public class MediaTitleTest {
    @Test public void theTitleTheMediaCarriesIsShown() {
        assertEquals("Big Buck Bunny", MediaTitle.of("Big Buck Bunny", null));
        assertEquals("La Mer \u2014 Charles Trenet",
                MediaTitle.of("La Mer \u2014 Charles Trenet", null));
        assertEquals("\u6771\u4eac", MediaTitle.of(new StringBuilder("\u6771\u4eac"), null));
    }

    @Test public void aMediaWithoutATitleShowsNone() {
        assertNull(MediaTitle.of(null, null));
        assertNull(MediaTitle.of("", null));
        assertNull(MediaTitle.of("  \t\r\n ", ""));
    }

    /** A radio names itself, and what it plays when it knows: the second comes first. */
    @Test public void aRadioShowsWhatItPlaysOrElseItsName() {
        assertEquals("Radio Lac", MediaTitle.of(null, "Radio Lac"));
        assertEquals("Radio Lac", MediaTitle.of(" ", "Radio Lac"));
        assertEquals("Nina Simone - Sinnerman",
                MediaTitle.of("Nina Simone - Sinnerman", "Radio Lac"));
    }

    /** Never the address: some files are tagged with the one they were fetched from. */
    @Test public void aTitleThatIsAnAddressIsNoTitle() {
        assertNull(MediaTitle.of("https://example.org/v/master.m3u8?token=s3cr3t", null));
        assertNull(MediaTitle.of("HTTP://192.0.2.1/clip.mp4", null));
        assertNull(MediaTitle.of("www.example.org", null));
        assertNull(MediaTitle.of("mlhls://localhost/a.m3u8", null));
        assertEquals("Radio Lac", MediaTitle.of("http://192.0.2.1:8000/stream", "Radio Lac"));
        // Words that only mention one are a title.
        assertEquals("Live from www.example.org", MediaTitle.of("Live from www.example.org", null));
        assertEquals("Ratio 16://9", MediaTitle.of("Ratio 16://9", null));
    }

    @Test public void lineBreaksAndRunsOfSpacesBecomeOneSpace() {
        assertEquals("Part 1 The Beginning",
                MediaTitle.of("  Part 1\r\n\tThe   Beginning\u0000 ", null));
    }

    @Test public void aTitleLongerThanALineIsCut() {
        String cut = MediaTitle.of("x".repeat(500), null);
        assertEquals(MediaTitle.LONGEST, cut.length());
        assertTrue(cut, cut.endsWith("\u2026"));
        String whole = "y".repeat(MediaTitle.LONGEST);
        assertEquals(whole, MediaTitle.of(whole, null));
        // A character written in two halves is kept whole or left out.
        String faces = MediaTitle.of("\ud83d\ude00".repeat(100), null);
        assertTrue(Character.isLowSurrogate(faces.charAt(faces.length() - 2)));
    }
}
