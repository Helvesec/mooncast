package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;

import org.junit.Test;
import tv.mooncast.receiver.Rename.Step;

/** A device renamed in its settings renames the receiver, and cuts no sender for it. */
public class RenameTest {
    @Test public void theSameNameChangesNothing() {
        Rename rename = new Rename();
        assertEquals(Step.NONE, rename.onWanted("Salon", "Salon", false));
        assertEquals(Step.NONE, rename.onWanted("Salon", "Salon", true));
    }

    @Test public void anIdleReceiverTakesTheNewNameAtOnce() {
        assertEquals(Step.NOW, new Rename().onWanted("Salon", "Chambre", false));
    }

    @Test public void aRenameWaitsForTheSenderThatIsServedToLeave() {
        Rename rename = new Rename();
        assertEquals(Step.LATER, rename.onWanted("Salon", "Chambre", true));
        assertEquals(Step.STILL_LATER, rename.onWanted("Salon", "Chambre", true));
        assertEquals(Step.STILL_LATER, rename.onWanted("Salon", "Chambre", true));
        assertEquals(Step.NOW, rename.onWanted("Salon", "Chambre", false));
        // The receiver was started again under the new name.
        assertEquals(Step.NONE, rename.onWanted("Chambre", "Chambre", false));
    }

    @Test public void theLastNameGivenWhileASenderIsServedIsTheOneTaken() {
        Rename rename = new Rename();
        assertEquals(Step.LATER, rename.onWanted("Salon", "Chambre", true));
        assertEquals(Step.LATER, rename.onWanted("Salon", "Bureau", true));
        assertEquals(Step.STILL_LATER, rename.onWanted("Salon", "Bureau", true));
        assertEquals(Step.NOW, rename.onWanted("Salon", "Bureau", false));
    }

    @Test public void aDeviceGivenItsFormerNameBackWhileItWaitedChangesNothing() {
        Rename rename = new Rename();
        assertEquals(Step.LATER, rename.onWanted("Salon", "Chambre", true));
        assertEquals(Step.NONE, rename.onWanted("Salon", "Salon", true));
        assertEquals(Step.NONE, rename.onWanted("Salon", "Salon", false));
        // A later rename is told anew, as the first.
        assertEquals(Step.LATER, rename.onWanted("Salon", "Chambre", true));
    }
}
