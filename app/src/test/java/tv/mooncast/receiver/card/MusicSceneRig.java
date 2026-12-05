package tv.mooncast.receiver.card;

import static tv.mooncast.receiver.AndroidBoundaries.allocate;
import static tv.mooncast.receiver.AndroidBoundaries.field;

import android.graphics.Bitmap;
import android.util.DisplayMetrics;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import tv.mooncast.receiver.AndroidBoundaries;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.music.MusicHost;
import tv.mooncast.receiver.music.NowPlaying;

/** Real screen and scene; only Android and asynchronous blur completion are replaced. */
final class MusicSceneRig {
    final AndroidBoundaries runtime = new AndroidBoundaries(name ->
            name.equals("tv.mooncast.receiver.MusicActivity")
            || name.startsWith("tv.mooncast.receiver.card.MusicScreenView")
            || name.equals("tv.mooncast.receiver.card.MusicWordCover")
            || name.equals("tv.mooncast.receiver.card.MusicControlsVisibility")
            || name.equals("tv.mooncast.receiver.card.MusicCoverTurn")
            || name.startsWith("tv.mooncast.receiver.card.ArtworkBackgroundWork")
            || name.startsWith("tv.mooncast.receiver.card.CardScene")
            || name.startsWith("tv.mooncast.receiver.card.CardLandscape")
            || name.startsWith("tv.mooncast.receiver.card.MusicLandscapeBoundary")
            || name.equals("tv.mooncast.receiver.card.CardArtworkHeader"))
            .replace("android.view.View", View.class)
            .replace("tv.mooncast.receiver.OverlayAccess", Overlay.class)
            .replace("tv.mooncast.receiver.PairingCodeBoard", Codes.class)
            .replace("tv.mooncast.receiver.PairingCodeBoard$Under", Codes.Under.class)
            .replace("android.graphics.Paint", CardSceneReuseTest.Paint.class)
            .replace("android.text.format.DateFormat", ClockFormat.class)
            .replace("android.os.SystemClock", MusicScreenPreparationTest.Clock.class)
            .replace("android.animation.ValueAnimator", Animators.class)
            .replace("tv.mooncast.receiver.card.ArtworkBackground",
                    MusicScreenPreparationTest.DelayedArtwork.class)
            .replace("tv.mooncast.receiver.card.AndroidMusicPen",
                    MusicScreenPreparationTest.RecordingPen.class);
    final Class<?> type;
    final Object screen;
    final Object scene;
    final Object artwork;
    final MusicContentTransition<Object> transition = new MusicContentTransition<>();
    long nowMs;
    final Later host = new Later();
    final NowPlaying<Bitmap> music = new NowPlaying<>(host, () -> false);

    MusicSceneRig() throws Exception { this(MusicScreenPreparationTest.DelayedArtwork.class); }

    MusicSceneRig(Class<?> artworkBoundary) throws Exception {
        runtime.replace("tv.mooncast.receiver.card.ArtworkBackground", artworkBoundary);
        type = runtime.loadClass("tv.mooncast.receiver.card.MusicScreenView");
        screen = allocate(type);
        scene = allocate(runtime.loadClass("tv.mooncast.receiver.card.CardScene"));
        artwork = runtime.loadClass("tv.mooncast.receiver.card.ArtworkBackground")
                .getConstructor().newInstance();
        MusicScreenPreparationTest.Words.metrics = allocate(DisplayMetrics.class);
        MusicScreenPreparationTest.Words.metrics.scaledDensity = 1;
        runtime.loadClass("android.view.View").getField("resources")
                .set(null, allocate(MusicScreenPreparationTest.Words.class));
        field(screen, "music", music);
        field(screen, "playing", (BooleanSupplier) () -> true);
        field(screen, "visible", true);
        field(screen, "device", "TV");
        field(screen, "transition", transition);
        field(screen, "bar", new ScreenBar());
        field(screen, "coverShadow", 1f);
        field(screen, "outgoingShadow", 1f);
        field(screen, "artwork", artwork);
        field(screen, "tick", (Runnable) () -> { });
        field(screen, "frame", (Runnable) () -> { });
        field(screen, "scene", scene);
        field(screen, "preparationTimeout", (Runnable) () -> {
            try { refresh(); } catch (Exception failure) { throw new AssertionError(failure); }
        });
        field(screen, "landscapeReady", (Runnable) () -> {
            try { refresh(); } catch (Exception failure) { throw new AssertionError(failure); }
        });
        field(scene, "landscapeChanged", (Runnable) () -> {
            try {
                Method changed = scene.getClass().getDeclaredMethod("landscapeChanged");
                changed.setAccessible(true);
                changed.invoke(scene);
            } catch (Exception failure) { throw new AssertionError(failure); }
        });
        landscapeDecoder(false);
        field(screen, "backdrop", allocate(runtime.loadClass(
                "tv.mooncast.receiver.card.MusicScreenView$1")));
        // Allocation skips Android constructors: restore the scene defaults before installation.
        field(scene, "landscapeAlpha", 1f);
        field(scene, "creditAlpha", 1f);
        type.getMethod("scene", scene.getClass()).invoke(screen, scene);
        music.onSessionOpened("Sender");
        music.onSoundOpened();
        time(0);
        animations(true);
    }

