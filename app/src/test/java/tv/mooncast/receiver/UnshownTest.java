package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;

import org.junit.Test;
import tv.mooncast.receiver.Unshown.Remedy;
import tv.mooncast.receiver.Unshown.What;

public class UnshownTest {
    @Test public void theSenderOfASessionIsNamed() {
        Unshown said = Unshown.of(false, "Anna's iPhone", MirrorScreenAccess.CAN_BE_GRANTED);
        assertEquals(What.SESSION_FROM, said.what);
        assertEquals("Anna's iPhone", said.sender);
    }

    /** A video handed over outside a session, or a sender that gave no name. */
    @Test public void aSenderWithoutANameIsNotNamed() {
        for (String none : new String[] {null, "", "   "}) {
            Unshown said = Unshown.of(false, none, MirrorScreenAccess.CAN_BE_GRANTED);
            assertEquals(What.SESSION, said.what);
            assertEquals("", said.sender);
        }
    }

    /**
     * A sender that asks for a code has no session yet. The name of another sender, whose
     * session goes on meanwhile, is not the name of the one that asked.
     */
    @Test public void aCodeIsSaidToBeACodeAndNamesNobody() {
        Unshown said = Unshown.of(true, "Anna's iPhone", MirrorScreenAccess.CAN_BE_GRANTED);
        assertEquals(What.CODE, said.what);
        assertEquals("", said.sender);
    }

    @Test public void whereThePermissionCanBeGivenTheViewerIsToldToGiveIt() {
        assertEquals(Remedy.ALLOW,
                Unshown.of(false, "Anna's iPhone", MirrorScreenAccess.CAN_BE_GRANTED).remedy);
        assertEquals(Remedy.ALLOW,
                Unshown.of(true, null, MirrorScreenAccess.CAN_BE_GRANTED).remedy);
    }

    /** A low-memory device that is no television: telling to allow would lead nowhere. */
    @Test public void whereItCannotTheViewerIsToldToOpenTheAppFirst() {
        assertEquals(Remedy.OPEN_FIRST,
                Unshown.of(false, "Anna's iPhone", MirrorScreenAccess.UNAVAILABLE).remedy);
        assertEquals(Remedy.OPEN_FIRST,
                Unshown.of(true, null, MirrorScreenAccess.UNAVAILABLE).remedy);
    }
}
