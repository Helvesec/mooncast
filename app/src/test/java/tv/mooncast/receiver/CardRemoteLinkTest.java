package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

/**
 * Where the card of the music laid over the other apps and the service the viewer turned on
 * meet: the service is told whether a card is laid, so
 * that it asks for the keys only then; a card that goes, or a service that dies, leaves the
 * remote to the app in front.
 */
public class CardRemoteLinkTest {
    private final CardRemoteLink link = new CardRemoteLink();
    /** What the service heard: whether a card is laid. */
    private final List<Boolean> heard = new ArrayList<>();
    private final CardRemoteLink.Service service = heard::add;

    /** A card that holds the remote once it is given it. */
    private static final class Card implements CardRemoteLink.Card {
        boolean holds;

        @Override public boolean holds() {
            return holds;
        }

        @Override public void take() {
            holds = true;
        }

        @Override public void release() {
            holds = false;
        }

        @Override public boolean key(int code, boolean down, int repeats, long atMs) {
            return holds;
        }
    }

    @Test public void noCardNoKeys() {
        link.connected(service);
        assertEquals(List.of(false), heard);
        assertNull(link.card());
    }

    @Test public void theServiceAsksForTheKeysWhileACardIsLaid() {
        link.connected(service);
        Card card = new Card();
        link.laid(card);
        assertSame(card, link.card());
        link.lifted(card);
        assertNull(link.card());
        assertEquals(List.of(false, true, false), heard);
    }

    /** A service turned on while a card is laid asks for the keys at once. */
    @Test public void aServiceConnectedUnderACardAsksForTheKeysAtOnce() {
        link.laid(new Card());
        link.connected(service);
        assertEquals(List.of(true), heard);
    }

    /** A card laid in place of another one takes its place; the first one holds nothing. */
    @Test public void aCardLaidInPlaceOfAnotherTakesItsPlace() {
        link.connected(service);
        Card first = new Card();
        Card second = new Card();
        link.laid(first);
        first.take();
        link.laid(second);
        assertFalse(first.holds);
        assertSame(second, link.card());
        link.lifted(first);
        assertSame(second, link.card());
        assertEquals(List.of(false, true), heard);
    }

    /** The service gone, its card gives the remote back: the keys are the launcher's again. */
    @Test public void theServiceGoneTheCardGivesTheRemoteBack() {
        Card card = new Card();
        link.laid(card);
        link.connected(service);
        card.take();
        link.disconnected(service);
        assertFalse(card.holds);
        link.lifted(card);
        assertEquals(List.of(true), heard);
    }

    /** An earlier service that leaves does not take the remote from the one that came after. */
    @Test public void anEarlierServiceLeavingChangesNothing() {
        List<Boolean> earlier = new ArrayList<>();
        CardRemoteLink.Service gone = earlier::add;
        link.connected(gone);
        link.connected(service);
        Card card = new Card();
        link.laid(card);
        card.take();
        link.disconnected(gone);
        assertTrue(card.holds);
        assertEquals(List.of(false), earlier);
    }
}
