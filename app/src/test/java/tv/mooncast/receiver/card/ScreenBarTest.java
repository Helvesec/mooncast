package tv.mooncast.receiver.card;

import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.field;

import android.graphics.Canvas;
import android.view.KeyEvent;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.card.MusicScreenDrawing.Box;
import tv.mooncast.receiver.card.MusicScreenDrawing.Controls;
import tv.mooncast.receiver.card.MusicScreenDrawing.Layout;

/**
 * The bar of the music screen is selected with Up and Down, and only its line takes the mark
 * of the focus, never the times under it.
 */
public final class ScreenBarTest {
    private static final int UP = KeyEvent.KEYCODE_DPAD_UP;
    private static final int DOWN = KeyEvent.KEYCODE_DPAD_DOWN;

    @Test public void upAndDownSelectTheBarAndLeaveItOnceEach() {
        ScreenBar bar = new ScreenBar();
        assertFalse(bar.key(DOWN, 0, false, true));
        assertTrue(bar.marked(true));
        assertFalse(bar.key(DOWN, 1, false, true));
        assertTrue("a held key moves once", bar.marked(true));
        bar.key(DOWN, 0, false, true);
        assertFalse("Down leaves the bar as it leaves a row", bar.marked(true));
        bar.key(UP, 0, false, true);
        assertTrue(bar.marked(true));
        bar.key(UP, 0, false, true);
        assertFalse(bar.marked(true));
    }

    @Test public void sidesOkAndMediaKeysKeepTheSelection() {
        ScreenBar bar = new ScreenBar();
        bar.key(DOWN, 0, false, true);
        for (int key : new int[] {KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE}) {
            assertFalse(bar.key(key, 0, false, true));
            assertTrue(bar.marked(true));
        }
    }

    @Test public void aHiddenPanelOrAPanelWithoutItsBarSelectsNothing() {
        ScreenBar bar = new ScreenBar();
        bar.key(DOWN, 0, false, true);
        assertTrue("a vertical key only brings the panel back", bar.key(UP, 0, true, true));
        assertFalse(bar.marked(true));
        assertFalse(bar.key(KeyEvent.KEYCODE_DPAD_RIGHT, 0, true, true));
        bar.key(DOWN, 0, false, false);
        assertFalse(bar.marked(true));
        bar.key(DOWN, 0, false, true);
        assertFalse("a bar gone takes its mark", bar.marked(false));
    }

    @Test public void theMarkGoesAroundTheLineAndItsKnobNeverTheTimesNorTheWords() {
        for (int[] size : new int[][] {{1672, 941}, {1920, 1080}, {3840, 2160}, {1280, 720}}) {
            Layout at = MusicScreenDrawing.layout(size[0], size[1], size[0] / 960f);
            Box mark = MusicScreenDrawing.barMark(at);
            float knob = 13 * at.unit();
            float middle = (at.bar().top() + at.bar().bottom()) / 2;
            assertTrue(mark.left() < at.bar().left() - knob);
            assertTrue(mark.right() > at.bar().right() + knob);
            assertTrue(mark.top() < middle - knob && mark.bottom() > middle + knob);
            assertTrue("the times stay outside", mark.bottom() + 3 * at.unit() < at.played().top());
            assertTrue(mark.bottom() + 3 * at.unit() < at.length().top());
            assertTrue("the origin stays outside", mark.top() > at.origin().bottom());
            assertTrue("the round stays outside", mark.right() < at.round().left());
            assertTrue(mark.left() > at.panel().left());
        }
    }

    @Test public void onlyASelectedBarIsMarked() {
        Layout at = MusicScreenDrawing.layout(1920, 1080, 2);
        Controls controls = new Controls("From", "", "0:30", "3:00", .2f, true, "pause");
        for (boolean marked : new boolean[] {false, true}) {
            List<Box> strokes = new ArrayList<>();
            MusicScreenPreparationTest.RecordingPen.strokes.clear();
            MusicScreenDrawing.drawPanel(new MusicScreenPreparationTest.RecordingPen(null),
                    at, controls, controls, 1, "", 1, 1, marked);
            strokes.addAll(MusicScreenPreparationTest.RecordingPen.strokes);
            assertEquals(marked ? 2 : 0, strokes.stream()
                    .filter(MusicScreenDrawing.barMark(at)::equals).count());
        }
    }

    /** The real screen: Down selects its bar, and the mark is drawn around its line. */
    @Test public void theScreenMarksItsBarOnceDownSelectsIt() throws Exception {
        MusicSceneRig rig = new MusicSceneRig();
        Constructor<?> commands = rig.runtime.loadClass(
                "tv.mooncast.receiver.card.MusicControlsVisibility")
                .getDeclaredConstructor(long.class);
        commands.setAccessible(true);
        field(rig.screen, "commands", commands.newInstance(0L));
        rig.track("First", null);
        rig.music.onProgress(new TrackProgress(30_000, 180_000, 0), 0);
        rig.music.tick(400_000_000L, true);
        rig.refresh();
        rig.time(2_000);
        Method key = rig.type.getMethod("remoteKey", int.class, int.class);
        Method marked = rig.type.getMethod("barMarked");
        Box mark = MusicScreenDrawing.barMark(MusicScreenDrawing.layout(1920, 1080, 1));
        assertFalse((boolean) key.invoke(rig.screen, DOWN, 0));
        assertTrue((boolean) marked.invoke(rig.screen));
        assertTrue(drawn(rig).contains(mark));
        key.invoke(rig.screen, UP, 0);
        assertFalse((boolean) marked.invoke(rig.screen));
        assertFalse(drawn(rig).contains(mark));
    }

    private static List<?> drawn(MusicSceneRig rig) throws Exception {
        Class<?> pen = rig.runtime.loadClass("tv.mooncast.receiver.card.AndroidMusicPen");
        List<?> strokes = (List<?>) pen.getField("strokes").get(null);
        strokes.clear();
        Method draw = rig.type.getDeclaredMethod("onDraw", Canvas.class);
        draw.setAccessible(true);
        draw.invoke(rig.screen, new Object[] {null});
        return new ArrayList<>(strokes);
    }
}
