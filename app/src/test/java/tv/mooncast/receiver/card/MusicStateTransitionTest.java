package tv.mooncast.receiver.card;

import java.lang.reflect.Method;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackInfo;
import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;

/** The unknown-track state is drawn with its words, not the live controls' identity. */
public final class MusicStateTransitionTest {
    @Test public void theUntoldTrackStateArrivesAndLeavesWithTheQuestion() throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        f.animations(false);
        f.track("First", null);
        f.animations(true);
        f.time(100);
        f.music.onTrackInfo(new TrackInfo("", "", ""));
        f.refresh();
        f.time(650);
        f.frame();
        assertEquals("the new unknown state must not replace the outgoing known state", "",
                shownState(f));
        f.time(1750);
        f.frame();
        assertEquals("word", shownState(f));
        assertEquals(f.transition.alpha(), stateAlpha(f), .00001f);
        f.time(2300);
        f.frame();
        f.time(2400);
        f.track("Second", null);
        f.time(2950);
        f.frame();
        assertEquals("word", shownState(f));
        assertEquals(f.transition.alpha(), stateAlpha(f), .00001f);
        f.time(4050);
        f.frame();
        assertEquals("", shownState(f));
    }

    private static String shownState(MusicSceneRig f) throws Exception {
        draw(f);
        List<String> words = list(f, "texts");
        return words.get(words.size() - 1);
    }
    private static float stateAlpha(MusicSceneRig f) throws Exception {
        draw(f);
        List<Float> alphas = list(f, "textAlphas");
        return alphas.get(alphas.size() - 1);
    }
    private static void draw(MusicSceneRig f) throws Exception {
        list(f, "texts").clear();
        list(f, "textAlphas").clear();
        Method draw = f.type.getDeclaredMethod("onDraw", android.graphics.Canvas.class);
        draw.setAccessible(true);
        draw.invoke(f.screen, allocate(MusicSceneRig.Canvas.class));
    }
    @SuppressWarnings("unchecked")
    private static <T> List<T> list(MusicSceneRig f, String name) throws Exception {
        return (List<T>) f.runtime.loadClass("tv.mooncast.receiver.card.AndroidMusicPen")
                .getField(name).get(null);
    }
}
