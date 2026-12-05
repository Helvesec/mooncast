package tv.mooncast.receiver.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

/** What stands in front of the card of the music, one thing at a time and together. */
public final class CardCoverTest {
    private final CardCover cover = new CardCover((task, delayMs) -> {}, () -> true);

    @Test public void nothingInFrontLeavesTheCardItsPlace() {
        assertTrue(cover.clear());
        assertFalse(cover.cardComesBack());
    }

    @Test public void eachThingInFrontKeepsTheCardAway() {
        cover.home(true);
        assertFalse("the home screen of the app", cover.clear());
        cover.home(false);

        cover.otherCard(true);
        assertFalse("the card of a pairing code or of a failure", cover.clear());
        cover.otherCard(false);

        cover.media(true);
        assertFalse("what the player shows", cover.clear());
        cover.media(false);

        cover.lent(true);
        assertFalse("the video the sender of the session handed over", cover.clear());
        cover.lent(false);

        assertTrue(cover.clear());
    }

    /** The card stays away until the last of what stood in front of it is gone. */
    @Test public void theCardWaitsForAllOfIt() {
        cover.otherCard(true);
        cover.media(true);

        cover.media(false);

        assertFalse(cover.clear());
        cover.otherCard(false);
        assertTrue(cover.clear());
    }

    /**
     * Another card, what the player shows and the video of the sender go by themselves, and
     * the card of the music comes back after them: a silence it said is kept meanwhile. The
     * home screen of the app shows the music on its own screen instead.
     */
    @Test public void theCardComesBackAfterAllButTheHomeScreen() {
        cover.home(true);
        assertFalse(cover.cardComesBack());
        cover.home(false);

        cover.otherCard(true);
        assertTrue(cover.cardComesBack());
        cover.otherCard(false);

        cover.media(true);
        assertTrue(cover.cardComesBack());
        cover.media(false);

        cover.lent(true);
        assertTrue(cover.cardComesBack());
        assertTrue(cover.lent());
    }

    /**
     * The video of the sender over its music, left with Home: it plays on for its sound,
     * and the card stands for it over what the viewer went to. Its screen and the session
     * it covers keep the card away no longer; the home screen and another card still do.
     */
    @Test public void aVideoHeardAloneLeavesTheCardItsPlace() {
        cover.media(true);
        cover.lent(true);
        cover.unseen(true);

        assertTrue(cover.clear());
        cover.home(true);
        assertFalse(cover.clear());
        cover.home(false);
        cover.otherCard(true);
        assertFalse(cover.clear());
    }

    /** It is over once it neither shows nor covers the session, whichever goes first. */
    @Test public void aVideoHeardAloneIsOverWithItsScreenAndItsCover() {
        cover.media(true);
        cover.lent(true);
        cover.unseen(true);
        cover.media(false);
        assertTrue(cover.unseen());
        cover.lent(false);
        assertFalse(cover.unseen());
        assertTrue(cover.clear());

        cover.media(true);
        cover.lent(true);
        cover.unseen(true);
        cover.lent(false);
        assertTrue(cover.unseen());
        cover.media(false);
        assertFalse(cover.unseen());

        cover.media(true);
        cover.unseen(true);
        cover.unseen(false);
        assertFalse(cover.clear());
    }

    @Test public void theHomeScreenIsToldApart() {
        cover.home(true);

        assertTrue(cover.home());
        assertFalse(cover.lent());
    }

    // ---- The card the viewer hid ----

    /** Hidden, the card is never clear, whatever stands in front of it or not. */
    @Test public void theCardTheViewerHidIsNeverClear() {
        cover.hide();

        assertFalse(cover.clear());
        cover.unseen(true);
        assertFalse(cover.clear());
    }

    /** Nor does it come back by itself after what stood in front of it. */
    @Test public void aHiddenCardDoesNotComeBackByItself() {
        cover.otherCard(true);
        cover.hide();

        assertFalse(cover.cardComesBack());
        cover.otherCard(false);
        assertFalse(cover.clear());
    }

