package tv.mooncast.receiver.card;

import static org.junit.Assert.*;

import java.util.ArrayDeque;
import java.util.Queue;
import org.junit.Test;

/** The actual window height follows a curve while its new, transparent content is measured. */
public final class CardSizeChangeTest {
    @Test public void shrinkingAndGrowingPinTheOldGlassBeforeChangingItsWords() {
        for (int next : new int[] {300, 480}) {
            Rig rig = new Rig();
            rig.change.replace(() -> {
                assertEquals(360, rig.pinned);
                rig.natural = next;
            }, () -> rig.entries++);
            assertEquals(360, rig.pinned);
            assertEquals(next, rig.to);
            rig.frame.size(rig.pinnedWidth, CardSizeChange.sizeAt(360, next, .5f));
            assertTrue(rig.pinned > Math.min(360, next));
            assertTrue(rig.pinned < Math.max(360, next));
            rig.frame.size(rig.pinnedWidth, next);
            rig.done.run();
            assertEquals(0, rig.entries);
            assertEquals(next, rig.pinned);
            rig.commits.remove().run();
            assertEquals(-1, rig.pinned);
            assertEquals(1, rig.entries);
        }
    }

    @Test public void theGlassAndItsCenteredEdgesHaveNoSingleFrameResize() {
        for (double cadence : new double[] {16, 16.67, 20}) {
            for (int next : new int[] {300, 720}) {
                int before = 360;
                for (double elapsed = cadence; elapsed < CardSizeChange.MILLIS;
                        elapsed += cadence) {
                    int height = CardSizeChange.sizeAt(360, next,
                            (float) (elapsed / CardSizeChange.MILLIS));
                    assertTrue(Math.abs(height - before) <= Math.abs(next - 360) * .14 + 1);
                    int top = (1080 - height) / 2;
                    assertEquals(1080, top * 2 + height, 1);
                    before = height;
                }
                assertEquals(next, CardSizeChange.sizeAt(360, next, 1));
            }
        }
    }

    @Test public void networkCardsEaseBothDimensionsWhileTheirWordsAreTransparent() {
        for (int targetWidth : new int[] {768, 902}) {
            Rig rig = new Rig();
            rig.naturalWidth = targetWidth == 768 ? 902 : 768;
            int oldWidth = rig.naturalWidth;
            rig.change.replace(() -> {
                assertEquals(oldWidth, rig.pinnedWidth);
                assertEquals(360, rig.pinned);
                rig.naturalWidth = targetWidth;
                rig.natural = 720;
            }, () -> rig.entries++);
            assertEquals(oldWidth, rig.pinnedWidth);
            assertEquals(targetWidth, rig.toWidth);
            for (double cadence : new double[] {16, 1000.0 / 60, 20}) {
                int previous = oldWidth;
                for (double ms = cadence; ms < 250; ms += cadence) {
                    float fraction = (float) (ms / 250);
                    int width = CardSizeChange.sizeAt(oldWidth, targetWidth, fraction);
                    rig.frame.size(width, CardSizeChange.sizeAt(360, 720, fraction));
                    assertTrue(Math.abs(rig.pinnedWidth - previous) <= 20);
                    assertEquals(0, rig.entries);
                    previous = width;
                }
            }
            rig.frame.size(targetWidth, 720);
            rig.done.run();
            assertEquals(targetWidth, rig.pinnedWidth);
            rig.commits.remove().run();
            assertEquals(1, rig.entries);
        }
    }

    @Test public void replacingAResizeStartsAtItsCurrentHeightAndRetiresItsCallbacks() {
        Rig rig = new Rig();
        rig.change.replace(() -> rig.natural = 300, () -> fail("retired entry"));
        CardSizeChange.Frame oldFrame = rig.frame;
        Runnable oldDone = rig.done;
        rig.frame.size(rig.pinnedWidth, 330);
        rig.change.replace(() -> rig.natural = 450, () -> rig.entries++);
        assertEquals(330, rig.from);
        oldFrame.size(384, 300);
        oldDone.run();
        rig.commits.remove().run();
        assertEquals(330, rig.pinned);
        assertEquals(0, rig.entries);
        rig.frame.size(rig.pinnedWidth, 450);
        rig.done.run();
        rig.commits.remove().run();
        assertEquals(1, rig.entries);
    }

    @Test public void aLeavingCardKeepsItsLastSizeAndAHiddenOneReleasesIt() {
        Rig rig = new Rig();
        rig.change.replace(() -> rig.natural = 300, () -> fail("closed entry"));
        Runnable oldDone = rig.done;
        rig.frame.size(rig.pinnedWidth, 330);
        rig.change.cancel(false);
        assertEquals(330, rig.pinned);
        oldDone.run();
        rig.commits.remove().run();
        assertEquals(330, rig.pinned);
        rig.change.cancel(true);
        assertEquals(-1, rig.pinned);
    }

    @Test public void initialLayoutHasNoOldHeightToAnimate() {
        Rig rig = new Rig();
        rig.natural = 0;
        rig.change.replace(() -> rig.natural = 300, () -> rig.entries++);
        assertNull(rig.frame);
        assertEquals(300, rig.height());
        assertEquals(1, rig.entries);
    }

    @Test public void androidOwnsTheDurationScaleAndTheHomeRoutesEveryStatusThroughTheResize()
            throws Exception {
        String motion = CardSource.body("CardSizeChange", "static final class AndroidMotion");
        assertTrue(motion.contains("animator.setDuration(from == to && fromWidth == toWidth ? 0 : MILLIS);"));
        assertTrue(motion.contains("sizeAt(from, to, (float) each.getAnimatedValue())"));
        String window = CardSource.body("CardWindow", "public void resizeContent(");
        assertTrue(window.contains("sizeChange.replace(change, ready);"));
        String home = new String(java.nio.file.Files.readAllBytes(new java.io.File(
                "src/main/java/tv/mooncast/receiver/HomeCardViews.java").toPath()),
                java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(home.contains("boolean contentChanged = last != null && !anew;"));
        assertTrue(home.contains("paint(next, lifetime), contentChanged"));
        assertTrue(home.contains("if (otherActions) focusTheLastButton();"));
    }

    private static final class Rig implements CardSizeChange.Surface, CardSizeChange.Motion {
        final CardSizeChange change = new CardSizeChange(this, this);
        final Queue<Runnable> commits = new ArrayDeque<>();
        int natural = 360, pinned = -1, from, to, entries;
        int naturalWidth = 384, pinnedWidth = -1, fromWidth, toWidth;
        CardSizeChange.Frame frame;
        Runnable done;
        @Override public int width() { return pinnedWidth < 0 ? naturalWidth : pinnedWidth; }
        @Override public int desiredWidth() { return naturalWidth; }
        @Override public int height() { return pinned < 0 ? natural : pinned; }
        @Override public void pin(int width, int height) { pinnedWidth = width; pinned = height; }
        @Override public int desiredHeight() { return natural; }
        @Override public void release() { pinned = pinnedWidth = -1; }
        @Override public void afterDraw(Runnable ready) { commits.add(ready); }
        @Override public void run(int fromWidth, int from, int toWidth, int to,
                CardSizeChange.Frame frame, Runnable done) {
            this.fromWidth = fromWidth; this.toWidth = toWidth;
            this.from = from; this.to = to; this.frame = frame; this.done = done;
        }
        @Override public void cancel() {}
    }
}
