package tv.mooncast.receiver.card;

import static org.junit.Assert.*;

import java.util.ArrayDeque;
import java.util.Queue;
import org.junit.Test;

/** A bigger bubble never clips its newly painted last line inside the previous glass. */
public final class BubbleContentChangeTest {
    @Test public void pausedAndLengthlessRowsArePaintedOnlyBetweenCommittedTransparentFrames() {
        for (String next : new String[] {"paused", "lengthless", "long title"}) {
            Rig rig = new Rig();
            rig.change.accept(() -> rig.paint(next));
            assertEquals("unknown", rig.words);
            rig.fade.run();
            assertEquals("unknown", rig.words);
            rig.commit();
            assertEquals(next, rig.words);
            assertEquals(0, rig.entries);
            rig.sized.run();
            assertEquals(0, rig.entries);
            rig.commit();
            assertEquals(1, rig.entries);
        }
    }

    @Test public void onlyTheLatestRowsEnterIfTheTrackChangesDuringTheResize() {
        Rig rig = new Rig();
        rig.change.accept(() -> fail("superseded before departure"));
        rig.change.accept(() -> rig.paint("paused"));
        assertEquals(1, rig.departures);
        rig.fade.run();
        rig.commit();
        rig.change.accept(() -> rig.paint("new title"));
        rig.sized.run();
        rig.commit();
        assertEquals(0, rig.entries);
        assertEquals("new title", rig.words);
        rig.sized.run();
        rig.commit();
        assertEquals(1, rig.entries);
    }

    @Test public void closingCannotRestartTheRetiredWindowsResizeOrEntry() {
        Rig rig = new Rig();
        rig.change.accept(() -> fail("removed bubble repainted"));
        rig.fade.run();
        rig.change.close();
        rig.commit();
        assertEquals(0, rig.resizes);
        assertEquals(0, rig.entries);
        rig.change.accept(() -> fail("closed bubble accepted new rows"));
        assertEquals(1, rig.departures);
    }

    @Test public void disabledAnimationsStillNeverExposeAClippedRow() {
        Rig rig = new Rig();
        rig.animate = false;
        rig.change.accept(() -> rig.paint("paused"));
        rig.commit();
        rig.sized.run();
        rig.commit();
        assertEquals("paused", rig.words);
        assertEquals(1, rig.alpha, 0);
    }

    @Test public void aThumbnailPaintsImmediatelyAndIgnoresThePreviousFrameCallback() {
        Rig rig = new Rig();
        rig.change.accept(() -> rig.words = "track change");
        rig.fade.run();
        rig.change.fixed(true);
        assertEquals("track change", rig.words);
        assertEquals(1, rig.alpha, 0);
        rig.change.accept(() -> rig.words = "pause");
        assertEquals("pause", rig.words);
        rig.change.fixed(false);
        rig.change.accept(() -> rig.paint("bubble"));
        rig.commit();
        assertEquals(0, rig.resizes);
        rig.fade.run();
        rig.commit();
        assertEquals("bubble", rig.words);
    }

    private static final class Rig implements BubbleContentChange.Surface {
        final BubbleContentChange change = new BubbleContentChange(this);
        final Queue<Runnable> draws = new ArrayDeque<>();
        String words = "unknown";
        float alpha = 1, submittedAlpha = 1;
        boolean animate = true;
        int entries, departures, resizes;
        Runnable fade, sized;
        @Override public void fadeOut(Runnable done) {
            departures++;
            fade = () -> { alpha = 0; done.run(); };
            if (!animate) fade.run();
        }
        @Override public void afterDraw(Runnable done) { draws.add(done); }
        @Override public void resize(Runnable paint, Runnable done) {
            assertEquals(0, submittedAlpha, 0);
            resizes++;
            paint.run();
            sized = done;
        }
        @Override public void fadeIn() { entries++; if (!animate) alpha = 1; }
        @Override public void stop() {}
        @Override public void show() { alpha = 1; }
        void paint(String next) {
            assertEquals("new words cannot appear during the old measured frame", 0, alpha, 0);
            words = next;
        }
        void commit() { submittedAlpha = alpha; draws.remove().run(); }
    }
}
