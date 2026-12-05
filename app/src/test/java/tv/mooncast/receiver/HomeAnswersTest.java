package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;

/**
 * How long a card of the home screen the viewer answered stays answered: until the viewer
 * leaves the screen, which on a television without the permission stays open under Home.
 */
public class HomeAnswersTest {
    private final HomeAnswers answers = new HomeAnswers();

    /** The card of the permission after "Plus tard", then "Continuer", as the screen sees it. */
    private HomeMessages.Message first(Unshown unshown) {
        return HomeMessages.first(ForegroundPlace.Note.NONE, unshown,
                MirrorScreenAccess.Offer.SETTING, false, answers.answered(unshown));
    }

    private void answerTheCardsOfThePermission() {
        answers.answer(HomeMessages.Message.ALLOW, null);
        answers.answer(HomeMessages.Message.KEEP_OPEN, null);
        assertNull(first(null));
    }

    /** Home, then MoonCast from the launcher or from "Ouvrir" of the alert: card 09 again. */
    @Test public void answeredLeftAndOpenedAgainTheCardComesBack() {
        answerTheCardsOfThePermission();
        assertTrue(answers.stopped(false, false, false));
        answers.inFront();
        assertEquals(HomeMessages.Message.ALLOW, first(null));
    }

    /** A telephone turned: the system builds the screen again, which has not been left. */
    @Test public void answeredAndTurnedTheCardDoesNotComeBack() {
        answerTheCardsOfThePermission();
        assertFalse(answers.stopped(true, false, false));
        HomeAnswers rebuilt = new HomeAnswers();
        rebuilt.keep(answers.kept());
        assertNull(HomeMessages.first(ForegroundPlace.Note.NONE, null,
                MirrorScreenAccess.Offer.SETTING, false, rebuilt.answered(null)));
    }

    /**
     * The device went to sleep with the screen in front, and woke: the viewer left nothing,
     * and the cards answered do not ask again. They did.
     */
    @Test public void aDeviceAsleepLeavesTheAnswers() {
        answerTheCardsOfThePermission();
        assertFalse(answers.stopped(false, false, true));
        answers.inFront();
        assertNull(first(null));
    }

    /** A session lay over the screen, and gave it back: the app was not opened again. */
    @Test public void aSessionInFrontLeavesTheAnswers() {
        answerTheCardsOfThePermission();
        assertFalse(answers.stopped(false, true, false));
        assertNull(first(null));
    }

    /**
     * The setting, or the dialog of the notifications, the card opened lies over the screen
     * until the viewer comes back from it; the screen left afterwards asks again.
     */
    @Test public void whatTheCardOpenedLeavesTheAnswersUntilTheScreenIsInFrontAgain() {
        answerTheCardsOfThePermission();
        answers.cardOpened();
        assertFalse(answers.stopped(false, false, false));
        assertNull(first(null));
        answers.inFront();
        assertTrue(answers.stopped(false, false, false));
        assertEquals(HomeMessages.Message.ALLOW, first(null));
    }

    /**
     * The setting the card opened left by Home, and MoonCast opened again: the request that
     * comes to the screen stopped under the setting is an opening, and the cards ask again.
     * They did not until the app was left and opened a second time.
     */
    @Test public void aRequestToTheScreenStoppedUnderWhatTheCardOpenedIsAnOpening() {
        answerTheCardsOfThePermission();
        answers.cardOpened();
        assertFalse(answers.stopped(false, false, false));
        assertTrue(answers.openingRequested());
        answers.inFront();
        assertEquals(HomeMessages.Message.ALLOW, first(null));
        assertFalse("forgotten once", answers.openingRequested());
    }

    /**
     * The same with nothing answered: "Ouvrir les réglages" of the card that offers the remote of
     * the card answers nothing as it leaves, and the request is still an opening, which the way
     * back needs to know (RemoteTrip). It was told only when answers were forgotten.
     */
    @Test public void aRequestIsAnOpeningWithNothingAnswered() {
        answers.cardOpened();
        assertFalse(answers.stopped(false, false, false));
        assertTrue(answers.openingRequested());
        assertFalse("told once", answers.openingRequested());
    }

    /** Back from the setting brings no request: the answers hold, and a later request too. */
    @Test public void backFromWhatTheCardOpenedKeepsTheAnswers() {
        answerTheCardsOfThePermission();
        answers.cardOpened();
        assertFalse(answers.stopped(false, false, false));
        answers.inFront();
        assertNull(first(null));
        assertFalse(answers.openingRequested());
        assertNull(first(null));
    }

    /**
     * A request to the screen in front (the options of a bench), or under the dialog of the
     * notifications, which does not stop it, changes nothing.
     */
    @Test public void aRequestToTheScreenNotStoppedChangesNothing() {
        answerTheCardsOfThePermission();
        assertFalse(answers.openingRequested());
        answers.cardOpened();
        assertFalse(answers.openingRequested());
        assertNull(first(null));
        // Under a session, asleep or built again: the request is not one of Home either.
        for (boolean[] stop : new boolean[][] {{true, false, false}, {false, true, false},
            {false, false, true}}) {
            assertFalse(answers.stopped(stop[0], stop[1], stop[2]));
            assertFalse(answers.openingRequested());
            assertNull(first(null));
        }
    }

