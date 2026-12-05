package tv.mooncast.receiver;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The card of a failure goes over 180 ms before its screen closes, and comes back for a
 * failure said while it goes.
 */
public class FailureCardStageTest {
    @Test public void aFinishedDepartureClosesTheScreenOnce() {
        FailureCardStage stage = new FailureCardStage();
        assertFalse("a card that stays is not leaving", stage.leaving());
        assertFalse("nothing to close before the card went", stage.gone());
        assertTrue(stage.go());
        assertTrue(stage.leaving());
        assertFalse("Close while it goes changes nothing", stage.go());
        assertFalse("nor does a viewer who went elsewhere", stage.close());
        assertTrue(stage.gone());
        assertFalse(stage.gone());
        assertFalse("a closed screen does not go again", stage.go());
        assertFalse("nor come back", stage.comeBack());
    }

    @Test public void aFailureSaidWhileTheCardGoesBringsItBack() {
        FailureCardStage stage = new FailureCardStage();
        assertFalse("a card that stays is not called back", stage.comeBack());
        stage.go();
        assertTrue(stage.comeBack());
        assertFalse(stage.leaving());
        assertFalse("the end of the move it left does not close the screen", stage.gone());
        assertTrue("it may go again", stage.go());
        assertTrue(stage.gone());
    }

    /** Never shown, or left for elsewhere: the screen closes at once, and once. */
    @Test public void aScreenClosedAtOnceNeitherGoesNorComesBack() {
        FailureCardStage stage = new FailureCardStage();
        assertTrue(stage.close());
        assertTrue(stage.leaving());
        assertFalse(stage.close());
        assertFalse(stage.go());
        assertFalse(stage.gone());
        assertFalse(stage.comeBack());
    }
}