    void visible(boolean shown) throws Exception {
        scene.getClass().getMethod("onVisibilityAggregated", boolean.class).invoke(scene, shown);
        type.getMethod("onVisibilityAggregated", boolean.class).invoke(screen, shown);
    }
    void landscapeDecoder(boolean slow) throws Exception {
        Class<?> boundary = runtime.loadClass("tv.mooncast.receiver.card.MusicLandscapeBoundary");
        Object scenes = boundary.getMethod("create", boolean.class).invoke(null, slow);
        field(scene, "landscapes", scenes);
        field(scene, "photographs", value(scenes, "sequence"));
        field(scene, "sceneVisible", true);
    }
    void landscapeComplete(Bitmap image) throws Exception {
        runtime.loadClass("tv.mooncast.receiver.card.MusicLandscapeBoundary")
                .getMethod("complete", Bitmap.class).invoke(null, image);
    }
    int landscapeRequests() throws Exception {
        return runtime.loadClass("tv.mooncast.receiver.card.MusicLandscapeBoundary")
                .getField("requests").getInt(null);
    }
    void track(String title, Bitmap cover) throws Exception {
        music.onTrackInfo(new TrackInfo(title, "Artist", "Album"), nowMs * 1_000_000L);
        music.onArtwork(cover);
        host.clearArtwork();
        refresh();
    }
    void refresh() throws Exception { type.getMethod("refresh").invoke(screen); }
    void complete() throws Exception {
        artwork.getClass().getMethod("complete", Bitmap.class)
                .invoke(artwork, allocate(Bitmap.class));
    }
    void time(long now) throws Exception {
        nowMs = now;
        runtime.loadClass("android.os.SystemClock").getField("now").setLong(null, now);
    }
    void animations(boolean enabled) throws Exception {
        runtime.loadClass("android.animation.ValueAnimator").getField("enabled")
                .setBoolean(null, enabled);
    }
    void frame() throws Exception { invoke("frame"); }
    void invoke(String name) throws Exception {
        Method method = type.getDeclaredMethod(name);
        method.setAccessible(true);
        method.invoke(screen);
    }
    float landscape() throws Exception { return (float) value(scene, "landscapeAlpha"); }
    float credit() throws Exception { return (float) value(scene, "creditAlpha"); }
    int headerShade() throws Exception {
        Method shade = scene.getClass().getDeclaredMethod("artworkHeaderAlpha");
        shade.setAccessible(true);
        return (int) shade.invoke(scene);
    }
    static Object value(Object target, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }
    public static class View extends MusicScreenClockTest.RecordingView {
        public static int width = 1920, height = 1080;
        @Override public int getWidth() { return width; }
        @Override public int getHeight() { return height; }
        public View(android.content.Context context, android.util.AttributeSet attributes) {
            super(context, attributes);
        }
        public android.content.Context getContext() { return null; }
        public int invalidations;
        public int animationPosts;
        @Override public void postOnAnimation(Runnable frame) { animationPosts++; }
        public int visibility;
        public void setVisibility(int value) {
            visibility = value;
            try {
                getClass().getMethod("onVisibilityAggregated", boolean.class).invoke(this, value == 0);
            } catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
        }
        @Override public void invalidate() { invalidations++; }
        public boolean isAttachedToWindow() { return true; }
    }
    public static final class Codes {
        public interface Under { void onCodeCover(boolean opaque); }
        public boolean showing;
        public boolean showsCode() { return showing; }
        public void watchCover(Under under) {}
        public void unwatchCover(Under under) {}
    }

    public static final class Overlay {
        public static boolean allowed = true;
        public static boolean allowed(android.content.Context context) { return allowed; }
    }
    public static final class ClockFormat {
        public static java.text.DateFormat getTimeFormat(android.content.Context context) {
            return new java.text.SimpleDateFormat("HH:mm", java.util.Locale.ROOT);
        }
    }
    public static final class Canvas extends android.graphics.Canvas {
        public static final List<Integer> alphas = new ArrayList<>();
        public static int restores;
        public int saveLayerAlpha(float left, float top, float right, float bottom, int alpha) {
            alphas.add(alpha);
            return alphas.size();
        }
        public void restoreToCount(int count) { restores++; }
    }
    public static final class Animators {
        public static boolean enabled = true;
        public static boolean areAnimatorsEnabled() { return enabled; }
    }
    static final class Later implements MusicHost {
        java.util.function.LongSupplier now = System::nanoTime;
        @Override public long nanoTime() { return now.getAsLong(); }
        tv.mooncast.receiver.playback.AudioPosition.Snapshot position;
        @Override public tv.mooncast.receiver.playback.AudioPosition.Snapshot audioPosition() {
            return position;
        }
        final List<Runnable> noCover = new ArrayList<>();
        @Override public void openMusicScreen() { }
        @Override public void onViewerSilenced(boolean silenced) { }
        @Override public void later(Runnable task, long delayMs) {
            if (delayMs == 300) noCover.add(task);
        }
        void clearArtwork() {
            List<Runnable> pending = new ArrayList<>(noCover);
            noCover.clear();
            pending.forEach(Runnable::run);
        }
    }
}
