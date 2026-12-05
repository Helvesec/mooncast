package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackProgress;

/**
 * What a sender of music says of its track reaches the host: its title, artist and album,
 * its cover, and how far it is.
 */
public final class TrackTellingTest {
    private static final byte[] JPEG = {(byte) 0xff, (byte) 0xd8, (byte) 0xff, (byte) 0xe0, 0, 16,
            'J', 'F', 'I', 'F', 0};

    @Rule public final Timeout limit = Timeout.seconds(20);

    private ReceiverFixture fixture;

    @Before public void start() throws Exception {
        fixture = new ReceiverFixture();
    }

    @After public void stop() {
        fixture.close();
    }

    @Test public void theTrackOfASenderOfMusicReachesTheHost() throws Exception {
        FakeSender sender = music(new FakeSender.Options().audioStart(7, 1_146_221_540L));
        long start = sender.audioPosition();

        sender.setTrackInfo("Étude n° 3", "Une artiste", "Un album");
        sender.setArtwork(JPEG);
        sender.setProgress(start, start + 327_616, start + 49_480_200);

        assertEquals(fixture.log(), List.of("opened Fake Sender", "audioFormat ALAC 44100 352",
                "track", "artwork", "progress"), fixture.sink.events());
        assertEquals(List.of(new TrackInfo("Étude n° 3", "Une artiste", "Un album")),
                fixture.sink.tracks());
        assertArrayEquals(JPEG, fixture.sink.artworks().get(0));
        TrackProgress progress = fixture.sink.progresses().get(0);
        assertEquals(7_428, progress.positionMs);
        assertEquals(1_122_000, progress.durationMs);
        assertTrue(System.nanoTime() - progress.atNanoTime < 5_000_000_000L);
    }

    @Test public void eachOfThemLeavesItsLineWithTheStreamPositionItHoldsFrom() throws Exception {
        FakeSender sender = music(new FakeSender.Options().audioStart(7, 1_146_221_540L));

        sender.setTrackInfo("A Private Title", "Somebody", null);
        sender.setArtwork(JPEG);

        String log = fixture.log();
        assertTrue(log, log.contains("SET_PARAMETER application/x-dmap-tagged, 47 bytes, "
                + "RTP-Info rtptime=1146221540: track information, title of 15, artist of 8, "
                + "album of 0; items mlit{minm asar}"));
        assertTrue(log, log.contains("SET_PARAMETER image/jpeg, 11 bytes, RTP-Info "
                + "rtptime=1146221540: artwork, JPEG"));
        assertTrue(log, !log.contains("Private") && !log.contains("Somebody"));
    }

    @Test public void playerStateWithoutFlushReachesTheOpenSessionOverRtsp() throws Exception {
        FakeSender sender = music(new FakeSender.Options());
        for (int state : new int[] {1, 2, 1, 3, 4}) {
            sender.setParameter("application/x-dmap-tagged", new byte[] {
                    'm','l','i','t',0,0,0,9,'c','a','p','s',0,0,0,1,(byte) state});
        }
        assertEquals(List.of("opened Fake Sender", "audioFormat ALAC 44100 352",
                "state PLAYING", "state STOPPED", "state PLAYING", "state PAUSED",
                "state PLAYING"),
                fixture.sink.events());
        assertTrue(fixture.log().contains("; caps 1"));
        assertTrue(fixture.log().contains("; caps 2"));
        assertTrue(fixture.log().contains("; caps 3"));
    }

    @Test public void aNewTrackTakesThePlaceOfTheOneBefore() throws Exception {
        FakeSender sender = music(new FakeSender.Options());

        sender.setTrackInfo("First", "Artist", "Album");
        sender.setArtwork(JPEG);
        sender.setTrackInfo("Second", null, null);
        sender.setArtwork(new byte[0]);

        assertEquals(List.of(new TrackInfo("First", "Artist", "Album"),
                new TrackInfo("Second", "", "")), fixture.sink.tracks());
        assertNull(fixture.sink.artworks().get(1));
    }

    @Test public void aCoverLargerThanTheLimitIsAnsweredAndNotHandedOver() throws Exception {
        FakeSender sender = music(new FakeSender.Options());
        byte[] large = new byte[TrackInfo.MAX_ARTWORK_BYTES + 1];
        System.arraycopy(JPEG, 0, large, 0, JPEG.length);

        sender.setArtwork(JPEG);
        sender.setArtwork(large);
        sender.feedback();

        assertEquals(2, fixture.sink.artworks().size());
        assertNull(fixture.sink.artworks().get(1));
    }

    @Test public void aDescriptionThatIsNoneIsAnsweredAndTheTrackStays() throws Exception {
        FakeSender sender = music(new FakeSender.Options());

        sender.setTrackInfo("Still here", null, null);
        sender.setParameter("application/x-dmap-tagged", new byte[] {'m', 'l', 'i', 't',
                (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, 1, 2, 3});
        sender.setParameter("text/parameters", "progress: 1/2\r\n".getBytes("US-ASCII"));
        sender.feedback();

        assertEquals(List.of(new TrackInfo("Still here", "", "")), fixture.sink.tracks());
        assertEquals(List.of(), fixture.sink.progresses());
    }

    /** A sender that says its track before it opens a session has nobody to say it to. */
    @Test public void aTrackSaidWithoutASessionIsAnsweredAndToldToNobody() throws Exception {
        FakeSender sender = fixture.sender(new FakeSender.Options());
        sender.connect();

        sender.setTrackInfo("Title", "Artist", "Album");
        sender.setArtwork(JPEG);
        sender.setProgress(0, 44_100, 88_200);

        assertEquals(List.of(), fixture.sink.events());
    }

    @Test public void aProgressBeforeAnyStreamCountsAtTheRateOfMusic() throws Exception {
        FakeSender sender = fixture.sender(new FakeSender.Options());
        sender.connect();
        sender.info();
        sender.pair();
        sender.setupSession();

        sender.setProgress(0, 44_100, 441_000);

        TrackProgress progress = fixture.sink.progresses().get(0);
        assertEquals(1_000, progress.positionMs);
        assertEquals(10_000, progress.durationMs);
    }

    /**
     * The positions an iPhone said for the sound of a video of its gallery, with the length
     * of the track before (18 November 2026): the journal says so, and no length is shown.
     */
    @Test public void aPositionWellPastTheEndIsSaidAndHasNoLength() throws Exception {
        FakeSender sender = fixture.sender(new FakeSender.Options());
        sender.connect();
        sender.info();
        sender.pair();
        sender.setupSession();

        sender.setProgress(1223021951L, 1238478629L, 1237089806L);

        TrackProgress progress = fixture.sink.progresses().get(0);
        assertEquals(350_491, progress.positionMs);
        assertEquals(0, progress.durationMs);
        assertTrue(fixture.log(), fixture.log().contains("The sender says its track is 31.5 s"
                + " past its end (350.5 s of 319.0 s): not shown"));
    }

    /** A sender that plays its music: a session with a sound stream and no screen. */
    private FakeSender music(FakeSender.Options options) throws Exception {
        FakeSender sender = fixture.sender(options.audioAlac(true));
        sender.connect();
        sender.info();
        sender.pair();
        sender.setupSession();
        sender.setupAudio();
        sender.record();
        return sender;
    }
}
