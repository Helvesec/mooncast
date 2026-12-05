package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;
import static tv.mooncast.receiver.AndroidBoundaries.field;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.util.AttributeSet;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.junit.Test;
import tv.mooncast.receiver.AndroidBoundaries;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.music.MusicHost;
import tv.mooncast.receiver.music.NowPlaying;
import tv.mooncast.receiver.playback.AudioPosition;

/** The real screen tick samples the output before rebuilding its time and progress bar. */
public final class MusicScreenClockTest {
    @Test public void samplesAdvanceTheScreenWithoutAnotherSenderReport() throws Exception {
        Rig rig = new Rig();
        rig.host.heard(1_000, 1_000_000_000L);
        rig.music.onProgress(new TrackProgress(5_000, 60_000, 0, 1_000, 1_000), 0);
        rig.tick();
        assertEquals("0:05", rig.controls().played());

        rig.host.heard(3_500, 3_500_000_000L);
        rig.tick();

        assertEquals(7_500, rig.music.positionMs());
        assertEquals("0:07", rig.controls().played());
        assertEquals(0.125f, rig.controls().share(), 0.00001f);
        assertEquals(500, rig.view.getField("delayMs").getLong(rig.screen));
        assertTrue(rig.view.getField("keepsAwake").getBoolean(rig.screen));
    }

    @Test public void aStepRedrawsTheScreenAtItsAimBeforeTheNextTickOrReport() throws Exception {
        Rig rig = new Rig();
        rig.host.fixedTimeNs = 1_000_000_000L;
        rig.host.heard(1_000, 1_000_000_000L);
        rig.music.onProgress(new TrackProgress(5_000, 60_000, 0, 1_000, 1_000), 0);
        rig.tick();
        rig.music.onViewerWentElsewhere(false);
        rig.music.onAppOpened();
        assertTrue(rig.music.attach(new NowPlaying.Screen() {
            public void onMusicEnded() {}
            public void onTrackChanged() {
                try { rig.type.getMethod("refresh").invoke(rig.screen); }
                catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
            }
        }));

        rig.music.barAim().side(true, 0, 1_000);

        assertEquals("the sender's clock stays separate", 5_000, rig.music.positionMs());
        assertEquals("0:15", rig.controls().played());
        assertEquals(.25f, rig.controls().share(), .001f);
    }

    @Test public void aLocalClipAdvancesBetweenItsPlayersReports() throws Exception {
        Rig rig = new Rig();
        long fiveSecondsAgo = System.nanoTime() - 5_000_000_000L;
        rig.music.onProgress(new TrackProgress(5_000, 60_000, fiveSecondsAgo), fiveSecondsAgo);

        rig.tick();

        assertTrue("the local clock advances instead of retaining the last report",
                rig.music.positionMs() >= 10_000);
        assertTrue(rig.controls().share() >= 1f / 6);
        assertEquals(tv.mooncast.receiver.music.TrackTime.format(rig.music.positionMs()),
                rig.controls().played());
    }

    @Test public void aPausedLocalClipStaysStillAndLetsTheTelevisionSleep() throws Exception {
        Rig rig = new Rig();
        long fiveSecondsAgo = System.nanoTime() - 5_000_000_000L;
        rig.music.onProgress(new TrackProgress(5_000, 60_000, fiveSecondsAgo), fiveSecondsAgo);
        rig.music.onPlaybackState(TrackPlaybackState.PAUSED, fiveSecondsAgo);
        rig.playing = false;

        rig.tick();

        assertEquals(5_000, rig.music.positionMs());
        assertEquals("0:05", rig.controls().played());
        assertEquals("play", rig.controls().sign());
        assertFalse(rig.view.getField("keepsAwake").getBoolean(rig.screen));
    }

    @Test public void aHiddenScreenDoesNotKeepItsRefreshTimerRunning() throws Exception {
        Rig rig = new Rig();
        field(rig.screen, "visible", false);

        rig.tick();

        assertNull(rig.view.getField("pending").get(rig.screen));
    }

