package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackInfo;

/** Only a newly identified track fades the artwork and words; the panel stays separate. */
public class MusicContentTransitionTest {
    @Test public void theOldContentLeavesBeforeTheNewContentArrivesWithTheLandscapeCurve() {
        Fixture f = new Fixture();
        f.next();
        // Independently solved cubic Bézier (0.4, 0, 0.2, 1).
        long[] elapsed = {0, 110, 275, 550, 770, 990};
        float[] reveal = {0, .0258630f, .2365874f, .7755613f, .9382455f, .9943539f};
        for (int i = 0; i < elapsed.length; i++) {
            f.transition.advance(100 + elapsed[i], true);
            assertSame(f.first, f.transition.shown());
            assertEquals("out at " + elapsed[i], 1 - reveal[i], f.transition.alpha(), .00001f);
            assertTrue(f.transition.moving());
        }
        for (int i = 0; i < elapsed.length; i++) {
            f.transition.advance(1200 + elapsed[i], true);
            assertSame(f.second, f.transition.shown());
            assertEquals("in at " + elapsed[i], reveal[i], f.transition.alpha(), .00001f);
            assertTrue(f.transition.moving());
        }
        f.transition.advance(2300, true);
        assertEquals(1, f.transition.alpha(), 0);
        assertFalse(f.transition.moving());
    }

    @Test public void firstContentAndLateTitleArtistAlbumOrArtworkNeedNoDeparture() {
        MusicContentTransition<Object> transition = new MusicContentTransition<>();
        Object question = new Object();
        transition.update(track("First", "", ""), question, 0, false);
        assertSame(question, transition.shown());
        Object latest = null;
        TrackInfo[] enrichment = {track("First", "", ""), track("First", "Artist", ""),
                track("First", "Artist", "Album"), track("First", "Artist", "Album")};
        for (TrackInfo info : enrichment) {
            latest = new Object();
            transition.update(info, latest, 100, true);
            assertFalse(transition.moving());
            assertEquals(1, transition.alpha(), 0);
            assertSame(latest, transition.shown());
        }
    }

    @Test public void aChangedKnownArtistIsANewTrackEvenWhenItsTitleIsUnchanged() {
        Fixture f = new Fixture();
        f.transition.update(track("First", "Another artist", "Album"), f.second, 100, true);
        assertTrue(f.transition.moving());
        assertSame(f.first, f.transition.shown());
        f.transition.advance(1200, true);
        assertSame(f.second, f.transition.shown());
        assertEquals(0, f.transition.alpha(), 0);
    }

    @Test public void losingTheWholeIdentityIsANewTrackAndItsReturnAlsoFades() {
        Fixture f = new Fixture();
        Object question = new Object();
        f.transition.update(track("", "", ""), question, 100, true);
        assertTrue(f.transition.moving());
        assertSame(f.first, f.transition.shown());
        f.transition.advance(1200, true);
        assertSame(question, f.transition.shown());
        assertEquals(0, f.transition.alpha(), 0);
        f.transition.advance(2300, true);
        f.transition.update(track("First", "Artist", "Album"), f.second, 2400, true);
        assertTrue(f.transition.moving());
        assertSame(question, f.transition.shown());
    }

    @Test public void metadataDuringDepartureUpdatesTheTargetWithoutRestartingTheFade() {
        Fixture f = new Fixture();
        f.next();
        Object enriched = new Object();
        f.transition.update(track("Second", "Artist", "Later album"), enriched, 1100, true);
        assertSame(f.first, f.transition.shown());
        assertTrue(f.transition.alpha() < .01f);
        f.transition.advance(1200, true);
        assertSame(enriched, f.transition.shown());
        assertEquals(0, f.transition.alpha(), 0);
    }

    @Test public void metadataDuringArrivalDoesNotRepeatTheDepartureOrExtendTheArrival() {
        Fixture f = new Fixture();
        f.next();
        Object enriched = new Object();
        f.transition.update(track("Second", "Artist", "Later album"), enriched, 1750, true);
        assertSame(enriched, f.transition.shown());
        assertEquals(.7755613f, f.transition.alpha(), .00001f);
        f.transition.advance(2300, true);
        assertFalse(f.transition.moving());
        assertSame(enriched, f.transition.shown());
    }

