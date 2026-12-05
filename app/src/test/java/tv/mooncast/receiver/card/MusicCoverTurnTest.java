package tv.mooncast.receiver.card;

import static org.junit.Assert.*;
import org.junit.Test;

/** Cover identity and time, independent of metadata, clock ticks and control visibility. */
public final class MusicCoverTurnTest {
    @Test public void anOpeningCoverSeedsTheScreenWithoutTurningOrRemovingItsShadow() {
        MusicCoverTurn<Object> turn = new MusicCoverTurn<>();
        Object cover = new Object();
        assertFalse(turn.shown(cover, 0, true));
        assertEquals(0, turn.angle(500, true), 0);
        assertEquals(1, turn.chrome(500, true), 0);
        assertFalse(turn.moving(500, true));
        assertTrue(turn.shown(new Object(), 2000, true));
        assertEquals(180, turn.angle(2550, true), .001f);
    }

    @Test public void aContentArrivalOwnsTheOpacityWhenANewerCoverJoinsItsTurn() {
        MusicCoverTurn<Object> turn = new MusicCoverTurn<>();
        turn.shown(new Object(), 0, true);
        assertTrue(turn.shown(new Object(), 2000, true, true));
        assertEquals(1, turn.reveal(2500), 0);
        assertFalse(turn.shown(new Object(), 2500, true, false));
        assertEquals("joining does not multiply the arrival's alpha again",
                1, turn.reveal(2500), 0);
        assertEquals(360 * MusicCoverTurnCurve.at(500 / 1100f),
                turn.angle(2500, true), .001f);
        assertTrue(turn.shown(new Object(), 3200, true, false));
        assertEquals("a new turn during the shadow return retires the earlier lens",
                0, turn.reveal(3200), 0);
    }

    @Test public void oneArrivalTurnsForElevenHundredThenRestoresItsChrome() {
        MusicCoverTurn<Object> turn = new MusicCoverTurn<>();
        Object image = new Object();
        turn.shown(null, 0, true);
        assertTrue(turn.shown(image, 100, true));
        assertEquals(0, turn.angle(100, true), 0);
        assertEquals(180, turn.angle(650, true), .001f);
        assertEquals(0, turn.chrome(1199, true), 0);
        assertEquals(0, turn.angle(1200, true), 0);
        assertEquals(0, turn.chrome(1200, true), 0);
        assertEquals(CardCurve.FAST_OUT_SLOW_IN.at(.5f), turn.chrome(1400, true), 0);
        assertEquals(1, turn.chrome(1600, true), 0);
        assertFalse(turn.moving(1600, true));
        turn.shown(image, 60000, true);
        assertFalse("no periodic turn", turn.moving(60000, true));
    }

    @Test public void aNewCoverJoinsTheTurnInsteadOfStartingItAgain() {
        MusicCoverTurn<Object> turn = new MusicCoverTurn<>();
        Object latest = new Object();
        turn.shown(null, 0, true);
        assertTrue(turn.shown(new Object(), 0, true));
        float angle = turn.angle(400, true);
        float reveal = turn.reveal(400);
        assertFalse("a join retains its prepared lens", turn.shown(latest, 400, true));
        assertTrue(turn.owns(latest));
        assertEquals(reveal, turn.reveal(400), 0);
        assertEquals(angle, turn.angle(400, true), 0);
        assertEquals(0, turn.angle(1100, true), 0);
        turn.shown(latest, 1700, true);
        assertFalse(turn.moving(1700, true));
        turn.shown(new Object(), 2000, true);
        assertTrue(turn.moving(2000, true));
    }

    @Test public void emptyGlassDoesNotForgetTheSameAlbum() {
        MusicCoverTurn<Object> turn = new MusicCoverTurn<>();
        Object album = new Object();
        turn.shown(album, 0, true);
        turn.shown(null, 3000, true);
        assertFalse(turn.owns(album));
        turn.shown(album, 3400, true);
        assertFalse(turn.moving(3400, true));
        turn.shown(null, 4000, true);
        turn.shown(new Object(), 4500, true);
        assertTrue(turn.moving(4500, true));
    }

    @Test public void disabledMotionSettlesWithoutOwingALaterTurn() {
        MusicCoverTurn<Object> turn = new MusicCoverTurn<>();
        Object image = new Object();
        turn.shown(image, 0, true);
        turn.shown(image, 200, false);
        assertEquals(0, turn.angle(200, false), 0);
        assertEquals(1, turn.chrome(200, false), 0);
        assertFalse(turn.owns(image));
        turn.shown(image, 300, true);
        assertFalse(turn.moving(300, true));
        Object other = new Object();
        turn.shown(other, 400, false);
        turn.shown(other, 500, true);
        assertFalse(turn.moving(500, true));
    }

    @Test public void hiddenTimeSuspendsAndDetachDropsTheImage() {
        MusicCoverTurn<Object> turn = new MusicCoverTurn<>();
        Object image = new Object();
        turn.shown(null, 0, true);
        turn.shown(image, 0, true);
        float angle = turn.angle(400, true);
        turn.delay(8000);
        assertEquals(angle, turn.angle(8400, true), 0);
        turn.clear();
        assertFalse(turn.moving(8400, true));
        assertEquals(1, turn.chrome(8400, true), 0);
        turn.shown(image, 8500, true);
        assertFalse("a new view seeds its first known cover", turn.moving(8500, true));
    }
}
