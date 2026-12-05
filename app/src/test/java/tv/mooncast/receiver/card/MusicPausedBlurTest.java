package tv.mooncast.receiver.card;

import android.graphics.Bitmap;
import java.util.function.BooleanSupplier;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;
import static tv.mooncast.receiver.AndroidBoundaries.field;

/** A paused screen still owns the arrival of its late prepared backdrop. */
public final class MusicPausedBlurTest {
    @Test public void lateBlurStartsAndFinishesItsDissolveWithoutPlayOrAnotherReport()
            throws Exception {
        MusicSceneRig r = new MusicSceneRig(QueuedArtwork.class);
        r.animations(false);
        r.track("Before", allocate(Bitmap.class));
        r.complete();
        Object oldBlur = MusicSceneRig.value(r.transition.shown(), "blur");
        r.animations(true);
        r.music.onPlaybackState(TrackPlaybackState.PAUSED, 0);
        field(r.screen, "playing", (BooleanSupplier) () -> false);
        r.time(100);
        Bitmap cover = allocate(Bitmap.class);
        r.track("After", cover);
        r.time(1100);
        r.refresh();
        r.time(2200);
        r.frame();
        r.time(3300);
        r.frame();
        assertSame(oldBlur, MusicSceneRig.value(r.transition.shown(), "blur"));
        assertFalse(r.transition.moving());
        java.lang.reflect.Field posts = r.runtime.loadClass("android.view.View")
                .getField("animationPosts");
        posts.setInt(r.screen, 0);
        r.time(5000);
        r.artwork.getClass().getMethod("prepare", Bitmap.class)
                .invoke(r.artwork, allocate(Bitmap.class));
        assertSame("worker completion must reach the main-thread queue first", oldBlur,
                MusicSceneRig.value(r.transition.shown(), "blur"));
        r.artwork.getClass().getMethod("publish").invoke(r.artwork);
        assertNotSame(oldBlur, MusicSceneRig.value(r.transition.shown(), "blur"));
        assertNotNull(MusicSceneRig.value(r.screen, "beforeBackdrop"));
        assertEquals(0, (float) MusicSceneRig.value(r.screen, "backdropFraction"), 0);
        assertTrue("the worker callback starts frames even while paused", posts.getInt(r.screen) > 0);
        r.time(5550);
        r.frame();
        assertEquals(CardCurve.FAST_OUT_SLOW_IN.at(.5f),
                (float) MusicSceneRig.value(r.screen, "backdropFraction"), .0001f);
        r.time(6100);
        r.frame();
        assertNull(MusicSceneRig.value(r.screen, "beforeBackdrop"));
        assertEquals(1, r.transition.alpha(), 0);
        assertSame(cover, ((MusicScreenDrawing.Content)
                MusicSceneRig.value(r.transition.shown(), "content")).cover());
    }
    /** Actual preparation state and publication queue; only bitmap work and Handler are replaced. */
    public static final class QueuedArtwork {
        private final java.util.ArrayDeque<Runnable> worker = new java.util.ArrayDeque<>();
        private final java.util.ArrayDeque<Runnable> main = new java.util.ArrayDeque<>();
        private Bitmap result;
        private final ArtworkBackgroundWork<Bitmap> work = new ArtworkBackgroundWork<>(
                worker::add, main::add, (cover, top) -> result);
        public void request(Bitmap cover, float top, java.util.function.Consumer<Bitmap> done) {
            work.request(cover, 0, top, done);
        }
        public void prepare(Bitmap blur) { result = blur; worker.remove().run(); }
        public void publish() { main.remove().run(); }
        public void complete(Bitmap blur) { prepare(blur); publish(); }
        public void close() { work.close(); }
    }
}
