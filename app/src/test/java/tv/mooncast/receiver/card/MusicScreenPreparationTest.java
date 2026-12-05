package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;
import static tv.mooncast.receiver.AndroidBoundaries.field;
import static tv.mooncast.receiver.card.MusicScreenDrawing.*;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.util.DisplayMetrics;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.junit.Test;
import tv.mooncast.receiver.AndroidBoundaries;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.music.NowPlaying;

/** Delays only blur preparation; the real screen chooses its content, fade and controls. */
public final class MusicScreenPreparationTest {
    @Test public void aSlowNewBackgroundKeepsTheOldContentWhileControlsContinue() throws Exception {
        Rig rig = new Rig();
        Bitmap before = allocate(Bitmap.class), after = allocate(Bitmap.class);
        rig.cover(before);
        rig.complete(allocate(Bitmap.class));
        rig.time(1_100);
        rig.frame();
        assertSame(before, rig.content().cover());

        rig.music.onTrackInfo(new TrackInfo("Next track", "Artist", "Album"));
        rig.cover(after);
        rig.time(2_000);
        rig.playing = false;
        rig.music.onProgress(new TrackProgress(15_000, 60_000, 0), 0);
        rig.refresh();

        assertSame(before, rig.content().cover());
        assertEquals("First track", rig.content().title());
        assertFalse("the departure has not started while blur is pending", rig.transition.moving());
        assertEquals("play", rig.controls().sign());
        assertEquals("0:15", rig.controls().played());
        assertEquals(.25f, rig.controls().share(), .00001f);

        Bitmap blur = allocate(Bitmap.class);
        rig.complete(blur);
        assertTrue(rig.transition.moving());
        assertSame(before, rig.content().cover());
        rig.time(3_100);
        rig.frame();
        assertSame(after, rig.content().cover());
        assertEquals("Next track", rig.content().title());
        assertSame(blur, rig.pictureValue("blur"));
        assertEquals(0, rig.transition.alpha(), .00001f);
    }

    @Test public void aFailedBlurStillPublishesTheCoverInsteadOfWaitingForever() throws Exception {
        Rig rig = new Rig();
        Bitmap cover = allocate(Bitmap.class);
        rig.cover(cover);
        assertNull(rig.transition.shown());

        rig.complete(null);

        assertNotNull("a failed blur still publishes the cover", rig.transition.shown());
        assertSame(cover, rig.content().cover());
        assertNull(rig.pictureValue("blur"));
        assertTrue(rig.transition.moving());
        assertEquals(0, rig.transition.alpha(), 0);
    }

    @Test public void theFirstPendingCoverDoesNotHideThePanel() throws Exception {
        Rig rig = new Rig();
        rig.cover(allocate(Bitmap.class));
        assertNull(rig.transition.shown());

        rig.draw();

        Class<?> pen = rig.runtime.loadClass("tv.mooncast.receiver.card.AndroidMusicPen");
        @SuppressWarnings("unchecked") List<String> signs =
                (List<String>) pen.getField("signs").get(null);
        assertTrue(signs.contains("airplay"));
        assertTrue(signs.contains("pause"));
    }

    @Test public void lateArtworkFadesOnlyOnceItsBackgroundIsReady() throws Exception {
        Rig rig = new Rig();
        Bitmap before = allocate(Bitmap.class), after = allocate(Bitmap.class);
        rig.cover(before);
        rig.complete(allocate(Bitmap.class));
        rig.time(1_100);
        rig.frame();

        rig.cover(after);
        assertEquals("a replacement cover first waits for its adjacent sheet", 1,
                rig.preparation.getField("requests").getInt(rig.artwork));
        rig.time(1_400);
        rig.host.clearArtwork();
        rig.refresh();
        rig.time(2_000);
        rig.refresh();
        assertSame(before, rig.content().cover());
        assertNull(rig.screenValue("beforeArtwork"));

        rig.complete(allocate(Bitmap.class));
        assertSame(after, rig.content().cover());
        assertNotNull("the previous published cover supplies the artwork-only fade",
                rig.screenValue("beforeArtwork"));
        assertFalse("enriching the same track does not restart its content fade",
                rig.transition.moving());
    }

    @Test public void openingBeforeLayoutPreparesOnlyTheMeasuredTitlePosition() throws Exception {
        Rig rig = new Rig();
        Class<?> view = rig.runtime.loadClass("android.view.View");
        view.getField("width").setInt(null, 0);
        view.getField("height").setInt(null, 0);
        rig.cover(allocate(Bitmap.class));
        rig.refresh();
        assertEquals("there is no usable exposure before layout", 0,
                rig.preparation.getField("requests").getInt(rig.artwork));
        view.getField("width").setInt(null, 1920);
        view.getField("height").setInt(null, 1080);
        Method resized = rig.type.getDeclaredMethod("onSizeChanged", int.class, int.class,
                int.class, int.class);
        resized.setAccessible(true);
        resized.invoke(rig.screen, 1920, 1080, 0, 0);
        assertEquals(1, rig.preparation.getField("requests").getInt(rig.artwork));
        assertEquals(layout(1920, 1080, 1).title().top() / 1080,
                rig.preparation.getField("titleTop").getFloat(rig.artwork), .00001f);
    }