    /** MoonCast opened again brings it back. */
    @Test public void theAppOpenedEndsTheHiding() {
        cover.hide();

        cover.appOpened();

        assertTrue(cover.clear());
    }

    /**
     * So does something else that begins: a sound of the session that closed and opens
     * again, a video or a photo of its sender that takes the screen.
     */
    @Test public void somethingElseThatBeginsEndsTheHiding() {
        cover.hide();
        cover.somethingElseBegins();
        assertTrue(cover.clear());

        cover.hide();
        cover.lent(true);
        cover.lent(false);
        assertTrue(cover.clear());
    }

    /**
     * A video seen to its end brings the music left back for what follows; it lapses after
     * the time a kept screen waits for the song, or at once with the sleep of the device.
     * Opened by the viewer, or with another session, it lapses no more.
     */
    @Test public void whatAVideoSeenBroughtBackLapses() {
        List<Runnable> due = new ArrayList<>();
        int[] lapsed = {0};
        CardCover brought = new CardCover((task, delayMs) -> {
            assertEquals(CardCover.BROUGHT_BACK_MS, delayMs);
            due.add(task);
        }, () -> { lapsed[0]++; return true; });

        brought.seen(true);
        assertTrue(brought.seenToItsEnd(false));
        assertTrue("the music was not left: nothing to bring back", due.isEmpty());

        // Brought back, then seen again before it lapsed: the music is no longer left then,
        // and it is brought back once more. Only the last lapses.
        for (boolean left : new boolean[] {true, false}) {
            brought.seen(true);
            assertTrue(brought.seenToItsEnd(left));
        }
        assertEquals(2, due.size());
        due.get(0).run();
        assertEquals(0, lapsed[0]);
        due.get(1).run();
        assertEquals(1, lapsed[0]);
        brought.asleep();
        assertEquals("once", 1, lapsed[0]);

        brought.seen(true);
        brought.seenToItsEnd(true);
        brought.asleep();
        assertEquals("at once asleep", 2, lapsed[0]);
        due.get(2).run();
        assertEquals(2, lapsed[0]);

        brought.seen(true);
        brought.asleep();
        assertFalse("asleep, what was seen is not", brought.seenToItsEnd(true));

        for (String how : new String[] {"opened", "another session"}) {
            brought.seen(true);
            brought.seenToItsEnd(true);
            if (how.equals("opened")) brought.appOpened(); else brought.forget();
            due.get(due.size() - 1).run();
            brought.asleep();
            assertEquals(how, 2, lapsed[0]);
        }
    }

    @Test public void aScreenStillUpAtExpiryIsLeftOnceGone() {
        List<Runnable> due = new ArrayList<>();
        CardCover brought = new CardCover((task, delayMs) -> due.add(task), () -> false);
        brought.seen(true);
        brought.seenToItsEnd(true);
        due.get(0).run();
        assertTrue(brought.leftOnceGone());

        // A second video renews the temporary return even after the first window expired.
        brought.seen(true);
        brought.seenToItsEnd(false);
        assertFalse(brought.leftOnceGone());
        assertEquals(2, due.size());
        brought.asleep();
        assertTrue(brought.leftOnceGone());
        brought.appOpened();
        assertFalse(brought.leftOnceGone());
        due.get(1).run();
        assertFalse(brought.leftOnceGone());

        brought.seen(true);
        brought.seenToItsEnd(true);
        brought.asleep();
        assertTrue(brought.leftOnceGone());
        brought.forget();
        assertFalse(brought.leftOnceGone());
        due.get(2).run();
        assertFalse(brought.leftOnceGone());
    }

    @Test public void theEndOfTheSessionForgetsThatItWasHidden() {
        cover.hide();

        cover.forget();

        assertTrue(cover.clear());
    }
}
