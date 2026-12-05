package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.media.session.PlaybackState;
import org.junit.Test;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.airplay.TrackInfo;

/** What the media session of the device says of a video, and when it is told again. */
public class SessionFactsTest {
    private static SessionFacts playing(long positionMs) {
        return new SessionFacts(PlaybackStatus.PLAYING, positionMs, 45_000, 1, "Clip", true);
    }

    @Test public void aSessionToldNothingYetIsTold() {
        assertTrue(playing(0).news(null, 0));
    }

    /** Whoever reads the session runs a clock from the place and the speed it was told. */
    @Test public void aVideoThatPlaysOnIsNoNews() {
        SessionFacts said = playing(5_000);
        assertFalse(playing(5_250).news(said, 250));
        assertFalse(playing(35_020).news(said, 30_000));
        assertFalse(playing(34_100).news(said, 30_000));
    }

    @Test public void aVideoThatIsNotWhereItsReaderHasItIsNews() {
        SessionFacts said = playing(5_000);
        // A jump of ten seconds, on and back.
        assertTrue(playing(15_250).news(said, 250));
        assertTrue(playing(0).news(said, 250));
        // A wait for data that cost it more than a second.
        assertTrue(playing(8_900).news(said, 5_000));
        // At twice the speed the reader's clock runs twice as fast.
        SessionFacts fast =
                new SessionFacts(PlaybackStatus.PLAYING, 5_000, 45_000, 2, "Clip", true);
        assertFalse(new SessionFacts(PlaybackStatus.PLAYING, 15_000, 45_000, 2, "Clip", true)
                .news(fast, 5_000));
    }

    @Test public void aPausedVideoStandsStillForItsReader() {
        SessionFacts said =
                new SessionFacts(PlaybackStatus.PAUSED, 5_000, 45_000, 1, "Clip", true);
        assertEquals(0, said.speed, 0);
        assertFalse(new SessionFacts(PlaybackStatus.PAUSED, 5_000, 45_000, 1, "Clip", true)
                .news(said, 60_000));
        assertTrue(new SessionFacts(PlaybackStatus.PAUSED, 15_000, 45_000, 1, "Clip", true)
                .news(said, 60_000));
    }

    @Test public void whatTheVideoDoesItsLengthItsSpeedAndItsTitleAreEachNews() {
        SessionFacts said = playing(5_000);
        assertTrue(new SessionFacts(PlaybackStatus.PAUSED, 5_000, 45_000, 1, "Clip", true)
                .news(said, 0));
        assertTrue(new SessionFacts(PlaybackStatus.LOADING, 5_000, 45_000, 1, "Clip", true)
                .news(said, 0));
        assertTrue(new SessionFacts(PlaybackStatus.PLAYING, 5_000, 46_000, 1, "Clip", true)
                .news(said, 0));
        assertTrue(new SessionFacts(PlaybackStatus.PLAYING, 5_000, 45_000, 2, "Clip", true)
                .news(said, 0));
        assertTrue(new SessionFacts(PlaybackStatus.PLAYING, 5_000, 45_000, 1, "Other", true)
                .news(said, 0));
        assertTrue(new SessionFacts(PlaybackStatus.PLAYING, 5_000, 45_000, 1, null, true)
                .news(said, 0));
    }

    @Test public void aStreamWithoutEndHasNoLengthAndATitleThatIsBlankIsNone() {
        SessionFacts stream = new SessionFacts(PlaybackStatus.PLAYING, -40, -1, 1, "  ", true);
        assertEquals(0, stream.durationMs);
        assertEquals(0, stream.positionMs);
        assertNull(stream.title);
        assertTrue(stream.describedOtherwiseThan(null));
        assertFalse(stream.describedOtherwiseThan(
                new SessionFacts(PlaybackStatus.PAUSED, 9_000, 0, 1, null, true)));
        assertTrue(stream.describedOtherwiseThan(
                new SessionFacts(PlaybackStatus.PLAYING, 0, 0, 1, "Radio", true)));
    }

