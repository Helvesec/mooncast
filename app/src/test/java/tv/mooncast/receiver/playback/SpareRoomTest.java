package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SpareRoomTest {
    private static final long MS = 1_000_000L;
    private static final long SLICE_NS = 100 * MS;

    private final PlaybackDelay delay = new PlaybackDelay();
    private final SpareRoom room = new SpareRoom(delay, PlaybackDelay.Medium.PICTURES);
    private long now = 31_000 * MS;
    private long slices;

    /** One more tenth of a second of the medium, in which it needed {@code neededNs}. */
    private boolean slice(long neededNs) {
        now += SLICE_NS;
        return room.look(neededNs, ++slices, now);
    }

    /** The delay is raised to 100 ms for pictures that need it. */
    private void raise() {
        delay.requireForLatePictures(50 * MS, 30 * MS);
        assertEquals(100 * MS, delay.currentNs());
    }

    @Test public void roomThatHasNotLastedTenSecondsGivesNothingBack() {
        raise();
        // The pictures now need 40 ms: 60 ms more than they have.
        for (int i = 0; i < 100; i++) assertFalse(slice(40 * MS));
        assertEquals(100 * MS, delay.currentNs());
        assertTrue(slice(40 * MS));
        assertEquals(90 * MS, delay.currentNs());
    }

    @Test public void theRoomIsCountedAfreshAfterALookThatFoundNone() {
        raise();
        for (int i = 0; i < 99; i++) assertFalse(slice(40 * MS));
        // One slice in which the delay as it is was needed.
        assertFalse(slice(95 * MS));
        for (int i = 0; i < 100; i++) assertFalse(slice(40 * MS));
        assertEquals(100 * MS, delay.currentNs());
        assertTrue(slice(40 * MS));
    }

    @Test public void stepsAreTakenBackWhileRoomIsLeftAndNoFurther() {
        raise();
        for (int i = 0; i < 1_000; i++) slice(40 * MS);
        // 40 ms needed and 20 ms to spare: a step lower than 60 ms would leave less.
        assertEquals(60 * MS, delay.currentNs());
    }

    @Test public void aStepIsTakenBackEveryFourSecondsAtTheMost() {
        raise();
        for (int i = 0; i < 100; i++) slice(-90 * MS);
        long first = -1;
        long second = -1;
        while (second < 0) {
            if (slice(-90 * MS)) {
                if (first < 0) first = now;
                else second = now;
            }
        }
        assertEquals(PlaybackDelay.LOWER_INTERVAL_NS, second - first);
    }

    @Test public void aDelayOfNothingHasNothingToGiveBack() {
        for (int i = 0; i < 500; i++) assertFalse(slice(-90 * MS));
        assertEquals(0, delay.currentNs());
    }

    @Test public void theDelayGoesBackToNothingForAMediumThatNeedsNone() {
        raise();
        for (int i = 0; i < 100 + 10 * 40; i++) slice(-90 * MS);
        assertEquals(0, delay.currentNs());
    }

    @Test public void aDelayNeededAgainAfterAStepBackIsKeptTwiceAsLongTheNextTime() {
        raise();
        for (int i = 0; i < 100; i++) assertFalse(slice(40 * MS));
        assertTrue(slice(40 * MS));
        assertEquals(90 * MS, delay.currentNs());
        // The pictures come late again: the step was taken back too soon.
        assertFalse(slice(95 * MS));
        raise();
        // Ten seconds of room are no longer enough, twenty are.
        for (int i = 0; i < 200; i++) assertFalse(slice(40 * MS));
        assertEquals(100 * MS, delay.currentNs());
        assertTrue(slice(40 * MS));
        // And forty the time after.
        assertFalse(slice(95 * MS));
        raise();
        for (int i = 0; i < 400; i++) assertFalse(slice(40 * MS));
        assertTrue(slice(40 * MS));
    }

    private static final PlaybackDelay.Medium SOUND = PlaybackDelay.Medium.SOUND;

    @Test public void aMediumThatLosesItsRoomTakesBackTheWordItGave() {
        raise();
        for (int i = 0; i < 100; i++) assertFalse(slice(40 * MS));
        // The pictures tell that 40 ms do for them, and a step is taken back.
        assertTrue(slice(40 * MS));
        assertEquals(90 * MS, delay.currentNs());
        // Then they need the delay as it is. The sound has room, and the step before is
        // old enough: it would take another on the word the pictures gave, did it hold.
        assertFalse(slice(85 * MS));
        assertFalse(delay.giveBack(SOUND, -40 * MS, now + PlaybackDelay.LOWER_INTERVAL_NS));
        assertEquals(90 * MS, delay.currentNs());
    }

    @Test public void roomFoundAgainIsNotToldBeforeItHasLasted() {
        raise();
        for (int i = 0; i < 100; i++) assertFalse(slice(40 * MS));
        assertTrue(slice(40 * MS));
        assertEquals(90 * MS, delay.currentNs());
        // The stream is another one. Its first slices have room, but have not shown that
        // it lasts: what the stream before told holds no longer.
        room.forget();
        slices = 0;
        assertFalse(slice(40 * MS));
        assertFalse(delay.giveBack(SOUND, -40 * MS, now + PlaybackDelay.LOWER_INTERVAL_NS));
        assertEquals(90 * MS, delay.currentNs());
    }

    @Test public void aMediumWithoutRoomSaysSoThoughItNeverHadAny() {
        raise();
        // The sound told that it has room; the pictures, raised for, never did.
        delay.left(PlaybackDelay.Medium.PICTURES);
        assertFalse(slice(95 * MS));
        assertFalse(delay.giveBack(SOUND, -40 * MS, now));
        assertEquals(100 * MS, delay.currentNs());
    }

    @Test public void slicesForgottenAreCountedAgainFromTheFirst() {
        raise();
        for (int i = 0; i < 99; i++) assertFalse(slice(40 * MS));
        // The stream is another one: its slices are counted from zero again.
        room.forget();
        slices = 0;
        for (int i = 0; i < 100; i++) assertFalse(slice(40 * MS));
        assertTrue(slice(40 * MS));
    }
}