    private static final class Rig {
        final AndroidBoundaries runtime = new AndroidBoundaries(name ->
                name.startsWith("tv.mooncast.receiver.card.MusicScreenView")
                || name.equals("tv.mooncast.receiver.card.MusicCoverTurn")
                || name.startsWith("tv.mooncast.receiver.card.ArtworkBackground"))
                .replace("android.view.View", RecordingView.class)
                .replace("android.os.SystemClock", Clock.class)
                .replace("android.animation.ValueAnimator", Animators.class)
                .replace("android.os.Handler", AndroidBoundaries.Handler.class)
                .replace("android.os.Looper", AndroidBoundaries.Looper.class);
        final Class<?> type = runtime.loadClass("tv.mooncast.receiver.card.MusicScreenView");
        final Class<?> view = runtime.loadClass("android.view.View");
        final Object screen = allocate(type);
        final Host host = new Host();
        final NowPlaying<Bitmap> music = new NowPlaying<>(host, () -> false);
        boolean playing = true;

        Rig() throws Exception {
            Words.metrics = allocate(android.util.DisplayMetrics.class);
            Words.metrics.scaledDensity = 2;
            view.getField("resources").set(null, allocate(Words.class));
            field(screen, "music", music);
            field(screen, "playing", (BooleanSupplier) () -> playing);
            field(screen, "visible", true);
            field(screen, "device", "TV");
            field(screen, "transition", new MusicContentTransition<>());
            field(screen, "bar", new ScreenBar());
            field(screen, "artwork", runtime.loadClass(
                    "tv.mooncast.receiver.card.ArtworkBackground").getConstructor().newInstance());
            field(screen, "tick", (Runnable) () -> { });
            field(screen, "frame", (Runnable) () -> { });
            music.onSessionOpened("Sender");
            music.onSoundOpened();
            music.onTrackInfo(new TrackInfo("Track", "Artist", "Album"));
        }

        void tick() throws Exception {
            Method method = type.getDeclaredMethod("tick");
            method.setAccessible(true);
            method.invoke(screen);
        }

        MusicScreenDrawing.Controls controls() throws Exception {
            Field value = type.getDeclaredField("controls");
            value.setAccessible(true);
            return (MusicScreenDrawing.Controls) value.get(screen);
        }
    }

    /** Only framework methods are replaced; the screen and its clock execute unchanged. */
    public static class RecordingView {
        public static Resources resources;
        public boolean keepsAwake;
        public Runnable pending;
        public long delayMs;
        public java.util.Map<Runnable, Long> callbacks;
        public RecordingView(Context context, AttributeSet attributes) { }
        public Resources getResources() { return resources; }
        public void setFocusable(boolean focusable) { }
        public void setKeepScreenOn(boolean keep) { keepsAwake = keep; }
        public void setContentDescription(CharSequence description) { }
        public void invalidate() { }
        public boolean removeCallbacks(Runnable task) {
            if (callbacks != null) callbacks.remove(task);
            if (task != pending) return false;
            pending = null;
            return true;
        }
        public boolean postDelayed(Runnable task, long delay) {
            if (callbacks == null) callbacks = new java.util.IdentityHashMap<>();
            callbacks.put(task, delay);
            pending = task;
            delayMs = delay;
            return true;
        }
        public void postOnAnimation(Runnable task) { }
        public void onVisibilityAggregated(boolean shown) { }
        protected void onDetachedFromWindow() { }
        protected void onSizeChanged(int w, int h, int oldW, int oldH) { }
        protected void onDraw(Canvas canvas) { }
        public int getWidth() { return 1_920; }
        public int getHeight() { return 1_080; }
    }

    public static final class Clock {
        public static long uptimeMillis() { return 0; }
    }

    public static final class Animators {
        public static boolean areAnimatorsEnabled() { return false; }
    }

    public static final class Words extends Resources {
        static android.util.DisplayMetrics metrics;
        @Override public android.util.DisplayMetrics getDisplayMetrics() { return metrics; }
        private Words() { super(null, null, null); }
        @Override public String getString(int id) { return "word"; }
        @Override public String getString(int id, Object... arguments) { return "word"; }
    }

    private static final class Host implements MusicHost {
        final Object generation = new Object();
        Long fixedTimeNs;
        @Override public long nanoTime() {
            return fixedTimeNs == null ? System.nanoTime() : fixedTimeNs;
        }
        AudioPosition.Snapshot position;
        void heard(long samples, long nowNs) {
            position = new AudioPosition.Snapshot(samples, 1_000, nowNs, generation);
        }
        @Override public AudioPosition.Snapshot audioPosition() { return position; }
        @Override public void musicCommand(MusicCommand command,
                Consumer<MusicCommand.Result> completed) {
            completed.accept(MusicCommand.Result.ACKNOWLEDGED);
        }
        @Override public void openMusicScreen() { }
        @Override public void later(Runnable task, long delayMs) { }
        @Override public void onViewerSilenced(boolean silenced) { }
    }
}
