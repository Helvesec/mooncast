package tv.mooncast.receiver.card;

import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.BooleanSupplier;
import org.junit.Test;
import tv.mooncast.receiver.music.NowPlaying;

/** Android's outgoing task image and the first live frame share the same command layout. */
public final class MusicSnapshotReturnTest {
    @Test public void aReturnFromVideoStartsAtTheSnapshotBeforeRecallingTheCommands()
            throws Exception {
        for (boolean animate : new boolean[] {true, false}) {
            MusicSceneRig f = rig();
            f.animations(animate);
            f.time(13000); f.frame();
            float[] snapshot = state(f);
            assertArrayEquals(new float[] {0, 1}, snapshot, 0);
            f.visible(false);
            f.time(24000); f.visible(true);
            if (animate) {
                assertArrayEquals(snapshot, state(f), 0);
                f.time(24200); f.frame(); // Layout/binding can precede the first real draw.
                assertArrayEquals(snapshot, state(f), 0);
            } else assertArrayEquals(new float[] {1, 0}, state(f), 0);
            long returned = f.nowMs;
            draw(f);
            assertRecall(f, returned, animate);
        }
    }

    @Test public void hiddenUpdatesDoNotReplaceTheSnapshotTakenDuringAMovement() throws Exception {
        for (long hidden : new long[] {2000, 10550, 11650}) {
            MusicSceneRig f = rig();
            f.time(hidden); f.frame();
            float[] snapshot = state(f);
            f.visible(false);
            f.time(hidden + 4000); f.refresh();
            f.time(hidden + 13000); f.refresh();
            assertArrayEquals(snapshot, state(f), 0);
            f.visible(true);
            assertArrayEquals(snapshot, state(f), 0);
            draw(f);
            assertRecall(f, f.nowMs, true);
        }
    }

    @Test public void recreatedCommandsWaitForTheirFirstDrawAtTheRetainedPosition()
            throws Exception {
        for (boolean animate : new boolean[] {true, false}) {
            MusicSceneRig old = rig();
            old.time(13000); old.frame();
            float[] snapshot = state(old);
            MusicSceneRig replacement = rig();
            replacement.animations(animate);
            replacement.time(15000);
            replacement.type.getMethod("restoreCommands", float[].class)
                    .invoke(replacement.screen, (Object) snapshot);
            replacement.time(16000); replacement.refresh(); replacement.frame();
            assertArrayEquals(animate ? snapshot : new float[] {1, 0}, state(replacement), 0);
            draw(replacement);
            assertRecall(replacement, 16000, animate);
        }
    }

    @Test public void theActivityTransfersOnlyCommandScalarsBeforeFollowingTheService()
            throws Exception {
        String source = new String(Files.readAllBytes(Path.of(
                "src/main/java/tv/mooncast/receiver/MusicActivity.java")),
                java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(source.contains("state.putFloatArray(\"music.commands\", card.commandsState())"));
        int restore = source.indexOf(
                "card.restoreCommands(savedState.getFloatArray(\"music.commands\"))");
        assertTrue(restore > source.indexOf("card.scene("));
        assertTrue(restore < source.indexOf("bound = bindService("));
    }

    @Test public void anEmptyRecreatedViewDoesNotConsumeTheFirstContentFrame() throws Exception {
        MusicSceneRig f = rig();
        Object picture = f.transition.shown();
        f.transition.clear();
        f.time(10000);
        f.type.getMethod("restoreCommands", float[].class)
                .invoke(f.screen, (Object) new float[] {0, 1});
        draw(f);
        f.time(12000);
        assertArrayEquals(new float[] {0, 1}, state(f), 0);
        f.transition.update(new tv.mooncast.receiver.airplay.TrackInfo("Track", "Artist", "Album"),
                picture, f.nowMs, true);
        draw(f); // The content exists, but is still fully transparent.
        f.time(12016); f.frame();
        assertArrayEquals(new float[] {0, 1}, state(f), 0);
        draw(f);
        assertRecall(f, 12016, true);
    }

    private static void assertRecall(MusicSceneRig f, long began, boolean animate) throws Exception {
        float[] previous = state(f);
        for (long elapsed = 16; elapsed <= 800; elapsed += 16) {
            f.time(began + elapsed); f.frame();
            float[] next = state(f);
            assertTrue("the group only approaches its command position", next[1] <= previous[1]);
            assertTrue("commands only brighten", next[0] >= previous[0]);
            if (next[1] > .001f) assertEquals("the panel waits for the words", 0, next[0], 0);
            if (animate) {
                assertTrue("no command opacity jump", next[0] - previous[0] < .13f);
                assertTrue("no group position jump", previous[1] - next[1] < .13f);
            }
            previous = next;
        }
        assertArrayEquals(new float[] {1, 0}, state(f), 0);
        f.time(began + 9999); f.frame();
        assertArrayEquals(new float[] {1, 0}, state(f), 0);
        f.time(began + 10000); f.frame();
        assertEquals(animate ? 1 : 0, state(f)[0], 0);
        f.time(began + 12200); f.frame();
        assertArrayEquals(new float[] {0, 1}, state(f), 0);
    }

    private static MusicSceneRig rig() throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        f.type.getMethod("follow", NowPlaying.class, BooleanSupplier.class, String.class)
                .invoke(f.screen, f.music, (BooleanSupplier) () -> false, "TV");
        f.track("Track", allocate(Bitmap.class)); f.complete();
        f.time(1100); f.frame();
        return f;
    }

    private static float[] state(MusicSceneRig f) throws Exception {
        return (float[]) f.type.getMethod("commandsState").invoke(f.screen);
    }

    private static void draw(MusicSceneRig f) throws Exception {
        var draw = f.type.getDeclaredMethod("onDraw", Canvas.class);
        draw.setAccessible(true);
        draw.invoke(f.screen, new Object[] {null});
    }
}
