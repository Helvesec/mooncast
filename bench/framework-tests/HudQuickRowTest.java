package tv.mooncast.receiver;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.time.Duration;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import tv.mooncast.receiver.media.Overlay;
import tv.mooncast.receiver.media.HudTracks;
import tv.mooncast.receiver.volume.VolumeShown;
import tv.mooncast.receiver.volume.VolumeView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/** The actual measured resource tree, including the font-size fallback and pictograms. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, application = Application.class, qualifiers = "w960dp-h540dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class HudQuickRowTest {
    public static final class Screen extends Activity {
        @Override protected void onCreate(Bundle saved) {
            setTheme(R.style.MirrorTheme);
            super.onCreate(saved);
            setContentView(R.layout.media_activity);
            new MediaHud(findViewById(R.id.media_root));
        }
    }

    @Test public void televisionChoicesShareOneRowAndKeepTheirPictograms() throws Exception {
        for (float font : new float[] {1, 2}) {
            Screen screen = screen(font);
            LinearLayout quick = screen.findViewById(R.id.media_hud_quick);
            assertEquals(LinearLayout.HORIZONTAL, quick.getOrientation());
            View first = quick.getChildAt(0);
            for (int i = 1; i < 3; i++) {
                assertEquals(first.getTop(), quick.getChildAt(i).getTop());
                assertTrue(quick.getChildAt(i).getLeft()
                        >= quick.getChildAt(i - 1).getRight());
            }
            assertWhole(screen);
            View volumeButton = screen.findViewById(R.id.volume_button);
            int[] at = new int[2];
            volumeButton.getLocationInWindow(at);
            View root = screen.findViewById(R.id.media_root);
            int[] rootAt = new int[2]; root.getLocationInWindow(rootAt);
            assertTrue("volume reached the measured play band",
                    at[1] + volumeButton.getHeight() <= rootAt[1] + root.getHeight()
                    - screen.findViewById(R.id.media_hud_band).getHeight()
                    - screen.getResources().getDimension(R.dimen.hud_band_spacing));
            float density = screen.getResources().getDisplayMetrics().density;
            if (font == 1) assertEquals(151,
                    screen.findViewById(R.id.media_hud_band).getHeight() / density, 1);
            capture(screen, "ligne-police-" + (int) font + ".png");
            screen.finish();
        }
    }

    @Test public void longChoicesAtLargeFontStackWithoutCuttingOrShrinkingTheWords()
            throws Exception {
        Screen screen = screen(2);
        words(screen, R.id.media_hud_sound_words, "Audio · Français · description sonore");
        words(screen, R.id.media_hud_captions_words,
                "Sous-titres · Français · description des sons");
        frames(screen);
        LinearLayout quick = screen.findViewById(R.id.media_hud_quick);
        assertEquals(LinearLayout.VERTICAL, quick.getOrientation());
        for (int i = 1; i < 3; i++) assertTrue(quick.getChildAt(i).getTop()
                >= quick.getChildAt(i - 1).getBottom());
        assertWhole(screen);
        capture(screen, "ligne-police-2-longue.png");
        screen.finish();
    }

    @Test public void theMeasuredHudKeepsTopCaptionsAwayUntilTheArrowIsRemoved() throws Exception {
        java.lang.reflect.Method scale = android.animation.ValueAnimator.class
                .getDeclaredMethod("setDurationScale", float.class);
        scale.setAccessible(true);
        scale.invoke(null, 1f);
        Screen screen = screen(1);
        MediaOverlays overlays = new MediaOverlays(screen.findViewById(R.id.media_root), speed -> {});
        frames(screen);
        CaptionView captions = screen.findViewById(R.id.media_captions);
        Field above = CaptionView.class.getDeclaredField("clearAbove");
        above.setAccessible(true);
        Constructor<Overlay> constructor = Overlay.class.getDeclaredConstructor(boolean.class,
                boolean.class, boolean.class, Overlay.Hud.class, boolean.class, boolean.class,
                String.class, String.class, int.class, String.class, boolean.class, HudTracks.class);
        constructor.setAccessible(true);
        Overlay full = constructor.newInstance(false, true, false, Overlay.Hud.FULL, false,
                false, "0:24", "1:00", 400, "Video title", true, HudTracks.UNKNOWN);
        Overlay hidden = constructor.newInstance(false, true, false, Overlay.Hud.HIDDEN, false,
                false, "0:24", "1:00", 400, "Video title", true, HudTracks.UNKNOWN);
        overlays.show(full);
        int room = 2 * screen.getResources().getDimensionPixelSize(R.dimen.hud_top_padding_vertical)
                + screen.getResources().getDimensionPixelSize(R.dimen.hud_icon_box);
        assertEquals("clear before the arrow's first frame", room, above.getInt(captions));
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(320));
        overlays.show(hidden);
        assertEquals("keep clear while the arrow starts leaving", room, above.getInt(captions));
        for (int i = 0; i < 20; i++) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
            boolean drawn = screen.findViewById(R.id.media_hud_controls).getVisibility()
                    == View.VISIBLE;
            assertEquals("top captions crossed the fading arrow", drawn ? room : 0,
                    above.getInt(captions));
        }
        assertEquals(0, above.getInt(captions));
        screen.finish();
    }


    @Test @Config(qualifiers = "fr-w960dp-h540dp-land-xhdpi")
    public void restackingAfterLayoutAlignsBothPlayButtons() throws Exception {
        Screen screen = restackingScreen();
        assertPlayAlignment(screen);
        longWords(screen);
        assertEquals(LinearLayout.VERTICAL,
                ((LinearLayout) screen.findViewById(R.id.media_hud_quick)).getOrientation());
        assertPlayAlignment(screen);
        shortWords(screen);
        assertEquals(LinearLayout.HORIZONTAL,
                ((LinearLayout) screen.findViewById(R.id.media_hud_quick)).getOrientation());
        assertPlayAlignment(screen);
        screen.finish();
    }

    @Test @Config(qualifiers = "fr-w960dp-h540dp-land-xhdpi")
    public void aVisibleVolumeColumnFollowsTheRestackedBand() throws Exception {
        Screen screen = restackingScreen();
        assertVolumeClear(screen);
        longWords(screen);
        assertVolumeClear(screen);
        shortWords(screen);
        assertVolumeClear(screen);
        screen.finish();
    }

    @Test @Config(qualifiers = "fr-w960dp-h540dp-land-xhdpi",
            shadows = DrawObserver.class)
    public void everyDrawOfAChangedBandAlignsTheButtonsVolumeAndTitle() throws Exception {
        for (float font : new float[] {1.5f, 2}) {
            org.robolectric.shadows.ShadowChoreographer.setPaused(true);
            org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
            Screen screen = screen(font);
            ((VolumeView) screen.findViewById(R.id.volume)).onVolume(VolumeShown.of(-12));
            screen.findViewById(R.id.media_hud_minimal).setVisibility(View.VISIBLE);
            TextView title = screen.findViewById(R.id.media_hud_title);
            title.setText("Un titre qui reste au-dessus des commandes de la vidéo");
            title.setVisibility(View.VISIBLE);
            idleFrames();
            int[] drawn = {0};
            DrawObserver.inspect = () -> {
                drawn[0]++;
                assertPlayAlignment(screen);
                assertVolumeClear(screen);
                View heading = screen.findViewById(R.id.media_hud_heading);
                View band = screen.findViewById(R.id.media_hud_band);
                int[] headingAt = new int[2], bandAt = new int[2];
                heading.getLocationInWindow(headingAt);
                band.getLocationInWindow(bandAt);
                float gap = screen.getResources().getDimension(R.dimen.hud_title_above_captions);
                assertEquals("title kept the previous band for a painted frame",
                        bandAt[1] - gap, headingAt[1] + heading.getHeight(), 1);
            };
            int before = drawn[0];
            longWords(screen);
            assertEquals(LinearLayout.VERTICAL,
                    ((LinearLayout) screen.findViewById(R.id.media_hud_quick)).getOrientation());
            assertTrue("the growing band must actually draw", drawn[0] > before);
            before = drawn[0];
            shortWords(screen);
            assertEquals(LinearLayout.HORIZONTAL,
                    ((LinearLayout) screen.findViewById(R.id.media_hud_quick)).getOrientation());
            assertTrue("the shrinking band must actually draw", drawn[0] > before);
            DrawObserver.inspect = null;
            screen.finish();
        }
    }

    /** MediaActivity keeps its screen when a telephone turns (its manifest configChanges). */
    @Test @Config(qualifiers = "fr-w360dp-h780dp-port-xhdpi")
    public void aTelephoneTurnedOnItsSideGivesTheChoicesTheHeightOfOneRow() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        android.content.pm.ActivityInfo info = new android.content.pm.ActivityInfo();
        info.name = Screen.class.getName();
        info.packageName = app.getPackageName();
        info.applicationInfo = app.getApplicationInfo();
        info.configChanges = android.content.pm.ActivityInfo.CONFIG_KEYBOARD
                | android.content.pm.ActivityInfo.CONFIG_KEYBOARD_HIDDEN
                | android.content.pm.ActivityInfo.CONFIG_NAVIGATION
                | android.content.pm.ActivityInfo.CONFIG_ORIENTATION
                | android.content.pm.ActivityInfo.CONFIG_SCREEN_LAYOUT
                | android.content.pm.ActivityInfo.CONFIG_SCREEN_SIZE
                | android.content.pm.ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE
                | android.content.pm.ActivityInfo.CONFIG_UI_MODE;
        shadowOf(app.getPackageManager()).addOrUpdateActivity(info);
        RuntimeEnvironment.setFontScale(1);
        org.robolectric.android.controller.ActivityController<Screen> controller =
                Robolectric.buildActivity(Screen.class).setup();
        Screen screen = controller.get();
        View controls = screen.findViewById(R.id.media_hud_controls);
        controls.setVisibility(View.VISIBLE);
        controls.setAlpha(1);
        shortWords(screen);
        LinearLayout quick = screen.findViewById(R.id.media_hud_quick);
        assertEquals(LinearLayout.VERTICAL, quick.getOrientation());
        View pill = quick.getChildAt(0);
        assertTrue("an upright stack holds its three choices", quick.getHeight() > 2 * pill.getHeight());

        RuntimeEnvironment.setQualifiers("fr-w780dp-h360dp-land-xhdpi");
        controller.configurationChange();
        assertSame("the screen is kept when it turns", screen, controller.get());
        View decor = screen.getWindow().getDecorView();
        Object viewRoot = decor.getClass().getMethod("getViewRootImpl").invoke(decor);
        ((org.robolectric.shadows.ShadowViewRootImpl)
                org.robolectric.shadow.api.Shadow.extract(viewRoot)).callDispatchResized();
        idleFrames();
        float density = screen.getResources().getDisplayMetrics().density;
        assertEquals(780, screen.findViewById(R.id.media_root).getWidth() / density, 1);
        assertEquals(LinearLayout.HORIZONTAL, quick.getOrientation());
        assertEquals("the choices kept the upright stack's height",
                pill.getHeight(), quick.getHeight());
        assertEquals(151, screen.findViewById(R.id.media_hud_band).getHeight() / density, 1);
        screen.finish();
    }

    /** Reads a traversal only after all of Android's pre-draw callbacks accepted it. */
    @org.robolectric.annotation.Implements(android.view.ViewTreeObserver.class)
    public static final class DrawObserver {
        @org.robolectric.annotation.RealObject android.view.ViewTreeObserver observer;
        static Runnable inspect;

        @org.robolectric.annotation.Implementation
        protected boolean dispatchOnPreDraw() {
            boolean cancelled = org.robolectric.shadow.api.Shadow.directlyOn(observer,
                    android.view.ViewTreeObserver.class, "dispatchOnPreDraw");
            if (!cancelled && inspect != null) inspect.run();
            return cancelled;
        }
    }

    private static Screen restackingScreen() {
        org.robolectric.shadows.ShadowChoreographer.setPaused(true);
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
        Screen screen = screen(2);
        ((VolumeView) screen.findViewById(R.id.volume)).onVolume(VolumeShown.of(-12));
        screen.findViewById(R.id.media_hud_minimal).setVisibility(View.VISIBLE);
        idleFrames();
        return screen;
    }

    private static void longWords(Screen screen) {
        words(screen, R.id.media_hud_sound_words, "Audio · Français · description sonore");
        words(screen, R.id.media_hud_captions_words,
                "Sous-titres · Français · description des sons");
        idleFrames();
    }

    private static void shortWords(Screen screen) {
        words(screen, R.id.media_hud_sound_words, "Audio · Français");
        words(screen, R.id.media_hud_captions_words, "Sous-titres · Désactivés");
        idleFrames();
    }

    // Only Android's scheduled traversals: an extra forced measure would conceal a lost request.
    private static void idleFrames() {
        for (int i = 0; i < 12; i++) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
        }
    }

    private static void assertPlayAlignment(Screen screen) {
        View full = screen.findViewById(R.id.media_hud_play);
        View small = screen.findViewById(R.id.media_hud_minimal_play);
        assertEquals("the minimal button kept the previous band", centreY(full), centreY(small), 1);
    }

    private static float centreY(View view) {
        int[] at = new int[2];
        view.getLocationInWindow(at);
        return at[1] + view.getHeight() / 2f;
    }

    private static void assertVolumeClear(Screen screen) {
        View volume = screen.findViewById(R.id.volume);
        assertEquals(View.VISIBLE, volume.getVisibility());
        View button = screen.findViewById(R.id.volume_button);
        View band = screen.findViewById(R.id.media_hud_band);
        int[] at = new int[2], bandAt = new int[2];
        button.getLocationInWindow(at);
        band.getLocationInWindow(bandAt);
        float gap = screen.getResources().getDimension(R.dimen.hud_band_spacing);
        assertTrue("volume kept its old clearance: " + (bandAt[1] - at[1] - button.getHeight()),
                at[1] + button.getHeight() <= bandAt[1] - gap + 1);
    }

    private static Screen screen(float font) {
        RuntimeEnvironment.setFontScale(font);
        Screen screen = Robolectric.buildActivity(Screen.class).setup().get();
        View controls = screen.findViewById(R.id.media_hud_controls);
        controls.setVisibility(View.VISIBLE);
        controls.setAlpha(1);
        View shade = screen.findViewById(R.id.media_hud_shade);
        shade.setVisibility(View.VISIBLE);
        shade.setAlpha(1);
        words(screen, R.id.media_hud_quality_words, "Qualité · Auto");
        words(screen, R.id.media_hud_sound_words, "Audio · Français");
        words(screen, R.id.media_hud_captions_words, "Sous-titres · Désactivés");
        words(screen, R.id.media_times_played, "0:24");
        words(screen, R.id.media_times_length, "1:00");
        frames(screen);
        return screen;
    }

    private static void words(Screen screen, int id, String text) {
        ((TextView) screen.findViewById(id)).setText(text);
    }

    private static void frames(Screen screen) {
        View root = screen.findViewById(R.id.media_root);
        for (int i = 0; i < 6; i++) {
            root.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, 1920, 1080);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(40));
        }
    }

    private static void assertWhole(Screen screen) {
        for (int id : new int[] {R.id.media_hud_quality_words, R.id.media_hud_sound_words,
                R.id.media_hud_captions_words}) {
            TextView text = screen.findViewById(id);
            assertNotNull(text.getLayout());
            assertEquals(0, text.getLayout().getEllipsisCount(0));
            assertTrue(text.getLayout().getHeight() <= text.getHeight());
            assertEquals(screen.getResources().getDimension(R.dimen.hud_quick_text_size),
                    text.getTextSize(), .01);
        }
    }

    private static void capture(Screen screen, String name) throws Exception {
        String directory = System.getenv("MOONCAST_HUD_CAPTURE_DIR");
        if (directory == null) return;
        File folder = new File(directory);
        assertTrue(folder.isDirectory() || folder.mkdirs());
        Bitmap image = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888);
        screen.findViewById(R.id.media_root).draw(new Canvas(image));
        try (FileOutputStream stream = new FileOutputStream(new File(folder, name))) {
            assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, stream));
        }
        image.recycle();
    }
}
