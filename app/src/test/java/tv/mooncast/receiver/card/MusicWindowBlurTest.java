package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.Test;
import tv.mooncast.receiver.AndroidBoundaries;

public final class MusicWindowBlurTest {
    @Test public void theVisualRadiusScalesWithTheTelevision() {
        assertEquals(45, MusicWindowBlur.radiusAt(1920));
        assertEquals(30, MusicWindowBlur.radiusAt(1280));
        assertEquals(90, MusicWindowBlur.radiusAt(3840));
    }

    @Test public void android11KeepsItsSmokedSurfaceWithoutAskingAnyNewApi() {
        List<Boolean> drawn = new ArrayList<>();
        MusicWindowBlur blur = new MusicWindowBlur(null, drawn::add, 45);
        blur.open();
        blur.open();
        blur.close();
        assertEquals(List.of(false), drawn);
    }

    @Test public void availableBlurSetsItsRadiusBeforeTheFirstTranslucentDraw() {
        Platform platform = new Platform(true);
        List<Boolean> drawn = new ArrayList<>();
        MusicWindowBlur blur = new MusicWindowBlur(platform, enabled -> {
            assertEquals(enabled ? 45 : 0, platform.radius);
            drawn.add(enabled);
        }, 45);
        blur.open();
        assertEquals(List.of(true), drawn);
        assertEquals(1, platform.followed);
        assertEquals(45, platform.radius);
    }

    @Test public void liveChangesKeepOneSubscriptionAndUpdateTheSameSurface() {
        Platform platform = new Platform(false);
        List<Boolean> drawn = new ArrayList<>();
        MusicWindowBlur blur = new MusicWindowBlur(platform, drawn::add, 45);
        blur.open();
        Consumer<Boolean> listener = platform.listener;
        assertEquals(0, platform.radius);
        listener.accept(true);
        assertEquals(45, platform.radius);
        listener.accept(false);
        assertEquals(0, platform.radius);
        listener.accept(true);
        assertEquals(List.of(false, true, false, true), drawn);
        assertSame(listener, platform.listener);
        assertEquals(1, platform.followed);
    }

    @Test public void closingRemovesTheListenerAndIgnoresItsQueuedCallbacks() {
        Platform platform = new Platform(true);
        List<Boolean> drawn = new ArrayList<>();
        MusicWindowBlur blur = new MusicWindowBlur(platform, drawn::add, 45);
        blur.open();
        Consumer<Boolean> pending = platform.listener;
        blur.close();
        blur.close();
        assertEquals(1, platform.unfollowed);
        assertSame(pending, platform.removed);
        assertEquals(0, platform.radius);
        int calls = platform.radiusCalls;
        pending.accept(true);
        blur.open();
        assertEquals(calls, platform.radiusCalls);
        assertEquals(1, platform.followed);
        assertEquals(List.of(true), drawn);
    }

    @Test public void delegatedFramesStayClearAcrossBlurChangesAndRestoreTheLatestCapability()
            throws Exception {
        Platform platform = new Platform(true);
        List<Boolean> drawn = new ArrayList<>();
        MusicWindowBlur blur = new MusicWindowBlur(platform, drawn::add, 45);
        var drawFrame = MusicWindowBlur.class.getDeclaredMethod("drawFrame", boolean.class);
        drawFrame.invoke(blur, false);
        blur.open();
        assertEquals(List.of(false), drawn);
        assertEquals(0, platform.radius);
        platform.listener.accept(false);
        platform.listener.accept(true);
        assertEquals(0, platform.radius);
        drawFrame.invoke(blur, true);
        assertEquals(45, platform.radius);
        assertTrue(drawn.get(drawn.size() - 1));
        drawFrame.invoke(blur, false);
        assertEquals(0, platform.radius);
        platform.listener.accept(false);
        drawFrame.invoke(blur, true);
        assertEquals(0, platform.radius);
        assertFalse(drawn.get(drawn.size() - 1));
        assertEquals(1, platform.followed);
    }

