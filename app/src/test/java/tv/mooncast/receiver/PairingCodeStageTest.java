package tv.mooncast.receiver;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The card of a code goes over 180 ms before its screen closes, and may be called back. */
public class PairingCodeStageTest {
    @Test public void theCardGoesOnceThenTheScreenClosesOnce() {
        PairingCodeStage stage = new PairingCodeStage();
        assertFalse("nothing to close before the card went", stage.gone());
        assertTrue(stage.go());
        assertTrue(stage.going());
        assertFalse("Back while it goes changes nothing", stage.go());
        assertTrue(stage.gone());
        assertFalse(stage.gone());
        assertFalse("a closed screen does not go again", stage.go());
        assertFalse("nor come back", stage.comeBack());
    }

    /**
     * A new code while the card goes: the service asks for the screen again, which is still
     * up, and gets it back instead of a screen that would close under it.
     */
    @Test public void aCardCalledBackWhileItGoesStaysAndMayGoAgain() {
        PairingCodeStage stage = new PairingCodeStage();
        assertFalse("a card that stays is not called back", stage.comeBack());
        stage.go();
        assertTrue(stage.comeBack());
        assertFalse(stage.going());
        assertFalse("the end of the move it left does not close the screen", stage.gone());
        assertTrue(stage.go());
        assertTrue(stage.gone());
    }

    @Test public void aScreenClosedAnotherWayNeitherGoesNorClosesAgain() {
        PairingCodeStage stage = new PairingCodeStage();
        stage.go();
        stage.close();
        assertFalse(stage.gone());
        assertFalse(stage.go());
        assertFalse(stage.comeBack());
    }
}