    /** "Continuer" on card 12, then a second screen not shown: card 12 says the second one. */
    @Test public void aSecondScreenNotShownAsksAgain() {
        Unshown iPhone = Unshown.of(false, "iPhone d'essai", MirrorScreenAccess.CAN_BE_GRANTED);
        Unshown iPad = Unshown.of(false, "iPad de Léa", MirrorScreenAccess.CAN_BE_GRANTED);
        assertEquals(HomeMessages.Message.UNSHOWN, first(iPhone));
        answers.answer(HomeMessages.Message.UNSHOWN, iPhone);
        assertEquals(HomeMessages.Message.ALLOW, first(iPhone));
        assertEquals(HomeMessages.Message.UNSHOWN, first(iPad));
    }

    /** What card 12 said is not kept through a rebuild: it is the service that forgets it. */
    @Test public void theAnswerToAScreenNotShownIsNotKept() {
        answers.answer(HomeMessages.Message.UNSHOWN,
                Unshown.of(false, "iPad de Léa", MirrorScreenAccess.CAN_BE_GRANTED));
        answers.answer(HomeMessages.Message.NOTIFICATIONS, null);
        assertEquals(Collections.singletonList("NOTIFICATIONS"), answers.kept());
    }

    /**
     * Built again while it is stopped under what the card opened (the size of the text changed
     * on the screen of Accessibility), the screen keeps that it stopped there: Home, then
     * MoonCast opened again, is an opening, and the cards ask again. Only the answers went in
     * what the screen kept of itself, and the card did not ask again.
     */
    @Test public void builtAgainUnderWhatTheCardOpenedARequestIsStillAnOpening() {
        answerTheCardsOfThePermission();
        answers.cardOpened();
        assertFalse(answers.stopped(false, false, false));
        HomeAnswers rebuilt = new HomeAnswers();
        rebuilt.keep(answers.kept());
        rebuilt.keepUnderCard(answers.keptUnderCard());
        assertTrue(rebuilt.openingRequested());
        rebuilt.inFront();
        assertEquals(HomeMessages.Message.ALLOW, HomeMessages.first(ForegroundPlace.Note.NONE,
                null, MirrorScreenAccess.Offer.SETTING, false, rebuilt.answered(null)));
    }

    /** The same, then Back from what the card opened, which brings no request: answers kept. */
    @Test public void builtAgainUnderWhatTheCardOpenedBackKeepsTheAnswers() {
        answerTheCardsOfThePermission();
        answers.cardOpened();
        assertFalse(answers.stopped(false, false, false));
        HomeAnswers rebuilt = new HomeAnswers();
        rebuilt.keep(answers.kept());
        rebuilt.keepUnderCard(answers.keptUnderCard());
        rebuilt.inFront();
        assertFalse(rebuilt.keptUnderCard());
        assertFalse(rebuilt.openingRequested());
        assertNull(HomeMessages.first(ForegroundPlace.Note.NONE, null,
                MirrorScreenAccess.Offer.SETTING, false, rebuilt.answered(null)));
    }

    /**
     * Built again under what the card opened while only paused there, as under the panel of
     * Accessibility of the emulator, where the size of the text changes: the screen keeps
     * that the card opened it. Home there, then MoonCast, is still an opening. Without it,
     * the screen built again forgot it, Home forgot nothing, and the card said "Le réglage
     * n'est pas encore activé" instead of its first card.
     */
    @Test public void builtAgainWhilePausedUnderWhatTheCardOpenedARequestIsStillAnOpening() {
        answers.cardOpened();
        HomeAnswers rebuilt = builtAgain(answers);
        assertFalse(rebuilt.stopped(false, false, false));
        assertTrue(rebuilt.openingRequested());
    }

    /**
     * The same, then Back from what the card opened: the screen stays in front, and Home
     * from there leaves it.
     */
    @Test public void builtAgainWhilePausedBackThenHomeLeavesTheScreen() {
        answerTheCardsOfThePermission();
        answers.cardOpened();
        HomeAnswers rebuilt = builtAgain(answers);
        rebuilt.inFront();
        assertFalse(rebuilt.keptCardOpened());
        assertTrue("forgotten", rebuilt.stopped(false, false, false));
        assertFalse(rebuilt.openingRequested());
    }

    /** What the screen keeps of {@code answers} as the system builds it again, taken back. */
    private static HomeAnswers builtAgain(HomeAnswers answers) {
        HomeAnswers rebuilt = new HomeAnswers();
        rebuilt.keep(answers.kept());
        rebuilt.keepUnderCard(answers.keptUnderCard());
        rebuilt.keepCardOpened(answers.keptCardOpened());
        return rebuilt;
    }

    @Test public void nothingKeptIsNothingAnswered() {
        answers.keep(null);
        answers.keep(Arrays.asList("NO_SUCH_MESSAGE"));
        assertTrue(answers.answered(null).isEmpty());
        assertFalse("nothing to forget", answers.stopped(false, false, false));
    }
}
