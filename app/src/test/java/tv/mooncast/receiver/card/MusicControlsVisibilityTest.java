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

/** The real music view dismisses only its commands, on a clock independent of its tracks. */
public final class MusicControlsVisibilityTest {
    @Test public void waitsTenSecondsThenLeavesAndReturnsOnTheRemote() {
        assertEquals(10_000, MusicControlsVisibility.QUIET_MS);
        MusicControlsVisibility controls = new MusicControlsVisibility(200);
        assertEquals(1, controls.alpha(10199, true), 0);
        assertEquals(1, controls.alpha(10200, true), 0);
        assertEquals(1 - CardCurve.FAST_OUT_SLOW_IN.at(.5f), controls.alpha(10750, true), .0001f);
        assertEquals(0, controls.alpha(11300, true), 0);
        assertTrue(controls.moving(11300, true));
        assertFalse(controls.moving(12400, true));
        assertTrue(controls.remote(13000, true));
        assertEquals(0, controls.alpha(13000, true), 0);
        assertEquals(CardCurve.FAST_OUT_SLOW_IN.at(.5f), controls.alpha(13600, true), .0001f);
        assertEquals(1, controls.alpha(13800, true), 0);
        assertFalse(controls.remote(17000, true));
        assertEquals(1, controls.alpha(26999, true), 0);
        assertEquals(0, controls.alpha(28100, true), 0);
    }

    @Test public void disabledAnimationsAndInterruptedFadesNeverWaitOrJump() {
        MusicControlsVisibility controls = new MusicControlsVisibility(0);
        assertEquals(1, controls.alpha(9999, false), 0);
        assertEquals(0, controls.alpha(10000, false), 0);
        assertTrue(controls.remote(11000, false));
        assertEquals(1, controls.alpha(11000, false), 0);
        assertFalse(controls.moving(11000, false));
        float leaving = controls.alpha(21500, true);
        assertTrue(controls.remote(21500, true));
        assertEquals(leaving, controls.alpha(21500, true), 0);
        assertEquals(1, controls.alpha(21900, true), 0);
    }

    @Test public void theActualScreenKeepsItsCoverAndWordsAsEveryCommandAndHeaderFades()
            throws Exception {
        MusicSceneRig rig = rig();
        rig.time(10550);
        rig.frame();
        float alpha = commandAlpha(rig);
        assertEquals(1 - alpha, (float) MusicSceneRig.value(rig.scene, "musicHeaderHidden"), 0);
        assertTrue(alpha > 0 && alpha < 1);
        draw(rig);
        assertEquals(1, textAlpha(rig, "First"), 0);
        assertEquals(alpha, textAlpha(rig, "word"), .0001f);
        rig.time(11100);
        rig.frame();
        draw(rig);
        assertEquals(1, textAlpha(rig, "First"), 0);
        assertEquals(0, textAlpha(rig, "word"), 0);
        assertEquals(1, (float) MusicSceneRig.value(rig.scene, "musicHeaderHidden"), 0);
        rig.time(12000);
        rig.track("Second", allocate(Bitmap.class));
        rig.complete();
        assertEquals("a track never recalls the commands", 0, commandAlpha(rig), 0);
    }

    @Test public void verticalNavigationOnlyRevealsWhileMusicControlsKeepTheirAction() throws Exception {
        assertFalse("gamepad buttons reach the Activity fallback, not this view",
                CardSource.body("MusicScreenView", "public boolean remoteKey(")
                        .contains("KEYCODE_BUTTON_"));
        for (int key : new int[] {KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_NEXT,
                KeyEvent.KEYCODE_MEDIA_PREVIOUS}) {
            MusicSceneRig rig = rig();
            rig.time(12000);
            boolean consume = (boolean) rig.type.getMethod("remoteKey", int.class, int.class)
                    .invoke(rig.screen, key, 0);
            boolean navigation = key == KeyEvent.KEYCODE_DPAD_UP
                    || key == KeyEvent.KEYCODE_DPAD_DOWN;
            assertEquals(navigation, consume);
            rig.time(12800);
            rig.frame();
            assertEquals(1, commandAlpha(rig), 0);
        }
    }

    @Test public void headerFadesAsOneGroupIncludingBothHalosButNotTheCredit() throws Exception {
        String body = CardSource.body("CardScene", "@Override protected void onDraw(");
        int group = body.indexOf("if (musicHeaderHidden < 1)");
        int restore = body.indexOf("if (header >= 0) canvas.restoreToCount(header);", group);
        assertTrue(group >= 0 && restore > group);
        assertTrue(body.indexOf("drawLogo(canvas", group) < restore);
        assertTrue(body.indexOf("drawClock(canvas", group) < restore);
        assertTrue(body.indexOf("drawCredit(canvas", group) > restore);
    }

    private static MusicSceneRig rig() throws Exception {
        MusicSceneRig rig = new MusicSceneRig();
        var constructor = rig.runtime.loadClass(
                "tv.mooncast.receiver.card.MusicControlsVisibility").getDeclaredConstructor(long.class);
        constructor.setAccessible(true);
        field(rig.screen, "commands", constructor.newInstance(0L));
        rig.track("First", allocate(Bitmap.class));
        rig.complete();
        rig.time(1100);
        rig.frame();
        return rig;
    }

    private static float commandAlpha(MusicSceneRig rig) throws Exception {
        Method alpha = rig.type.getDeclaredMethod("commandsAlpha");
        alpha.setAccessible(true);
        return (float) alpha.invoke(rig.screen);
    }

    private static void draw(MusicSceneRig rig) throws Exception {
        Class<?> pen = rig.runtime.loadClass("tv.mooncast.receiver.card.AndroidMusicPen");
        ((List<?>) pen.getField("texts").get(null)).clear();
        ((List<?>) pen.getField("textAlphas").get(null)).clear();
        Method draw = rig.type.getDeclaredMethod("onDraw", Canvas.class);
        draw.setAccessible(true);
        draw.invoke(rig.screen, new Object[] {null});
    }

    private static float textAlpha(MusicSceneRig rig, String text) throws Exception {
        Class<?> pen = rig.runtime.loadClass("tv.mooncast.receiver.card.AndroidMusicPen");
        List<?> words = (List<?>) pen.getField("texts").get(null);
        List<?> alphas = (List<?>) pen.getField("textAlphas").get(null);
        assertTrue("drawn word " + text, words.contains(text));
        return (float) alphas.get(words.indexOf(text));
    }
}
