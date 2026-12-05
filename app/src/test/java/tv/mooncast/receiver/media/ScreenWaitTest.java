package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** How long what a sender handed over waits for a screen, and what the wait is counted from. */
public class ScreenWaitTest {
    private final HandRunThread thread = new HandRunThread();
    private int expired;
    private final ScreenWait wait = new ScreenWait(thread, 15_000, () -> expired++);

    @Test public void nothingExpiresThatNeverWaited() {
        thread.pass(60_000);
        assertEquals(0, expired);
    }

    @Test public void aWaitExpiresOnceAtItsLimit() {
        wait.begin();
        thread.pass(14_999);
        assertEquals(0, expired);
        thread.pass(1);
        assertEquals(1, expired);
        thread.pass(60_000);
        assertEquals(1, expired);
    }

    @Test public void whatFollowsSharesTheWaitOfTheFirst() {
        wait.begin();
        thread.pass(10_000);
        wait.begin();
        thread.pass(5_000);
        assertEquals("counted from the first", 1, expired);
        thread.pass(60_000);
        assertEquals("and the second started none of its own", 1, expired);
    }

    @Test public void aWaitThatEndedExpiresNoMore() {
        wait.begin();
        thread.pass(10_000);
        wait.end();
        thread.pass(60_000);
        assertEquals(0, expired);
    }

    @Test public void aWaitBegunAfterOneEndedOrExpiredIsGivenItsWholeTime() {
        wait.begin();
        thread.pass(10_000);
        wait.end();
        wait.begin();
        thread.pass(14_999);
        assertEquals(0, expired);
        thread.pass(1);
        assertEquals(1, expired);

        wait.begin();
        thread.pass(14_999);
        assertEquals(1, expired);
        thread.pass(1);
        assertEquals(2, expired);
    }
}
