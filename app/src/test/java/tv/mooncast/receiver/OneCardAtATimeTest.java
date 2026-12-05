package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.media.FailureCause;

/**
 * One card of the app at a time, with the boards of the pairing code and of a failure wired
 * to it as the service wires them: what the card of the music is told, and the words of a
 * failure that a code ends. The timer of the failure is driven by hand.
 */
public final class OneCardAtATimeTest {
    /** What the card of the music was told, in order: another card up, or none. */
    private final List<Boolean> music = new ArrayList<>();
    /** What the card of a sound handed over by its address was told, the same way. */
    private final List<Boolean> sound = new ArrayList<>();
    private final List<Runnable> timers = new ArrayList<>();
    private OneCardAtATime cards;
    private final PairingCodeBoard codes = new PairingCodeBoard(code -> { },
            shows -> cards.onCode(shows));
    private final FailureBoard failures = new FailureBoard(new FailureBoard.Host() {
        @Override public void openCard() {}

        @Override public void onSays(boolean says) { cards.onFailure(says); }

        @Override public void after(long delayMs, Runnable task) { timers.add(task); }

        @Override public void cancel(Runnable task) { timers.remove(task); }
    });

    {
        cards = new OneCardAtATime(failures::over, music::add, sound::add);
    }

    private static final class Card implements FailureBoard.Screen {
        boolean over;

        @Override public void onFailure(FailureCause cause) {}

        @Override public void onFailureOver() { over = true; }
    }

    private static final class CodeCard implements PairingCodeBoard.Screen {
        @Override public void onCode(String code) {}

        @Override public void onCodeGone() {}
    }

    /** A code, then Back on its card. */
    @Test public void theMusicGoesUnderTheCardOfACodeAndComesBackAfterIt() {
        codes.show("4071");
        CodeCard card = new CodeCard();
        codes.attach(card);
        assertEquals(List.of(true), music);

        codes.detach(card);

        assertEquals(List.of(true, false), music);
    }

    /**
     * The card of a sound handed over by its address hears what the card of the music
     * hears: it lay over the veil and the sentence of a code.
     */
    @Test public void theCardOfASoundGoesUnderTheOtherCardsAsWell() {
        codes.show("4071");
        failures.say(FailureCause.NOT_FOUND);
        codes.hide();
        failures.over();

        assertEquals(List.of(true, false), sound);
        assertEquals(music, sound);
    }

    /** Scenario 1: a failure, then its eight seconds. */
    @Test public void theMusicGoesUnderTheCardOfAFailureForItsEightSeconds() {
        failures.say(FailureCause.NOT_FOUND);
        Card card = new Card();
        failures.attach(card);
        assertEquals(List.of(true), music);

        timers.get(0).run();

        assertFalse(failures.says());
        assertEquals(List.of(true), music);
        failures.detach(card);
        assertEquals(List.of(true, false), music);
    }

    /**
     * A code asked for while a failure is said: the card of the code came over the card of
     * the failure, which was read under its veil until its eight seconds were over (merge of
     * the cards, C17, r7a, 18 November 2026). The code ends those words, and the music hears
     * of one card up all along.
     */
    @Test public void aCodeEndsTheWordsOfAFailure() {
        failures.say(FailureCause.NOT_FOUND);
        Card failure = new Card();
        failures.attach(failure);

        codes.show("4071");

        assertTrue(failure.over);
        assertFalse(failures.says());
        assertTrue(codes.showsCode());
        assertEquals("one card up, still", List.of(true), music);
        codes.hide();
        assertEquals("the replaced failure is still leaving", List.of(true), music);
        failures.detach(failure);
        assertEquals(List.of(true, false), music);
    }

    /** Two cards up one after the other: the music waits for the last to go. */
    @Test public void theMusicWaitsForTheLastCardToGo() {
        codes.show("4071");
        failures.say(FailureCause.UNREACHABLE);

        assertTrue(failures.says());
        codes.hide();
        assertEquals("the failure is still up", List.of(true), music);
        failures.over();
        assertEquals(List.of(true, false), music);
    }

    /**
     * The host the service gives the board of a failure passes its words on to the one card
     * at a time. Left out, the card of the music lay over the card of the failure again, and
     * every other test here stayed green.
     */
    @Test public void theHostOfTheServicePassesTheWordsOfAFailureOn() {
        FailureCards host = new FailureCards(null, null, null, cards);

        host.onSays(true);
        assertEquals(List.of(true), music);
        host.onSays(false);

        assertEquals(List.of(true, false), music);
    }

    /**
     * The cards of the service are wired to the one card at a time as this test does: the
     * codes told to it, the music, the sound and the volume told by it, a code that ends the
     * words of a failure, and the host of the failures that tells it. Each of these left out
     * put two cards on screen again with all the tests green. The end of the failure goes through the cards: the board is made
     * after the one card at a time, and a reference to its method would have been taken
     * while it was still null.
     */
    @Test public void theCardsOfTheServiceAreWiredAsThisTestDoes() throws Exception {
        String cards = new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/SessionCards.java").toPath()),
                StandardCharsets.UTF_8).replaceAll("\\s+", " ");
        assertTrue(cards.contains("cards = new OneCardAtATime(this::endFailure,"
                + " music::onOtherCard, media::onOtherCard, volumes::onOtherCard);"));
        assertTrue(cards.contains("void endFailure() { underCard.endFailure(); }"));
        assertTrue(cards.contains("codes = new PairingCodeBoard(dismissal, cards::onCode);"));
        assertTrue(cards.contains(
                "failures = new FailureBoard(new FailureCards(context, main, log, cards));"));
    }
}
