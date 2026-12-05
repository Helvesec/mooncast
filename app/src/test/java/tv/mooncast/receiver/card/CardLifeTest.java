package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import tv.mooncast.receiver.card.CardLife.State;
import tv.mooncast.receiver.card.CardLife.Step;

/** The life of a card in a window of its own: what its windows do at each thing asked of it. */
public class CardLifeTest {
    private final CardLife life = new CardLife();

    private CardLife in() {
        assertTrue(life.laysNow());
        life.laid();
        assertEquals(State.IN, life.state());
        return life;
    }

    @Test public void aNewCardIsLaidOnceAndComesInOnceDrawn() {
        assertTrue(life.laysNow());
        assertFalse(life.comesInOnceDrawn(false));
        life.laid();
        assertFalse("laid once", life.laysNow());
        assertTrue(life.comesInOnceDrawn(false));
        assertFalse("not while it moves already", life.comesInOnceDrawn(true));
    }

    @Test public void aCardTakenAwayGoesThenIsRemoved() {
        in();
        assertEquals(Step.GO, life.leave());
        assertEquals(State.LEAVING, life.state());
        assertEquals(Step.REMOVE, life.left());
    }

    /** Never laid, hidden or closed, there is nothing to see go: it is removed at once. */
    @Test public void aCardNotInIsRemovedAtOnce() {
        assertEquals(Step.REMOVE, life.leave());
        CardLife hidden = new CardLife();
        hidden.laid();
        hidden.hide();
        assertEquals(Step.REMOVE, hidden.leave());
        CardLife closed = new CardLife();
        closed.close();
        assertEquals("what follows its removal still runs", Step.REMOVE, closed.leave());
    }

    /**
     * Under another card of the app the card goes, and is hidden at its end, its windows kept:
     * the card of the music under a code comes back after it. Removed instead, it came back no
     * more.
     */
    @Test public void aCardThatStepsAsideIsHiddenAtTheEndOfItsGoing() {
        in();
        assertEquals(Step.GO, life.stepAside());
        assertEquals(Step.HIDE, life.left());
        assertEquals(State.HIDDEN, life.state());
        assertEquals(Step.SHOW_AGAIN, life.comeBack());
        assertEquals(State.IN, life.state());
    }

    /** Taken away as it steps aside, the card is removed at the end of its going. */
    @Test public void aCardTakenAwayAsItStepsAsideIsRemovedAtItsEnd() {
        in();
        life.stepAside();
        assertEquals("it goes on going", Step.NONE, life.leave());
        assertEquals(Step.REMOVE, life.left());
    }

    /** Stepping aside as it is taken away, the card is still removed at its end. */
    @Test public void aCardThatStepsAsideAsItIsTakenAwayIsStillRemoved() {
        in();
        life.leave();
        assertEquals(Step.NONE, life.stepAside());
        assertEquals(Step.REMOVE, life.left());
    }

    /** Called back as it goes, the card turns back from where it is, and is in again. */
    @Test public void aCardCalledBackAsItGoesComesInFromWhereItIs() {
        in();
        life.leave();
        assertEquals(Step.ENTER_FROM_HERE, life.comeBack());
        assertEquals(State.IN, life.state());
        assertEquals("its going over, nothing follows", Step.NONE, life.left());
        CardLife aside = new CardLife();
        aside.laid();
        aside.stepAside();
        assertEquals(Step.ENTER_FROM_HERE, aside.comeBack());
    }

    /** Never laid and asked to step aside, the card is hidden; called back, it is laid. */
    @Test public void aCardHiddenBeforeItWasLaidIsLaidAsItComesBack() {
        assertEquals(Step.HIDE, life.stepAside());
        assertEquals(State.HIDDEN, life.state());
        assertEquals(Step.LAY, life.comeBack());
        assertTrue(life.laysNow());
        CardLife hidden = new CardLife();
        assertEquals(Step.HIDE, hidden.hide());
        assertEquals(Step.LAY, hidden.comeBack());
        assertEquals(Step.LAY, new CardLife().comeBack());
    }

    /** Hidden at once, as it goes or is in, the windows are hidden; a closed card is not. */
    @Test public void aCardIsHiddenAtOnceUnlessClosed() {
        in();
        assertEquals(Step.HIDE, life.hide());
        assertEquals(State.HIDDEN, life.state());
        assertFalse("hidden, it does not come in once drawn", life.comesInOnceDrawn(false));
        assertEquals(Step.HIDE, life.stepAside());
        CardLife going = new CardLife();
        going.laid();
        going.leave();
        assertEquals(Step.HIDE, going.hide());
        assertEquals(State.HIDDEN, going.state());
        assertTrue(life.close());
        assertEquals(Step.NONE, life.hide());
    }

    /**
     * A card that says something new comes in as a card of its own: from nothing when it is
     * in, as the message of the home card does. Else it comes back as it would.
     */
    @Test public void aCardInAnewComesInFromNothing() {
        assertEquals(Step.LAY, life.comeInAnew());
        life.laid();
        assertEquals(Step.ENTER_ANEW, life.comeInAnew());
        life.leave();
        assertEquals(Step.ENTER_FROM_HERE, life.comeInAnew());
        life.hide();
        assertEquals(Step.SHOW_AGAIN, life.comeInAnew());
    }

    /** A closed card is closed once, and nothing brings it back. */
    @Test public void aClosedCardStaysClosed() {
        in();
        assertTrue(life.close());
        assertFalse(life.close());
        assertTrue(life.closed());
        assertFalse(life.laysNow());
        assertEquals(Step.NONE, life.comeBack());
        assertEquals(Step.NONE, life.comeInAnew());
        assertEquals(Step.NONE, life.stepAside());
        assertEquals(Step.NONE, life.left());
        assertFalse(life.comesInOnceDrawn(false));
    }

    /** A card in, called back, does nothing: it is in already. */
    @Test public void aCardInCalledBackStaysAsItIs() {
        in();
        assertEquals(Step.NONE, life.comeBack());
        assertEquals(Step.NONE, life.left());
        assertEquals(State.IN, life.state());
    }
}