    @Test public void aLargerFontPreparesTheBackdropForTheRaisedTitle() throws Exception {
        Rig rig = new Rig();
        Bitmap cover = allocate(Bitmap.class);
        rig.cover(cover);
        rig.complete(allocate(Bitmap.class));
        rig.time(1100);
        rig.frame();
        Object previous = rig.transition.shown();
        float firstTop = rig.preparation.getField("titleTop").getFloat(rig.artwork);
        Words.metrics.scaledDensity = 4;
        rig.refresh();
        float nextTop = rig.preparation.getField("titleTop").getFloat(rig.artwork);
        assertTrue(nextTop < firstTop);
        assertEquals(MusicScreenDrawing.layout(1920, 1080, 4).title().top() / 1080,
                nextTop, .00001f);
        assertSame("keep the old complete picture while preparing the new exposure",
                previous, rig.transition.shown());
        rig.complete(allocate(Bitmap.class));
        assertFalse(previous == rig.transition.shown());
    }

    private static final class Rig {
        final AndroidBoundaries runtime = new AndroidBoundaries(name ->
                name.startsWith("tv.mooncast.receiver.card.MusicScreenView")
                || name.equals("tv.mooncast.receiver.card.MusicCoverTurn"))
                .replace("android.view.View", SizedView.class)
                .replace("android.os.SystemClock", Clock.class)
                .replace("android.animation.ValueAnimator", Animators.class)
                .replace("tv.mooncast.receiver.card.ArtworkBackground", DelayedArtwork.class)
                .replace("tv.mooncast.receiver.card.AndroidMusicPen", RecordingPen.class);
        final Class<?> type = runtime.loadClass("tv.mooncast.receiver.card.MusicScreenView");
        final Object screen = allocate(type);
        final Class<?> preparation = runtime.loadClass(
                "tv.mooncast.receiver.card.ArtworkBackground");
        final Object artwork = preparation.getConstructor().newInstance();
        final MusicContentTransition<Object> transition = new MusicContentTransition<>();
        final MusicSceneRig.Later host = new MusicSceneRig.Later();
        final NowPlaying<Bitmap> music = new NowPlaying<>(host, () -> false);
        boolean playing = true;

        Rig() throws Exception {
            runtime.loadClass("android.view.View").getField("width").setInt(null, 1920);
            runtime.loadClass("android.view.View").getField("height").setInt(null, 1080);
            Words.metrics = allocate(DisplayMetrics.class);
            Words.metrics.scaledDensity = 1;
            runtime.loadClass("android.view.View").getField("resources")
                    .set(null, allocate(Words.class));
            field(screen, "music", music);
            field(screen, "playing", (BooleanSupplier) () -> playing);
            field(screen, "visible", true);
            field(screen, "device", "TV");
            field(screen, "transition", transition);
            field(screen, "bar", new ScreenBar());
            field(screen, "artwork", artwork);
            field(screen, "tick", (Runnable) () -> { });
            field(screen, "frame", (Runnable) () -> { });
            music.onSessionOpened("Sender");
            music.onSoundOpened();
            music.onTrackInfo(new TrackInfo("First track", "Artist", "Album"));
        }

        void cover(Bitmap cover) throws Exception { music.onArtwork(cover); refresh(); }
        void refresh() throws Exception { type.getMethod("refresh").invoke(screen); }
        void complete(Bitmap blur) throws Exception {
            preparation.getMethod("complete", Bitmap.class).invoke(artwork, blur);
        }
        void time(long now) throws Exception {
            runtime.loadClass("android.os.SystemClock").getField("now").setLong(null, now);
        }
        void frame() throws Exception {
            Method frame = type.getDeclaredMethod("frame");
            frame.setAccessible(true);
            frame.invoke(screen);
        }
        void draw() throws Exception {
            Method draw = type.getDeclaredMethod("onDraw", Canvas.class);
            draw.setAccessible(true);
            draw.invoke(screen, new Object[] {null});
        }
        Object screenValue(String name) throws Exception {
            Field value = type.getDeclaredField(name);
            value.setAccessible(true);
            return value.get(screen);
        }
        Object pictureValue(String name) throws Exception {
            Object shown = transition.shown();
            Method value = shown.getClass().getDeclaredMethod(name);
            value.setAccessible(true);
            return value.invoke(shown);
        }
        Content content() throws Exception { return (Content) pictureValue("content"); }
        Controls controls() throws Exception { return (Controls) screenValue("controls"); }
    }

