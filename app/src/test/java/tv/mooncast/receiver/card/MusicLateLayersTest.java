package tv.mooncast.receiver.card;

import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import java.lang.reflect.Method;
import java.util.List;
import org.junit.Test;

/** Sender-order regression: JPEG and blur callbacks are independent of the display frames. */
public final class MusicLateLayersTest {
    @Test public void lateJpegsAndTheirBlursNeverCutTheCoverOrLandscape() throws Exception {
        for (boolean previousCover : new boolean[] {true, false})
            for (long jpeg : new long[] {1500, 2500, 3500})
                for (long blur : new long[] {150, 400})
                    run(previousCover, jpeg, blur);
    }

    @Test public void aBlurBeforeTheFirstDrawKeepsTheLandscapePredecessor() throws Exception {
        run(false, 3500, 0);
    }

    private static void run(boolean previousCover, long jpegDelay, long blurDelay) throws Exception {
        MusicSceneRig rig = new MusicSceneRig();
        rig.host.now = () -> rig.nowMs * 1_000_000L;
        rig.track("Before", previousCover ? allocate(Bitmap.class) : null);
        if (previousCover) complete(rig);
        for (long t = 16; t < 4500; t += 16) {
            rig.time(t);
            if (t >= 3000 && t < 3016) rig.refresh();
            rig.frame();
        }
        long start = 4500, jpegAt = start + jpegDelay, blurAt = jpegAt + blurDelay;
        rig.time(start);
        rig.track("After", null);
        Bitmap jpeg = allocate(Bitmap.class);
        boolean sent = false, blurred = false, deadline = false;
        float oldCover = 0, oldLandscape = ground(rig)[0];
        float coverStep = 0, landscapeStep = 0, dark = 0;
        for (long t = start; t <= start + 6500; t += 16) {
            if (!deadline && t >= start + 3000 && jpegAt > start + 3000) {
                rig.time(start + 3000);
                rig.refresh();
                deadline = true;
            }
            if (!sent && t >= jpegAt) {
                rig.time(jpegAt);
                rig.music.onArtwork(jpeg);
                rig.host.clearArtwork();
                rig.refresh();
                sent = true;
            }
            if (sent && !blurred && t >= blurAt) {
                rig.time(blurAt);
                complete(rig);
                blurred = true;
            }
            rig.time(t);
            rig.frame();
            float cover = cover(rig, jpeg);
            float[] backdrop = ground(rig);
            coverStep = Math.max(coverStep, Math.abs(cover - oldCover));
            landscapeStep = Math.max(landscapeStep, Math.abs(backdrop[0] - oldLandscape));
            if (sent && !previousCover) dark = Math.max(dark, backdrop[1]);
            oldCover = cover;
            oldLandscape = backdrop[0];
        }
        String order = "previous=" + previousCover + " jpeg=" + jpegDelay + " blur=" + blurDelay;
        assertTrue(order + " cover step=" + coverStep, coverStep <= .05f);
        assertTrue(order + " landscape step=" + landscapeStep, landscapeStep <= .05f);
        assertTrue(order + " dark provisional layer=" + dark, dark <= .05f);
        assertEquals(order + " final cover", 1, oldCover, .0001f);
        assertEquals(order + " final landscape", 0, oldLandscape, .0001f);
    }

    private static void complete(MusicSceneRig rig) throws Exception {
        if (MusicSceneRig.value(rig.artwork, "callback") != null) rig.complete();
    }

    private static float cover(MusicSceneRig rig, Bitmap image) throws Exception {
        Class<?> pen = rig.runtime.loadClass("tv.mooncast.receiver.card.AndroidMusicPen");
        List<?> images = (List<?>) pen.getField("images").get(null);
        List<?> alphas = (List<?>) pen.getField("imageAlphas").get(null);
        images.clear(); alphas.clear();
        Method draw = rig.type.getDeclaredMethod("onDraw", Canvas.class);
        draw.setAccessible(true);
        draw.invoke(rig.screen, new Object[] {null});
        float clear = 1;
        for (int i = 0; i < images.size(); i++)
            if (images.get(i) == image) clear *= 1 - (float) alphas.get(i);
        return 1 - clear;
    }

    /** Composite the same scene/layer order as CardScene, including its dark fallback. */
    private static float[] ground(MusicSceneRig rig) throws Exception {
        Object before;
        String reveal, outgoing;
        try {
            before = MusicSceneRig.value(rig.screen, "beforeBackdrop");
            reveal = "backdropReveal"; outgoing = "outgoingBackdrop";
        } catch (NoSuchFieldException oldVersion) {
            before = MusicSceneRig.value(rig.screen, "beforeArtwork");
            reveal = "artworkReveal"; outgoing = "outgoingArtwork";
        }
        Object picture;
        try { picture = MusicSceneRig.value(rig.screen, "shownBackdrop"); }
        catch (NoSuchFieldException oldVersion) { picture = rig.transition.shown(); }
        float alpha = rig.transition.alpha(), clear = 1, dark = 0;
        for (Object layer : new Object[] {before, picture}) {
            if (layer == null || (boolean) MusicSceneRig.value(layer, "landscape")) continue;
            float opacity = alpha * call(rig, layer == before ? outgoing : reveal);
            clear *= 1 - opacity;
            if (MusicSceneRig.value(layer, "blur") == null) dark = Math.max(dark, opacity);
        }
        boolean above = (boolean) MusicSceneRig.value(rig.scene, "landscapeAbove");
        return new float[] {rig.landscape() * (above ? 1 : clear), dark};
    }

    private static float call(MusicSceneRig rig, String name) throws Exception {
        Method method;
        try { method = rig.type.getDeclaredMethod(name); }
        catch (NoSuchMethodException sharedDrawing) {
            if (!name.equals("outgoingBackdrop")) throw sharedDrawing;
            return MusicScreenDrawing.outgoingAlpha(call(rig, "backdropReveal"),
                    rig.transition.alpha());
        }
        method.setAccessible(true);
        return (float) method.invoke(rig.screen);
    }
}
