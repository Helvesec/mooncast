package tv.mooncast.receiver.card;

import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;
import static tv.mooncast.receiver.AndroidBoundaries.field;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.KeyEvent;
import java.lang.reflect.Method;
import java.util.List;
import org.junit.Test;

public final class MusicContentRestTest {
    @Test public void theWholeGroupIsCentredAtEachFontAndTelevisionSize() {
        for (int width : new int[] {1920, 3840}) for (float font : new float[] {1, 1.7f, 2}) {
            int height = width * 9 / 16;
            var at = MusicScreenDrawing.layout(width, height, width / 960f * font);
            float drop = MusicScreenDrawing.contentOffset(at, 0);
            assertTrue(drop > 0);
            assertEquals(height / 2f, (at.cover().top() + at.album().bottom()) / 2 + drop, .001f);
            assertTrue(at.cover().top() + drop > height * .1f);
            assertTrue(at.album().bottom() + drop < height * .9f);
            assertEquals(0, MusicScreenDrawing.contentOffset(at, 1), 0);
        }
    }

    @Test public void realDrawingMovesOnlyTheGroupAndNeverPreparesItsBackgroundAgain()
            throws Exception {
        MusicSceneRig rig = new MusicSceneRig();
        var constructor = rig.runtime.loadClass(
                "tv.mooncast.receiver.card.MusicControlsVisibility").getDeclaredConstructor(long.class);
        constructor.setAccessible(true);
        field(rig.screen, "commands", constructor.newInstance(0L));
        Bitmap cover = allocate(Bitmap.class);
        rig.track("First", cover);
        rig.complete();
        rig.time(1100);
        rig.frame();
        var at = MusicScreenDrawing.layout(1920, 1080, 1);
        int requests = rig.artwork.getClass().getField("requests").getInt(rig.artwork);
        float titleTop = rig.artwork.getClass().getField("titleTop").getFloat(rig.artwork);
        assertPosition(rig, at, 0);
        rig.time(10550);
        rig.frame();
        assertPosition(rig, at, 0);
        rig.time(12200);
        rig.frame();
        assertPosition(rig, at, MusicScreenDrawing.contentOffset(at, 0));
        rig.refresh();
        assertEquals(requests, rig.artwork.getClass().getField("requests").getInt(rig.artwork));
        assertEquals(titleTop, rig.artwork.getClass().getField("titleTop").getFloat(rig.artwork), 0);
        rig.type.getMethod("remoteKey", int.class, int.class)
                .invoke(rig.screen, KeyEvent.KEYCODE_DPAD_UP, 0);
        rig.time(12600);
        rig.frame();
        assertPosition(rig, at, 0);
        assertEquals(requests, rig.artwork.getClass().getField("requests").getInt(rig.artwork));
    }

    @Test public void aDisabledAnimationMovesInstantlyAndATrackNeverStartsAnotherGlide()
            throws Exception {
        MusicControlsVisibility controls = new MusicControlsVisibility(0);
        var at = MusicScreenDrawing.layout(1920, 1080, 2);
        float first = MusicScreenDrawing.contentOffset(at, 1 - controls.rest(10000, false));
        float next = MusicScreenDrawing.contentOffset(at, 1 - controls.rest(14000, false));
        assertEquals(first, next, 0);
        controls.remote(14000, false);
        assertEquals(0, MusicScreenDrawing.contentOffset(at, 1 - controls.rest(14000, false)), 0);
        assertFalse(CardSource.body("MusicScreenView", "public void refresh(")
                .contains("commands.remote("));
    }

    private static void assertPosition(MusicSceneRig rig, MusicScreenDrawing.Layout at,
            float offset) throws Exception {
        Class<?> pen = rig.runtime.loadClass("tv.mooncast.receiver.card.AndroidMusicPen");
        for (String list : new String[] {"texts", "textAlphas", "textTops", "images", "imageTops"})
            ((List<?>) pen.getField(list).get(null)).clear();
        Method draw = rig.type.getDeclaredMethod("onDraw", Canvas.class);
        draw.setAccessible(true);
        draw.invoke(rig.screen, new Object[] {null});
        List<?> words = (List<?>) pen.getField("texts").get(null);
        List<?> tops = (List<?>) pen.getField("textTops").get(null);
        assertEquals(at.title().top() + offset, (float) tops.get(words.indexOf("First")), .001f);
        assertEquals("origin never moves", at.origin().top(),
                (float) tops.get(words.indexOf("word")), .001f);
        assertEquals(at.cover().top() + offset,
                (float) ((List<?>) pen.getField("imageTops").get(null)).get(0), .001f);
    }
}
