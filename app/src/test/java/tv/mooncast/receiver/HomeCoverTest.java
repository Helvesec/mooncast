package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import tv.mooncast.receiver.HomeCover.Step;

/** When the card of the home screen hides, closes and comes back: one card at a time. */
public class HomeCoverTest {
    private final HomeCover cover = new HomeCover();

    /** The first card comes in, and each new message; the same card said again does not. */
    @Test public void aNewCardComesInAndTheSameOneDoesNotAgain() {
        assertEquals(Step.SHOW, cover.drawn(true));
        assertEquals(Step.NOTHING, cover.drawn(false));
        assertEquals(Step.SHOW, cover.drawn(true));
    }

    /** Over what is on screen, a session opens its screen alone: the card closes, once. */
    @Test public void overWhatIsOnScreenASessionClosesTheCard() {
        cover.lay(CardGround.OVER_SCREEN);
        cover.drawn(true);
        assertEquals(Step.CLOSE, cover.sessionInFront());
        assertTrue(cover.leaving());
        assertEquals(Step.NOTHING, cover.sessionInFront());
        assertEquals(Step.NOTHING, cover.homeInFront(false));
        assertEquals(Step.NOTHING, cover.drawn(true));
        assertFalse(cover.leave());
    }

    /** On the scene the card hides under the session, and comes back after it, once. */
    @Test public void onTheSceneTheCardHidesAndComesBackAfterTheSession() {
        cover.lay(CardGround.SCENE);
        cover.drawn(true);
        assertEquals(Step.HIDE, cover.sessionInFront());
        assertFalse(cover.leaving());
        // Another screen of a session, the mirror after the code: still hidden.
        assertEquals(Step.NOTHING, cover.sessionInFront());
        assertEquals(Step.SHOW, cover.homeInFront(false));
        assertEquals(Step.NOTHING, cover.homeInFront(false));
    }

    /** What the receiver says while the card is hidden waits under the session. */
    @Test public void aCardDrawnWhileHiddenWaitsForTheHomeScreen() {
        cover.drawn(true);
        cover.sessionInFront();
        assertEquals(Step.NOTHING, cover.drawn(true));
        assertEquals(Step.SHOW, cover.homeInFront(false));
    }

    /** Hidden before any card was drawn, there is nothing to bring back but what comes. */
    @Test public void nothingComesBackBeforeACardWasDrawn() {
        assertEquals(Step.HIDE, cover.sessionInFront());
        assertEquals(Step.NOTHING, cover.homeInFront(false));
        assertEquals(Step.SHOW, cover.drawn(true));
    }

    /** The ground is read as the session comes: the permission given since closes the card. */
    @Test public void theCardCoveredDoesWhatItsGroundOfTheMomentSays() {
        cover.lay(CardGround.SCENE);
        cover.lay(CardGround.OVER_SCREEN);
        assertEquals(Step.CLOSE, cover.sessionInFront());
    }

    /**
     * The home screen built again by Android while the card of the code is in front of it, on
     * the scene (a telephone turned, a screen of another size): the new screen knows it from
     * the app, its card stays hidden through the moment Android takes it in front, and comes
     * back only once the code has gone.
     */
    @Test public void aHomeScreenBuiltAgainUnderAScreenOfASessionKeepsItsCardHidden() {
        SessionFront sessions = new SessionFront();
        sessions.onResumed();
        HomeCover rebuilt = new HomeCover();
        rebuilt.lay(CardGround.SCENE);
        assertTrue(sessions.inFront());
        assertEquals(Step.HIDE, rebuilt.sessionInFront());
        assertEquals(Step.NOTHING, rebuilt.homeInFront(sessions.inFront()));
        assertEquals(Step.NOTHING, rebuilt.drawn(true));
        sessions.onPaused();
        assertEquals(Step.SHOW, rebuilt.homeInFront(sessions.inFront()));
    }

    /** Built again over what is on screen under a session: the card closes, as it would have. */
    @Test public void aHomeScreenBuiltAgainOverWhatIsOnScreenUnderASessionCloses() {
        HomeCover rebuilt = new HomeCover();
        rebuilt.lay(CardGround.OVER_SCREEN);
        assertEquals(Step.CLOSE, rebuilt.sessionInFront());
    }

    /** The card waits while a screen of a session is still in front of the home screen. */
    @Test public void theCardDoesNotComeBackWhileASessionIsStillInFront() {
        cover.drawn(true);
        cover.sessionInFront();
        assertEquals(Step.NOTHING, cover.homeInFront(true));
        assertEquals(Step.SHOW, cover.homeInFront(false));
    }