    public static class SizedView extends MusicScreenClockTest.RecordingView {
        public static int width = 1920, height = 1080;
        public SizedView(android.content.Context context, android.util.AttributeSet attrs) {
            super(context, attrs);
        }
        @Override public int getWidth() { return width; }
        @Override public int getHeight() { return height; }
    }

    /** The worker boundary keeps its completion pending until the test releases it. */
    public static final class DelayedArtwork {
        private Bitmap requested;
        private boolean seen;
        public float titleTop;
        public int requests;
        private Consumer<Bitmap> callback;
        public void request(Bitmap cover, Consumer<Bitmap> completed) {
            request(cover, .52f, completed);
        }
        public void request(Bitmap cover, float top, Consumer<Bitmap> completed) {
            if (seen && cover == requested && titleTop == top) return;
            requests++;
            titleTop = top;
            seen = true;
            requested = cover;
            callback = completed;
            if (cover == null) completed.accept(null);
        }
        public void complete(Bitmap blur) { if (callback != null) callback.accept(blur); }
        public void close() { callback = null; requested = null; seen = false; }
    }

    public static final class Clock {
        public static long now;
        public static long uptimeMillis() { return now; }
    }

    public static final class Animators {
        public static boolean areAnimatorsEnabled() { return true; }
    }

    public static final class Words extends Resources {
        static DisplayMetrics metrics;
        private Words() { super(null, null, null); }
        @Override public String getString(int id) { return "word"; }
        @Override public String getString(int id, Object... arguments) { return "word"; }
        @Override public DisplayMetrics getDisplayMetrics() { return metrics; }
        @Override public int getColor(int id, Theme theme) { return 0xff080c12; }
    }

    public static final class RecordingPen implements Pen {
        public static final List<String> signs = new ArrayList<>();
        public static final List<Float> signAlphas = new ArrayList<>();
        public static final List<Object> images = new ArrayList<>();
        public static final List<Float> imageAlphas = new ArrayList<>();
        public static int shadows;
        public static final List<Float> shadowAlphas = new ArrayList<>();
        public static int clearedCovers;
        public static int glassCovers;
        public static final List<Float> glassAlphas = new ArrayList<>();
        public static final List<Object> turnImages = new ArrayList<>();
        public static final List<Float> turnAngles = new ArrayList<>();
        public static final List<String> texts = new ArrayList<>();
        public static final List<Float> textAlphas = new ArrayList<>();
        public static final List<Float> textTops = new ArrayList<>();
        public static final List<Float> imageTops = new ArrayList<>();
        public static final List<Float> railAlphas = new ArrayList<>();
        public static final List<Integer> fills = new ArrayList<>();
        public static final List<Box> strokes = new ArrayList<>();
        public static Bitmap translucent;
        public boolean isOpaque(Bitmap cover) { return cover != null && cover != translucent; }
        private final List<Float> stack = new ArrayList<>();
        private float opacity = 1;
        private float offset;
        public RecordingPen(Resources resources) { }
        public RecordingPen(Resources resources, Canvas canvas) { }
        public void prepareCover(Bitmap cover, Box box, float corner, Runnable ready) { }
        public void clearCover() { clearedCovers++; }
        public void coverImage(Object image, Box box, float corner, float degrees) {
            turnImages.add(image);
            turnAngles.add(degrees);
            image(image, box, corner, 1);
        }
        public RecordingPen bind(Canvas canvas) { return this; }
        public void unbind() { }
        @Override public void pushAlpha(float alpha) { stack.add(opacity); opacity *= alpha; }
        @Override public void popAlpha() { opacity = stack.remove(stack.size() - 1); }
        @Override public void pushTranslation(float y) { offset = y; }
        @Override public void popTranslation() { offset = 0; }
        @Override public void image(Object image, Box box, float corner, float alpha) {
            images.add(image);
            imageAlphas.add(opacity * alpha);
            imageTops.add(box.top() + offset);
        }
        @Override public void fill(Box box, int color, float corner) {
            fills.add(color);
            if (color == TRACK) railAlphas.add(opacity);
        }
        @Override public void gradient(Box box, int top, int bottom, float corner) {
            if (top == 0x33202020 && bottom == 0x55202020) {
                glassCovers++; glassAlphas.add(opacity);
            }
        }
        @Override public void stroke(Box box, int top, int bottom, float corner, float width) {
            strokes.add(box);
        }
        @Override public void sheen(Box box, float corner) { }
        @Override public void text(String text, Box box, float size, int color,
                boolean bold, Align align) {
            texts.add(text); textAlphas.add(opacity); textTops.add(box.top() + offset);
        }
        @Override public void glyph(String name, Box box, int color) {
            signs.add(name); signAlphas.add(opacity);
        }
        @Override public void shadow(Box box, float corner, float blur, float drop, int color) {
            shadows++;
            shadowAlphas.add(opacity);
        }
    }

}
