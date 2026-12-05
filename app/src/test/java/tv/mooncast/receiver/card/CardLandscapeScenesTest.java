package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;
import org.junit.Test;

/** Overlapping card activities use the same two images and the same rotation clock. */
public class CardLandscapeScenesTest {
    @Test public void overlappingScenesShareTheirDecodeFadeAndTimer() {
        Fixture f = new Fixture();
        Object home = new Object();
        Object code = new Object();
        int[] redraws = new int[2];
        f.scenes.show(home, true, 1920, 1080, () -> redraws[0]++);
        f.scenes.show(code, true, 1920, 1080, () -> redraws[1]++);
        assertEquals(1, f.requests);
        f.complete();
        assertEquals(1, f.live.size());
        Object lake = f.scenes.sequence.current();
        assertTrue(redraws[0] > 0);
        assertTrue(redraws[1] > 0);
        assertEquals(33, f.delay);
        f.at(1_100);
        assertEquals(28_900, f.delay);
        f.at(30_000);
        assertEquals(2, f.requests);
        f.complete();
        assertEquals(2, f.live.size());
        assertSame(lake, f.scenes.sequence.departing());
        f.scenes.show(home, false, 1920, 1080, () -> {});
        assertEquals(2, f.live.size());
        assertEquals(33, f.delay);
        f.at(31_100);
        assertEquals(1, f.live.size());
        f.scenes.detach(home);
        f.scenes.detach(code);
        assertTrue(f.live.isEmpty());
        assertNull(f.turn);
    }

    @Test public void aRecreatedActivityCannotDecodeWhileTheOldActivitysReplyIsOutstanding() {
        Fixture f = new Fixture();
        Object first = new Object();
        Object second = new Object();
        f.scenes.show(first, true, 1920, 1080, () -> {});
        f.scenes.detach(first);
        f.scenes.show(second, true, 1920, 1080, () -> {});
        assertEquals(1, f.requests);
        f.complete();
        assertTrue(f.live.isEmpty());
        assertEquals(2, f.requests);
        f.complete();
        assertEquals(1, f.live.size());
    }

    @Test public void aSmallerSceneUsesTheExistingPhotographWithoutAnotherAllocation() {
        Fixture f = new Fixture();
        f.scenes.show(new Object(), true, 1920, 1080, () -> {});
        f.complete();
        f.scenes.show(new Object(), true, 1280, 720, () -> {});
        assertEquals(1, f.requests);
        assertEquals(1, f.live.size());
    }

    @Test public void aHiddenSceneKeepsItsPhotoCreditAndRemainingIntervalUntilItReturns() {
        Fixture f = new Fixture();
        Object owner = new Object();
        f.scenes.show(owner, true, 1920, 1080, () -> {});
        f.complete();
        Object lake = f.scenes.sequence.current();
        String credit = f.scenes.sequence.credit();
        f.now = 12_000;
        f.scenes.show(owner, false, 1920, 1080, () -> {});
        assertNull(f.turn);
        f.now = 120_000;
        f.scenes.sequence.advance();
        assertSame(lake, f.scenes.sequence.current());
        assertEquals(credit, f.scenes.sequence.credit());
        assertEquals(1, f.requests);
        f.scenes.show(owner, true, 1920, 1080, () -> {});
        assertSame(lake, f.scenes.sequence.current());
        assertEquals(18_000, f.delay);
        f.at(138_000);
        assertEquals(2, f.requests);
    }

