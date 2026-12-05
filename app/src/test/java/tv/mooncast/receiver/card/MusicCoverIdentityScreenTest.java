package tv.mooncast.receiver.card;

import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.List;
import java.util.function.Function;
import org.junit.Test;

/** Opening, memory relief and in-flight joins retain the picture the spectator already saw. */
public final class MusicCoverIdentityScreenTest {
    @Test public void openingAndReturningOnAKnownCoverNeverOweATurn() throws Exception {
        Bitmap album = allocate(Bitmap.class);
        for (int opening = 0; opening < 2; opening++) {
            MusicSceneRig rig = rig();
            rig.track("Playing", album);
            rig.complete();
            for (long at : new long[] {16, 275, 550, 1099, 1500}) {
                rig.time(at);
                rig.frame();
                assertEquals("first shown picture seeds the screen", 0, angle(rig), 0);
                assertEquals("opening does not erase its shadow", 1, chrome(rig), 0);
            }
        }
    }

    @Test public void anEmptyOpeningStillTurnsTheLateCoverOnce() throws Exception {
        MusicSceneRig rig = rig();
        rig.track("Waiting", null);
        rig.time(560);
        rig.music.onArtwork(allocate(Bitmap.class));
        rig.refresh();
        rig.time(835);
        rig.frame();
        float before = angle(rig);
        assertTrue(before > 0 && before < 180);
        rig.complete();
        assertEquals("the blur does not restart the cover", before, angle(rig), 0);
        rig.time(1660);
        rig.frame();
        assertEquals(0, angle(rig), 0);
    }

    @Test public void identicalJpegAfterMemoryReliefKeepsTheShownIdentityAndDoesNotTurn()
            throws Exception {
        int[] decodes = {0};
        Class<?> cacheType = Class.forName("tv.mooncast.receiver.TrackArtwork");
        Constructor<?> constructor = cacheType.getDeclaredConstructor(Function.class);
        constructor.setAccessible(true);
        Object cache = constructor.newInstance((Function<byte[], Bitmap>) bytes -> {
            decodes[0]++;
            try { return allocate(Bitmap.class); }
            catch (Exception failure) { throw new AssertionError(failure); }
        });
        Method read = method(cacheType, "read", byte[].class);
        Method forget = method(cacheType, "forget");
        byte[] jpeg = {1, 2, 3, 4};
        Bitmap first = (Bitmap) read.invoke(cache, (Object) jpeg.clone());
        MusicSceneRig rig = rig();
        rig.track("Same", first);
        rig.complete();
        rig.time(1500);
        rig.frame();
        assertEquals(4L, forget.invoke(cache));
        rig.time(9000);
        rig.music.onArtwork(null);
        Bitmap repeated = (Bitmap) read.invoke(cache, (Object) jpeg.clone());
        assertSame(first, repeated);
        assertEquals(1, decodes[0]);
        rig.music.onArtwork(repeated);
        rig.host.clearArtwork();
        rig.refresh();
        rig.time(9275);
        rig.frame();
        assertEquals(0, angle(rig), 0);
        assertNull("same pixels need no second artwork dissolve",
                MusicSceneRig.value(rig.screen, "beforeArtwork"));
    }

    @Test public void aJoinedCoverDuringTheContentsArrivalKeepsItsExistingOpacity()
            throws Exception {
        MusicSceneRig rig = rig();
        Bitmap a = allocate(Bitmap.class), b = allocate(Bitmap.class), c = allocate(Bitmap.class);
        rig.track("First", a);
        rig.complete();
        rig.time(1600);
        rig.frame();
        rig.time(2000);
        rig.track("Second", b);
        rig.complete();
        rig.time(3100);
        rig.frame();
        rig.time(3600);
        rig.frame();
        float before = lastImageAlpha(rig);
        float angle = angle(rig);
        assertEquals(rig.transition.alpha(), before, .00001f);
        rig.music.onArtwork(c);
        rig.host.clearArtwork();
        rig.refresh();
        rig.complete();
        assertEquals("a join must not multiply 0.711 by itself", before,
                lastImageAlpha(rig), .00001f);
        assertEquals(angle, angle(rig), 0);
    }

    @Test public void hidingOrCoveringAMovingTurnKeepsItsPreparedLens() throws Exception {
        MusicSceneRig rig = rig();
        rig.track("Waiting", null);
        rig.time(560);
        rig.music.onArtwork(allocate(Bitmap.class));
        rig.refresh();
        rig.time(835);
        rig.frame();
        float before = angle(rig);
        assertTrue(before > 0);
        Class<?> pen = rig.runtime.loadClass("tv.mooncast.receiver.card.AndroidMusicPen");
        int clears = pen.getField("clearedCovers").getInt(null);
        rig.visible(false);
        rig.time(9000);
        rig.refresh();
        assertEquals("hidden frames keep the suspended lens", clears,
                pen.getField("clearedCovers").getInt(null));
        rig.visible(true);
        assertEquals(before, angle(rig), .0001f);
        assertEquals(clears, pen.getField("clearedCovers").getInt(null));
        rig.type.getMethod("coveredByOpaqueCard", boolean.class).invoke(rig.screen, true);
        rig.time(9100);
        rig.refresh();
        assertEquals("an opaque app card keeps the running lens", clears,
                pen.getField("clearedCovers").getInt(null));
        rig.type.getMethod("coveredByOpaqueCard", boolean.class).invoke(rig.screen, false);
        assertTrue(angle(rig) > before);
        assertEquals(clears, pen.getField("clearedCovers").getInt(null));
        rig.invoke("onDetachedFromWindow");
        assertTrue("detachment releases the retained lens",
                pen.getField("clearedCovers").getInt(null) > clears);
    }

    private static MusicSceneRig rig() throws Exception {
        MusicSceneRig rig = new MusicSceneRig();
        rig.host.now = () -> rig.nowMs * 1_000_000L;
        return rig;
    }
    private static Method method(Class<?> type, String name, Class<?>... args) throws Exception {
        Method method = type.getDeclaredMethod(name, args);
        method.setAccessible(true);
        return method;
    }
    private static List<?> values(MusicSceneRig rig, String name) throws Exception {
        return (List<?>) rig.runtime.loadClass("tv.mooncast.receiver.card.AndroidMusicPen")
                .getField(name).get(null);
    }
    private static float angle(MusicSceneRig rig) throws Exception {
        List<?> angles = values(rig, "turnAngles");
        angles.clear();
        method(rig.type, "onDraw", Canvas.class).invoke(rig.screen, new Object[] {null});
        return angles.isEmpty() ? 0 : (float) angles.get(angles.size() - 1);
    }
    private static float chrome(MusicSceneRig rig) throws Exception {
        Object turn = MusicSceneRig.value(rig.screen, "coverTurn");
        return (float) method(turn.getClass(), "chrome", long.class, boolean.class)
                .invoke(turn, rig.nowMs, true);
    }
    private static float lastImageAlpha(MusicSceneRig rig) throws Exception {
        List<?> alphas = values(rig, "imageAlphas");
        alphas.clear();
        angle(rig);
        assertFalse(alphas.isEmpty());
        return (float) alphas.get(alphas.size() - 1);
    }
}
