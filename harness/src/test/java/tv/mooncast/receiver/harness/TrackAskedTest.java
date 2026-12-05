package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** What the test sender says of its track, by the feature bits of its receiver. */
public final class TrackAskedTest {
    @Test public void theReceiverOfTheTrialsOf15NovemberAskedForNothing() {
        TrackAsked asked = TrackAsked.by(0x8004293L);
        assertFalse(asked.cover);
        assertFalse(asked.progress);
        assertFalse(asked.texts);
    }

    @Test public void theReceiverOfTheTrialsOf16NovemberAskedForAllThree() {
        TrackAsked asked = TrackAsked.by(0x803C293L);
        assertTrue(asked.cover);
        assertTrue(asked.progress);
        assertTrue(asked.texts);
    }

    @Test public void eachBitAsksForItsOwnPart() {
        TrackAsked asked = TrackAsked.by(1L << 15);
        assertTrue(asked.cover);
        assertFalse(asked.progress);
        assertFalse(asked.texts);
    }

    @Test public void whatWasToBeSaidAndIsNotAskedForIsNamed() {
        assertEquals("the title, the cover, the progress",
                TrackAsked.by(0x8004293L).unasked(true, true, true));
        assertEquals("the progress", TrackAsked.by(1L << 15 | 1L << 17).unasked(true, true, true));
        assertEquals("", TrackAsked.by(0x8004293L).unasked(false, false, false));
        assertEquals("", TrackAsked.by(0x803C293L).unasked(true, true, true));
    }
}