    @Test public void hidingDuringAFadePausesBothImagesAndResumesWithoutAJump() {
        Fixture f = new Fixture();
        Object owner = new Object();
        f.scenes.show(owner, true, 1920, 1080, () -> {});
        f.complete();
        f.at(30_000);
        f.complete();
        f.now = 30_400;
        float reveal = f.scenes.sequence.reveal();
        String credit = f.scenes.sequence.credit();
        f.scenes.show(owner, false, 1920, 1080, () -> {});
        f.now = 90_000;
        f.scenes.sequence.advance();
        assertEquals(2, f.live.size());
        assertEquals(reveal, f.scenes.sequence.reveal(), 0);
        assertEquals(credit, f.scenes.sequence.credit());
        assertNull(f.turn);
        f.scenes.show(owner, true, 1920, 1080, () -> {});
        assertEquals(reveal, f.scenes.sequence.reveal(), 0);
        assertEquals(2, f.requests);
        f.at(90_699);
        assertEquals(2, f.live.size());
        f.at(90_700);
        assertEquals(1, f.live.size());
    }

    @Test public void theLastHiddenAttachmentOwnsTheImagesUntilItDetaches() {
        Fixture f = new Fixture();
        Object first = new Object();
        Object second = new Object();
        f.scenes.show(first, true, 1920, 1080, () -> {});
        f.scenes.show(second, true, 1920, 1080, () -> {});
        f.complete();
        f.at(30_000);
        f.complete();
        f.scenes.show(second, false, 1920, 1080, () -> {});
        f.scenes.detach(first);
        assertEquals(2, f.live.size());
        assertNull(f.turn);
        f.scenes.detach(second);
        assertTrue(f.live.isEmpty());
        assertEquals("", f.scenes.sequence.credit());
        assertNull(f.scenes.sequence.current());
        assertNull(f.scenes.sequence.departing());
    }

    @Test public void aHiddenThenDetachedSceneReleasesItsLateReplyWithoutStartingAnotherDecode() {
        Fixture f = new Fixture();
        Object owner = new Object();
        f.scenes.show(owner, true, 1920, 1080, () -> {});
        f.complete();
        f.at(30_000);
        f.scenes.show(owner, false, 1920, 1080, () -> {});
        assertEquals(1, f.live.size());
        f.scenes.detach(owner);
        assertTrue(f.live.isEmpty());
        f.complete();
        assertTrue(f.live.isEmpty());
        assertEquals(2, f.requests);
        assertNull(f.pending);
        assertNull(f.turn);
    }

    @Test public void aLateReplyWhileHiddenLeavesThePreviousPhotoAndRetriesOnlyAfterReturn() {
        Fixture f = new Fixture();
        Object owner = new Object();
        f.scenes.show(owner, true, 1920, 1080, () -> {});
        f.complete();
        Object lake = f.scenes.sequence.current();
        f.at(30_000);
        f.scenes.show(owner, false, 1920, 1080, () -> {});
        f.now = 60_000;
        f.complete();
        assertSame(lake, f.scenes.sequence.current());
        assertEquals(1, f.live.size());
        assertEquals(2, f.requests);
        assertNull(f.pending);
        assertNull(f.turn);
        f.scenes.show(owner, true, 1920, 1080, () -> {});
        assertEquals(3, f.requests);
        f.complete();
        assertEquals(2, f.live.size());
    }

    private static final class Fixture implements CardLandscapeScenes.Scheduler {
        long now;
        long delay;
        int requests;
        Runnable turn;
        Consumer<Object> pending;
        final Set<Object> live = new HashSet<>();
        final CardLandscapeScenes<Object> scenes = new CardLandscapeScenes<>(
                (photo, width, height, completed) -> {
                    assertNull(pending);
                    assertTrue(live.size() < 2);
                    requests++;
                    pending = completed;
                }, image -> assertTrue(live.remove(image)), () -> now, this);

        @Override public void cancel(Runnable work) {
            if (turn == work) turn = null;
        }
        @Override public void after(Runnable work, long millis) {
            assertNull("one timer for every visible scene", turn);
            turn = work;
            delay = millis;
        }
        void complete() {
            Consumer<Object> reply = pending;
            pending = null;
            Object image = new Object();
            live.add(image);
            assertTrue(live.size() <= 2);
            reply.accept(image);
        }
        void at(long time) {
            now = time;
            Runnable work = turn;
            turn = null;
            work.run();
        }
    }
}
