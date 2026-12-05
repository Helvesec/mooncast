package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.ForegroundPlace.Note;

/** What the home screen is given to say of a place in the foreground the system refused. */
public class ForegroundPlaceTest {
    /** What outlives the service and its process, and each change it was asked for. */
    private static final class Kept implements ForegroundPlace.Memory {
        boolean refused;
        final List<Boolean> asked = new ArrayList<>();

        @Override public boolean refused() {
            return refused;
        }

        @Override public void keep(boolean refused) {
            this.refused = refused;
            asked.add(refused);
        }
    }

    private final Kept memory = new Kept();
    private final ForegroundPlace place = new ForegroundPlace(memory);

    @Test public void aPlaceTheSystemGaveIsNothingToTell() {
        assertEquals(Note.NONE, place.note());
        assertFalse(place.held());

        place.onEntered();

        assertEquals(Note.NONE, place.note());
        assertTrue(place.held());
        assertTrue("nothing is written for a place that was given", memory.asked.isEmpty());
    }

    @Test public void aPlaceRefusedIsToldForAsLongAsTheServiceRunsWithoutIt() {
        place.onRefused();

        assertEquals(Note.REFUSED, place.note());
        assertFalse(place.held());

        // A home screen said it and left: nothing mended it, the next one says it too.
        place.onTold();
        assertEquals(Note.REFUSED, place.note());
        assertTrue(memory.refused);
    }

    /**
     * The service was started again by the system while the app was closed, and refused.
     * Opening the app asks again before the home screen is drawn: the screen used to find
     * nothing to say, and the only trace was one line of the log.
     */
    @Test public void aPlaceRefusedThenGivenAtTheOpeningIsStillTold() {
        place.onRefused();
        place.onEntered();

        assertEquals(Note.WAS_REFUSED, place.note());
        assertTrue(place.held());
    }

    @Test public void itIsToldByOneHomeScreenAndNotByTheNext() {
        place.onRefused();
        place.onEntered();
        assertEquals(Note.WAS_REFUSED, place.note());
        // Read as often as the screen looks: reading forgets nothing.
        assertEquals(Note.WAS_REFUSED, place.note());

        place.onTold();

        assertEquals(Note.NONE, place.note());
        assertTrue(place.held());
        assertFalse(memory.refused);
    }

    @Test public void aNewRefusalAfterOneThatWasToldIsToldAgain() {
        place.onRefused();
        place.onEntered();
        place.onTold();

        place.onRefused();

        assertEquals(Note.REFUSED, place.note());
        place.onEntered();
        assertEquals(Note.WAS_REFUSED, place.note());
    }

    /** A screen that showed nothing and left forgets nothing either. */
    @Test public void aHomeScreenThatLeavesBeforeTheRefusalTakesNothingAway() {
        place.onEntered();
        place.onTold();
        place.onRefused();

        assertEquals(Note.REFUSED, place.note());
        assertEquals(List.of(true), memory.asked);
    }

    /**
     * Measured on the bench: the system stops a service that was refused the foreground a
     * minute later, the app closed. Whoever then opens the app meets a new service, in a
     * new process more often than not, which was given its place: what the old one
     * remembered of the refusal was lost when it was needed.
     */
    @Test public void aRefusalIsToldByTheServiceThatComesAfterTheOneThatWasRefused() {
        place.onRefused();

        ForegroundPlace next = new ForegroundPlace(memory);

        assertEquals("before the system answered the new service", Note.REFUSED, next.note());
        next.onEntered();
        assertEquals(Note.WAS_REFUSED, next.note());
    }

    @Test public void onceToldItIsNotToldByTheServicesThatComeAfter() {
        place.onRefused();
        ForegroundPlace next = new ForegroundPlace(memory);
        next.onEntered();
        next.onTold();

        assertEquals(Note.NONE, new ForegroundPlace(memory).note());
        assertEquals(List.of(true, false), memory.asked);
    }

    /**
     * At boot or after an update the system may refuse to start the service at all: there
     * is then no service to remember it, and the receiver is gone until the app is opened.
     */
    @Test public void aStartRefusedWhileTheAppWasClosedIsToldByTheServiceStartedLater() {
        new ForegroundPlace(memory).onStartRefused();

        ForegroundPlace opened = new ForegroundPlace(memory);

        assertEquals(Note.REFUSED, opened.note());
        opened.onEntered();
        assertEquals(Note.WAS_REFUSED, opened.note());
    }

    /** The home screen then keeps the service alive by itself, for as long as it is shown. */
    @Test public void aStartRefusedToTheHomeScreenIsToldAsAPlaceRefused() {
        place.onStartRefused();

        assertEquals(Note.REFUSED, place.note());
        assertFalse(place.held());
    }

    @Test public void aStartRefusedToAServiceThatHoldsItsPlaceTakesNothingFromIt() {
        place.onEntered();

        place.onStartRefused();

        assertTrue(place.held());
        assertEquals(Note.NONE, place.note());
        assertTrue(memory.asked.isEmpty());
    }

    /** One file written when the system refuses, not one at each start it refuses again. */
    @Test public void aRefusalAlreadyKeptIsNotWrittenAgain() {
        place.onRefused();
        place.onRefused();
        ForegroundPlace next = new ForegroundPlace(memory);
        next.onRefused();

        assertEquals(List.of(true), memory.asked);
        assertEquals(Note.REFUSED, next.note());
    }
}
