package tv.mooncast.receiver.card;

import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import java.lang.reflect.Method;
import java.util.List;
import java.util.TreeSet;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackInfo;

/** Empty identity sheets and their later JPEGs, using observed sender event intervals. */
public final class MusicUnknownTrackSequenceTest {
    @Test public void shortEmptySheetsShowNoQuestionAndALongOneKeepsItsOwnWords()
            throws Exception {
        for (boolean animate : new boolean[] {false, true}) {
            for (int[] order : new int[][] {{563, 25, -509}, {2437, 30, 18},
                    {4715, 34, 2231}}) replay(animate, order);
        }
    }

    private static void replay(boolean animate, int[] order) throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        f.host.now = () -> f.nowMs * 1_000_000L;
        f.animations(false);
        f.track("Before", allocate(Bitmap.class));
        f.complete();
        f.animations(animate);
        long start = 2000;
        long known = start + order[0], jpeg = known + order[1];
        long none = start + order[2];
        TreeSet<Long> frames = new TreeSet<>();
        for (long at = Math.min(start, none); at <= jpeg + 2500; at += 16) frames.add(at);
        frames.add(start); frames.add(none); frames.add(known); frames.add(jpeg);
        if (order[0] > 3000) frames.add(start + 2246); // The empty sheet is repeated.
        boolean sawLongQuestion = false;
        Bitmap cover = allocate(Bitmap.class);
        for (long at : frames) {
            f.time(at);
            if (at == none) { f.music.onArtwork(null); f.host.clearArtwork(); }
            if (at == start || order[0] > 3000 && at == start + 2246)
                f.music.onTrackInfo(new TrackInfo("", "", ""), at * 1_000_000L);
            if (at == known)
                f.music.onTrackInfo(new TrackInfo("After", "Artist", ""), at * 1_000_000L);
            if (at == jpeg) f.music.onArtwork(cover);
            f.refresh();
            if (at == jpeg) f.complete();
            f.frame();
            draw(f);
            boolean question = visible(f, "signs", "signAlphas", "question");
            boolean before = visible(f, "texts", "textAlphas", "Before");
            boolean after = visible(f, "texts", "textAlphas", "After");
            assertFalse("a question never shares a frame with a known title at " + at,
                    question && (before || after));
            if (order[0] < 3000)
                assertFalse("a short empty sheet never shows the unknown sign at " + at, question);
            if (question && at < known) sawLongQuestion = true;
        }
        if (order[0] > 3000)
            assertTrue("a genuinely unknown track can show its sign after the grace", sawLongQuestion);
        assertEquals("After", content(f).title());
        assertSame(cover, content(f).cover());
    }

    private static MusicScreenDrawing.Content content(MusicSceneRig f) throws Exception {
        return (MusicScreenDrawing.Content) MusicSceneRig.value(f.transition.shown(), "content");
    }

    private static List<?> values(MusicSceneRig f, String name) throws Exception {
        return (List<?>) f.runtime.loadClass("tv.mooncast.receiver.card.AndroidMusicPen")
                .getField(name).get(null);
    }

    private static boolean visible(MusicSceneRig f, String words, String alphas, String target)
            throws Exception {
        List<?> names = values(f, words), opacity = values(f, alphas);
        for (int i = 0; i < names.size(); i++)
            if (names.get(i).equals(target) && (float) opacity.get(i) > .001f) return true;
        return false;
    }

    private static void draw(MusicSceneRig f) throws Exception {
        for (String name : new String[] {"signs", "signAlphas", "texts", "textAlphas"})
            values(f, name).clear();
        Method method = f.type.getDeclaredMethod("onDraw", Canvas.class);
        method.setAccessible(true);
        method.invoke(f.screen, new Object[] {null});
    }
}