    /** Back or "Fermer": the card leaves once, and nothing comes after. */
    @Test public void theCardLeavesOnce() {
        cover.drawn(true);
        assertTrue(cover.leave());
        assertFalse(cover.leave());
        assertEquals(Step.NOTHING, cover.sessionInFront());
        assertEquals(Step.NOTHING, cover.drawn(true));
    }

    /**
     * The screen of the music comes over the home screen opened while the music plays: on
     * the scene the card hides and the screen stays under it, for the next session to be
     * seen and for a telephone to keep its receiver; over what is on screen it closes. The
     * screen closed in both cases, and MoonCast was no longer open on the scene (merge of
     * the cards, C4, r4c, 18 November 2026).
     */
    @Test public void theScreenOfTheMusicHidesTheCardOnTheSceneAndClosesItOverTheScreen() {
        cover.lay(CardGround.SCENE);
        assertEquals(Step.HIDE, cover.musicInFront());
        assertFalse(cover.leaving());
        assertEquals("the screen of the music resumed", Step.NOTHING, cover.sessionInFront());

        HomeCover overScreen = new HomeCover();
        overScreen.lay(CardGround.OVER_SCREEN);
        assertEquals(Step.CLOSE, overScreen.musicInFront());
        assertTrue(overScreen.leaving());
    }

    /**
     * A card hidden under a screen of a session that stopped the home screen does not come
     * back the moment the home screen is in front again: it waits for the service, which
     * may bring the screen of the music in front instead. It showed a moment, then hid.
     * Under a screen that did not stop it, the card comes back at
     * once, as before.
     */
    @Test public void aCardHiddenWhileTheScreenStoppedWaitsForTheService() {
        cover.lay(CardGround.SCENE);
        cover.drawn(true);
        cover.musicInFront();
        cover.stopped();

        assertEquals(Step.NOTHING, cover.homeInFront(false));
        assertEquals(Step.SHOW, cover.heard(false, false));
        assertEquals(Step.NOTHING, cover.homeInFront(false));
    }

    /** The service brings the screen of the music again: the card stays hidden. */
    @Test public void aCardThatWaitedForTheServiceStaysHiddenUnderTheMusic() {
        cover.lay(CardGround.SCENE);
        cover.drawn(true);
        cover.musicInFront();
        cover.stopped();
        assertEquals(Step.NOTHING, cover.homeInFront(false));

        assertEquals(Step.NOTHING, cover.musicInFront());
        assertEquals(Step.NOTHING, cover.drawn(true));
    }

    /**
     * The screen of the music the service brings in front of the home screen opened while
     * the music plays: its card hides before the screen of the music is up, and stays hidden
     * once the service was heard. It came in again at once, and hid a moment later as the
     * screen of the music came in front.
     */
    @Test public void theCardHiddenForTheMusicStaysHiddenOnceTheServiceIsHeard() {
        cover.lay(CardGround.SCENE);
        assertEquals(Step.HIDE, cover.musicInFront());
        assertEquals(Step.NOTHING, cover.drawn(true));

        assertEquals(Step.NOTHING, cover.heard(true, false));
        assertEquals(Step.NOTHING, cover.sessionInFront());
        assertEquals("the music over", Step.SHOW, cover.homeInFront(false));
    }

    /** The service heard while a screen of a session is still in front: the card waits on. */
    @Test public void theServiceHeardUnderASessionLeavesTheCardHidden() {
        cover.drawn(true);
        cover.sessionInFront();
        cover.stopped();
        assertEquals(Step.NOTHING, cover.heard(false, true));
        assertEquals(Step.SHOW, cover.homeInFront(false));
    }

    /** Hidden under a screen that only covered the home screen, the card comes back at once. */
    @Test public void aCardHiddenUnderACoveringScreenComesBackAtOnce() {
        cover.drawn(true);
        cover.sessionInFront();
        assertEquals(Step.SHOW, cover.homeInFront(false));
    }

    /**
     * The home screen opened while the card of a failure says why, no screen of the app in
     * front of it: the home card lay over the card of the failure, its title read through it.
     * The words of the failure end. Not so for a home
     * screen started under a screen of the app, the card of the failure itself among them,
     * which ended the card it lay under (reserve 2 of the second reader).
     */
    @Test public void theHomeScreenInFrontEndsTheWordsOfAFailureOnlyWithNoScreenOverIt() {
        assertTrue(cover.endsAFailure(false));
        assertFalse(cover.endsAFailure(true));
        cover.leave();
        assertFalse("going", cover.endsAFailure(false));
    }
}