    @Test public void severalTracksDuringDepartureKeepOnlyTheLatestTarget() throws Exception {
        Fixture f = new Fixture();
        f.next();
        Object third = new Object();
        f.transition.update(track("Third", "Artist", "Album"), third, 650, true);
        assertSame(f.first, f.transition.shown());
        assertSame(third, waiting(f.transition));
        f.transition.advance(1200, true);
        assertSame(third, f.transition.shown());
        assertNull(waiting(f.transition));
        f.transition.advance(2300, true);
        assertFalse(f.transition.moving());
    }

    @Test public void anotherTrackDuringArrivalLeavesFromItsCurrentOpacityWithoutAFlash() {
        Fixture f = new Fixture();
        f.next();
        Object third = new Object();
        f.transition.update(track("Third", "Artist", "Album"), third, 1750, true);
        assertSame(f.second, f.transition.shown());
        assertEquals(.7755613f, f.transition.alpha(), .00001f);
        f.transition.advance(2300, true);
        assertEquals(.7755613f * (1 - .7755613f), f.transition.alpha(), .00001f);
        f.transition.advance(2850, true);
        assertSame(third, f.transition.shown());
        assertEquals(0, f.transition.alpha(), 0);
        f.transition.advance(3950, true);
        assertFalse(f.transition.moving());
    }

    @Test public void disabledAnimationsReplaceImmediatelyAndReleaseTheWaitingSnapshot()
            throws Exception {
        Fixture f = new Fixture();
        f.transition.update(track("Second", "Artist", "Album"), f.second, 100, false);
        assertSame(f.second, f.transition.shown());
        assertEquals(1, f.transition.alpha(), 0);
        assertFalse(f.transition.moving());
        assertNull(waiting(f.transition));
    }

    @Test public void disablingAnimationsDuringEitherHalfSettlesOnTheNewContent() {
        for (long elapsed : new long[] {300, 1300}) {
            Fixture f = new Fixture();
            f.next();
            f.transition.advance(elapsed, true);
            assertTrue(f.transition.moving());
            f.transition.advance(elapsed, false);
            assertSame(f.second, f.transition.shown());
            assertEquals(1, f.transition.alpha(), 0);
            assertFalse(f.transition.moving());
        }
    }

    @Test public void aStoppedScreenDoesNotReplayMissedAnimationFramesOnReturn() {
        Fixture f = new Fixture();
        f.next();
        f.transition.advance(60_000, true);
        assertSame(f.second, f.transition.shown());
        assertEquals(1, f.transition.alpha(), 0);
        assertFalse(f.transition.moving());
    }

    @Test public void detachDropsBothSnapshotsAndThePriorTrackIdentity() throws Exception {
        Fixture f = new Fixture();
        f.next();
        f.transition.clear();
        assertNull(f.transition.shown());
        assertNull(waiting(f.transition));
        assertFalse(f.transition.moving());
        f.transition.update(track("Other", "Other artist", ""), f.second, 200, true);
        assertSame(f.second, f.transition.shown());
        assertTrue(f.transition.moving());
        assertEquals(0, f.transition.alpha(), 0);
    }

    private static Object waiting(MusicContentTransition<?> transition) throws Exception {
        Field field = MusicContentTransition.class.getDeclaredField("waiting");
        field.setAccessible(true);
        return field.get(transition);
    }

    private static TrackInfo track(String title, String artist, String album) {
        return new TrackInfo(title, artist, album);
    }

    private static final class Fixture {
        final Object first = new Object();
        final Object second = new Object();
        final MusicContentTransition<Object> transition = new MusicContentTransition<>();

        Fixture() { transition.update(track("First", "Artist", "Album"), first, 0, false); }

        void next() { transition.update(track("Second", "Artist", "Album"), second, 100, true); }
    }
}
