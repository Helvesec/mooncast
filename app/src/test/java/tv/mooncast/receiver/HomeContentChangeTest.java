package tv.mooncast.receiver;

import static org.junit.Assert.*;

import java.util.ArrayDeque;
import java.util.Queue;
import org.junit.Test;

/** A window resize cannot crop pixels belonging to its previous content. */
public final class HomeContentChangeTest {
    @Test public void shrinkingWaitsForTransparentPixelsAndThenForTheNewLayout() {
        Rig rig = new Rig();
        rig.swap.replace(() -> rig.change("ready", 300), true);
        assertEquals("joining", rig.text);
        rig.fadeToZero();
        assertEquals("joining", rig.text);
        assertEquals(360, rig.height);
        assertEquals(1, rig.committedAlpha, 0);
        rig.commit();
        assertEquals("ready", rig.text);
        assertEquals(300, rig.height);
        assertEquals(0, rig.alpha, 0);
        assertEquals(0, rig.entries);
        rig.commit();
        assertEquals(1, rig.entries);
        assertEquals("ready", rig.committedText);
    }

    @Test public void readyToStreamingAlsoFadesEvenWhenTheHeightIsUnchanged() {
        Rig rig = new Rig();
        rig.text = "ready";
        rig.swap.replace(() -> rig.change("streaming", 360), true);
        rig.fadeToZero();
        assertEquals("ready", rig.text);
        rig.commit();
        assertEquals("streaming", rig.text);
        assertEquals(0, rig.entries);
        rig.commit();
        assertEquals(1, rig.entries);
    }

    @Test public void aNewMessageDuringEitherCommitUsesOnlyTheLatestLayout() {
        Rig rig = new Rig();
        rig.swap.replace(() -> fail("superseded while leaving"), true);
        rig.swap.replace(() -> rig.change("ready", 300), true);
        assertEquals(1, rig.departures);
        rig.fadeToZero();
        rig.commit();
        rig.swap.replace(() -> rig.change("streaming", 310), true);
        rig.commit();
        assertEquals(0, rig.entries);
        assertEquals("streaming", rig.text);
        rig.commit();
        assertEquals(1, rig.entries);
        assertEquals("streaming", rig.committedText);
    }

    @Test public void aNewCardCancelsTheOldWordsBeforeItsWindowEnters() {
        Rig rig = new Rig();
        rig.swap.replace(() -> rig.text = "receiver", true);
        Runnable oldDeparture = rig.outgoing;
        rig.swap.replace(() -> rig.text = "permission", false);
        assertEquals("permission", rig.text);
        assertEquals(1, rig.alpha, 0);
        assertEquals(0, rig.entries);
        oldDeparture.run();
        assertTrue(rig.commits.isEmpty());
        rig.swap.replace(() -> rig.text = "remote", false);
        assertEquals("remote", rig.text);
        assertEquals(1, rig.departures);
    }

    @Test public void hidingAppliesThePendingStateAndInvalidatesOldCallbacks() {
        Rig rig = new Rig();
        rig.swap.replace(() -> rig.change("ready", 300), true);
        rig.fadeToZero();
        rig.shown = false;
        rig.swap.finish();
        assertEquals("ready", rig.text);
        assertEquals(1, rig.alpha, 0);
        rig.commit();
        assertEquals(0, rig.entries);
        rig.swap.replace(() -> rig.change("streaming", 310), true);
        assertEquals("streaming", rig.text);
        assertEquals(1, rig.departures);
    }

    @Test public void closingNeverMutatesTheLeavingCardOrRunsAnOldCallback() {
        Rig rig = new Rig();
        rig.swap.replace(() -> fail("closed card was changed"), true);
        rig.fadeToZero();
        rig.swap.close();
        rig.commit();
        assertEquals("joining", rig.text);
        assertEquals(0, rig.entries);
    }

    @Test public void noAnimationsStillCommitsSafeFramesWithoutAVisibleTween() {
        Rig rig = new Rig();
        rig.animate = false;
        rig.swap.replace(() -> rig.change("ready", 300), true);
        assertEquals(0, rig.alpha, 0);
        assertEquals("joining", rig.text);
        rig.commit();
        assertEquals(0, rig.alpha, 0);
        rig.commit();
        assertEquals(1, rig.alpha, 0);
        assertEquals("ready", rig.text);
    }

    @Test public void aCodeKeepsTheOutgoingWordsAndReturnsOnlyTheLatestState() {
        Rig rig = new Rig();
        rig.swap.replace(() -> rig.text = "intermediate", true);
        Runnable stale = rig.outgoing;
        rig.swap.cover();
        rig.swap.replace(() -> rig.text = "streaming", true);
        rig.swap.replace(() -> rig.text = "ready", false);
        assertEquals("joining", rig.text);
        stale.run();
        assertTrue(rig.commits.isEmpty());
        rig.shown = false;
        rig.swap.uncover();
        assertEquals("ready", rig.text);
        assertEquals(1, rig.alpha, 0);
        assertEquals(0, rig.entries);
        rig.shown = true;
        rig.swap.replace(() -> rig.text = "streaming", true);
        assertEquals(2, rig.departures);
    }

    private static final class Rig implements HomeContentChange.Surface {
        final HomeContentChange swap = new HomeContentChange(this);
        final Queue<Runnable> commits = new ArrayDeque<>();
        boolean shown = true, animate = true;
        float alpha = 1, committedAlpha = 1;
        String text = "joining", committedText = text;
        int height = 360, entries, departures;
        Runnable outgoing;
        @Override public boolean shown() { return shown; }
        @Override public void stop() { outgoing = null; }
        @Override public void alpha(float value) { alpha = value; }
        @Override public void fadeOut(Runnable done) {
            ++departures;
            outgoing = done;
            if (!animate) fadeToZero();
        }
        @Override public void fadeIn() { ++entries; if (!animate) alpha = 1; }
        @Override public void resize(Runnable change, Runnable done) { change.run(); done.run(); }
        @Override public void afterDraw(Runnable done) { commits.add(done); }
        void fadeToZero() { alpha = 0; Runnable done = outgoing; outgoing = null; done.run(); }
        void commit() {
            committedAlpha = alpha;
            committedText = text;
            commits.remove().run();
        }
        void change(String text, int height) {
            if (shown) assertEquals("resize cannot crop the last committed words",
                    0, committedAlpha, 0);
            this.text = text;
            this.height = height;
        }
    }
}
