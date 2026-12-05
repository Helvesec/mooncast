package tv.mooncast.receiver.card;

import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.field;

import android.view.View;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.music.MusicFace;
import tv.mooncast.receiver.music.NowPlaying;

/** The real card paints structural changes inside the window's size-change boundary. */
public final class MusicCardRowsTest {
    /** Words break between them where they no longer fit, and within one wider than all. */
    @Test public void wordsTakeTheLinesTheyNeedInTheirColumn() {
        java.util.function.ToDoubleFunction<String> ruler = text -> text.length() * 10.0;
        assertEquals(1, MusicCardRows.lines("", 100, ruler));
        assertEquals(1, MusicCardRows.lines("one two", 100, ruler));
        assertEquals(2, MusicCardRows.lines("one two three", 100, ruler));
        assertEquals(4, MusicCardRows.lines("a abcdefghijklmnopqrstu", 100, ruler));
        MusicCardRows rows = new MusicCardRows(paint -> { });
        assertEquals(2, rows.keepState(state -> state == MusicFace.State.HELD_SILENCED
                ? "one two three" : "one", 100, ruler));
        assertEquals(MusicCardRows.ONE_LINE, rows.stateRow("one two three"));
        assertEquals("one two three four five", rows.stateRow("one two three four five"));
    }

    @Test public void unknownKnownPausedAndUnknownAgainUseTheWindowSizeSequence() throws Exception {
        MusicCardRefreshTest.Rig r = new MusicCardRefreshTest.Rig();
        // Rows are the bubble's alone: only a card laid over the other apps resizes with them.
        Class<?> layout = r.runtime.loadClass(MusicBubbleLayout.class.getName());
        field(r.card, "bubbleLayout", layout.getMethod("at", float.class).invoke(null, 810f));
        List<Runnable> paints = resize(r);
        AtomicBoolean playing = new AtomicBoolean(true);
        r.music.onSessionOpened("Sender");
        r.music.onSoundOpened();
        r.type.getMethod("follow", NowPlaying.class, BooleanSupplier.class, boolean.class,
                String.class).invoke(r.card, r.music, (BooleanSupplier) playing::get, false, "TV");
        assertTrue("initial measurement is not a resize", paints.isEmpty());

        r.music.onTrackInfo(new TrackInfo("Track", "Artist", ""));
        r.refresh();
        assertEquals(1, paints.size());
        r.refresh();
        assertEquals("ticks cannot paint the target rows ahead of the committed fade", 1,
                paints.size());
        assertNotEquals("Track", text(r, "titleView"));
        paints.remove(0).run();
        assertEquals("Track", text(r, "titleView"));
        r.refresh();
        assertTrue("a clock tick does not start another resize", paints.isEmpty());

        playing.set(false);
        r.refresh();
        assertTrue("the reserved pause row changes without a resize", paints.isEmpty());
        assertEquals("word", text(r, "stateView"));
        playing.set(true);
        r.refresh();
        assertTrue(paints.isEmpty());
        r.music.onTrackInfo(new TrackInfo("", "", ""));
        r.refresh();
        assertEquals(1, paints.size());
        paints.remove(0).run();
        assertEquals(View.GONE, r.progressBlock.visibility);
        assertEquals("word", text(r, "stateView"));
    }

    @Test public void aLengthlessTrackResizesOnceAndFollowingReportsDoNotRepeatIt()
            throws Exception {
        MusicCardRefreshTest.Rig r = new MusicCardRefreshTest.Rig();
        List<Runnable> paints = resize(r);
        r.music.onSessionOpened("Sender");
        r.music.onTrackInfo(new TrackInfo("Track", "Artist", ""));
        r.music.onProgress(new TrackProgress(10_000, 60_000, 0), 0);
        r.follow();
        assertEquals(View.VISIBLE, r.progressBlock.visibility);
        r.music.onProgress(new TrackProgress(0, 0, 1), 1);
        r.refresh();
        assertEquals("the row leaves within a measured resize", 1, paints.size());
        assertEquals(View.VISIBLE, r.progressBlock.visibility);
        paints.remove(0).run();
        assertEquals(View.GONE, r.progressBlock.visibility);
        r.refresh();
        r.music.onProgress(new TrackProgress(0, 0, 2), 2);
        r.refresh();
        assertTrue(paints.isEmpty());
    }

    @Test public void bothOverlayHostsInstallTheWindowSizeBoundaryBeforeShowing() throws Exception {
        for (String file : new String[] {"MusicCardWindow", "SoundCardWindow"}) {
            String source = new String(Files.readAllBytes(Path.of(
                    "src/main/java/tv/mooncast/receiver/" + file + ".java")),
                    StandardCharsets.UTF_8);
            int resize = source.indexOf("card.resizeWith(changes);");
            assertTrue(file, resize > 0);
            assertTrue(file, resize < source.indexOf("window.show()"));
        }
    }

    private static List<Runnable> resize(MusicCardRefreshTest.Rig r) throws Exception {
        List<Runnable> pending = new ArrayList<>();
        r.type.getMethod("resizeWith", Consumer.class).invoke(r.card,
                (Consumer<Runnable>) pending::add);
        return pending;
    }

    private static String text(MusicCardRefreshTest.Rig r, String field) throws Exception {
        Object view = MusicSceneRig.value(r.card, field);
        return r.runtime.loadClass("android.widget.TextView").getField("text").get(view).toString();
    }
}