    /** What a session offers is what a remote or an assistant shows it can do. */
    @Test public void whetherAVideoMayBeMovedIsNewsAndDecidesWhatItsSessionOffers() {
        SessionFacts said = playing(5_000);
        SessionFacts unmoved =
                new SessionFacts(PlaybackStatus.PLAYING, 5_000, 45_000, 1, "Clip", false);
        assertTrue(said.moves);
        assertFalse(unmoved.moves);
        assertTrue(unmoved.news(said, 0));
        assertTrue(said.news(unmoved, 0));
        assertFalse(unmoved.news(unmoved, 0));

        long moves = PlaybackState.ACTION_SEEK_TO | PlaybackState.ACTION_FAST_FORWARD
                | PlaybackState.ACTION_REWIND;
        long others = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_STOP;
        assertEquals(others | moves, AndroidSession.ordersTaken(true));
        assertEquals(others, AndroidSession.ordersTaken(false));
    }

    /** Named by a card, a video takes its title and artist, and is told again when they change. */
    @Test public void aVideoNamedByACardSaysTheTrackOfThatCard() {
        SessionFacts named = playing(5_000).namedAs(new TrackInfo(" Morceau ", "Artiste", "A"),
                "iPhone");
        assertEquals("Morceau", named.title);
        assertEquals("Artiste", named.artist);
        assertTrue(named.named);
        assertEquals(1, named.speed, 0);
        assertEquals(5_000, named.positionMs);
        assertTrue(named.news(playing(5_000), 0));
        assertTrue(named.describedOtherwiseThan(playing(5_000)));
        assertFalse(playing(5_000).namedAs(new TrackInfo("Morceau", "Artiste", ""), "iPhone")
                .news(named, 0));
        assertTrue(playing(5_000).namedAs(new TrackInfo("Morceau", "Autre", ""), "iPhone")
                .news(named, 0));
        SessionFacts untitled = playing(5_000).namedAs(new TrackInfo("", "", ""), "iPhone");
        assertNull(untitled.title);
        assertNull(untitled.artist);
        assertTrue(untitled.named);
        assertTrue(untitled.news(playing(5_000), 0));
        assertNull(playing(5_000).artist);
        assertFalse(playing(5_000).named);
    }

    /**
     * Named by a card without an artist, a video says under its title the line of origin of
     * that card: the name of its sender, or none, and it is told again when that changes. The
     * home screen of Google TV said "MoonCast · Unknown" there, under the card that named the
     * sound.
     */
    @Test public void aVideoNamedWithoutAnArtistSaysTheOriginOfItsCard() {
        SessionFacts named = playing(5_000).namedAs(new TrackInfo("Morceau", "", ""), " iPhone ");
        assertTrue(named.saysOrigin());
        assertEquals("iPhone", named.origin);
        SessionFacts nameless = playing(5_000).namedAs(new TrackInfo("Morceau", "", ""), null);
        assertTrue(nameless.saysOrigin());
        assertEquals("the card says AirPlay alone", "", nameless.origin);
        assertTrue(named.news(nameless, 0));
        assertTrue(nameless.describedOtherwiseThan(named));
        assertFalse(playing(5_000).namedAs(new TrackInfo("Morceau", "", ""), "iPhone")
                .news(named, 0));

        SessionFacts byArtist = playing(5_000).namedAs(new TrackInfo("Morceau", "Artiste", ""),
                "iPhone");
        assertFalse("its artist under its title", byArtist.saysOrigin());
        assertFalse("named as it names itself", playing(5_000).saysOrigin());
        assertNull(playing(5_000).origin);
    }

    @Test public void eachThingAVideoDoesHasItsNameOnAndroid() {
        assertEquals(PlaybackState.STATE_PLAYING, AndroidSession.stateOf(PlaybackStatus.PLAYING));
        assertEquals(PlaybackState.STATE_PAUSED, AndroidSession.stateOf(PlaybackStatus.PAUSED));
        assertEquals(PlaybackState.STATE_BUFFERING,
                AndroidSession.stateOf(PlaybackStatus.LOADING));
        assertEquals(PlaybackState.STATE_STOPPED, AndroidSession.stateOf(PlaybackStatus.ENDED));
        assertEquals(PlaybackState.STATE_STOPPED, AndroidSession.stateOf(PlaybackStatus.FAILED));
    }
}