    @Test public void anUnavailableRadiusOrListenerFallsBackWithoutClosingTheCard() {
        for (boolean listenerFails : new boolean[] {false, true}) {
            Platform platform = new Platform(true);
            platform.radiusFails = !listenerFails;
            platform.followFails = listenerFails;
            List<Boolean> drawn = new ArrayList<>();
            MusicWindowBlur blur = new MusicWindowBlur(platform, drawn::add, 45);
            blur.open();
            assertFalse(drawn.get(drawn.size() - 1));
            assertEquals(0, platform.radius);
            if (listenerFails) {
                assertEquals(1, platform.unfollowed);
                int changes = drawn.size();
                platform.listener.accept(true);
                assertEquals(changes, drawn.size());
            }
            blur.close();
        }
    }

    @Test public void liveCapabilityChangesRedrawTheSameBackgroundOnlyWhenItsModeChanges()
            throws Exception {
        AndroidBoundaries runtime = new AndroidBoundaries(name ->
                name.equals("tv.mooncast.receiver.card.MusicCardGlassDrawable"))
                .replace("android.graphics.drawable.Drawable", RecordingDrawable.class);
        Class<?> type = runtime.loadClass("tv.mooncast.receiver.card.MusicCardGlassDrawable");
        // Exercise capability notifications without constructing Android's drawing objects.
        // AndroidMusicPenReuseTest executes the drawing adapter with recording boundaries.
        Object background = AndroidBoundaries.allocate(type);
        java.lang.reflect.Field mode = type.getDeclaredField("blurred");
        mode.setAccessible(true);
        java.lang.reflect.Method changed = type.getMethod("blurred", boolean.class);
        changed.invoke(background, false);
        assertEquals(0, type.getField("invalidations").getInt(background));
        changed.invoke(background, true);
        assertTrue(mode.getBoolean(background));
        assertEquals(1, type.getField("invalidations").getInt(background));
        changed.invoke(background, true);
        assertEquals(1, type.getField("invalidations").getInt(background));
        changed.invoke(background, false);
        assertFalse(mode.getBoolean(background));
        assertEquals(2, type.getField("invalidations").getInt(background));
    }

    @Test public void onlyMusicOverlaysUseTheDirectApiAndKeepTheBackgroundOutline()
            throws Exception {
        String made = CardSource.body("CardWindowSurface", "CardWindowSurface(");
        assertTrue(made.contains("ownGlass instanceof MusicCardGlassDrawable"));
        assertTrue(made.contains("if (Build.VERSION.SDK_INT >= 31) "
                + "platform = new MusicWindowBlurApi31(window, windows)"));
        assertTrue(made.contains("ownGlass == null && WindowBlur.enabled(windows)"));
        assertTrue(made.contains("new MusicWindowBlur(platform, music::blurred, radius)"));
        assertTrue(CardSource.body("CardWindowSurface", "void open(")
                .contains("if (musicBlur != null) musicBlur.open()"));
        assertTrue(CardSource.body("CardWindowSurface", "void close(")
                .contains("if (musicBlur != null) musicBlur.close()"));
        assertTrue(CardSource.body("CardWindow", "public boolean show(")
                .contains("surface.open()"));
        assertTrue(CardSource.body("CardWindow", "public void close(")
                .contains("surface.close()"));
        String outline = CardSource.body("MusicCardGlassDrawable", "public void getOutline(");
        assertTrue(outline.contains("outline.setRoundRect(getBounds(), corner() * scale)"));
        String changed = CardSource.body("MusicCardGlassDrawable", "public void blurred(");
        assertTrue(changed.contains("invalidateSelf()"));
        assertFalse(changed.contains("new "));
    }

    public static class RecordingDrawable {
        public int invalidations;
        public void invalidateSelf() { invalidations++; }
    }

    private static final class Platform implements MusicWindowBlur.Platform {
        boolean enabled, radiusFails, followFails;
        int radius, radiusCalls, followed, unfollowed;
        Consumer<Boolean> listener, removed;
        Platform(boolean enabled) { this.enabled = enabled; }
        @Override public boolean enabled() { return enabled; }
        @Override public void radius(int pixels) {
            radiusCalls++;
            if (radiusFails && pixels > 0) throw new IllegalStateException("unavailable");
            radius = pixels;
        }
        @Override public void follow(Consumer<Boolean> listener) {
            this.listener = listener;
            followed++;
            if (followFails) throw new IllegalStateException("unavailable");
        }
        @Override public void unfollow(Consumer<Boolean> listener) {
            removed = listener;
            unfollowed++;
        }
    }
}
