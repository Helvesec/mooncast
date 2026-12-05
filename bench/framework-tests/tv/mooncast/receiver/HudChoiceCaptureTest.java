package tv.mooncast.receiver;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Bundle;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.widget.ScrollView;
import java.io.File;
import java.io.FileOutputStream;
import java.time.Duration;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import tv.mooncast.receiver.media.HudFocus;
import tv.mooncast.receiver.media.HudPreviewTracks;

/** Captures only production views; run after the track-list and layout commits are reunited. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, application = Application.class, qualifiers = "fr-w960dp-h540dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class HudChoiceCaptureTest {
    public static final class Screen extends Activity {
        HudChoices choices;
        @Override protected void onCreate(Bundle saved) {
            setTheme(R.style.MirrorTheme);
            super.onCreate(saved);
            setContentView(R.layout.media_activity);
            View root = findViewById(R.id.media_root);
            new MediaHud(root);
            choices = new HudChoices(root, speed -> {});
            choices.attach(HudPreviewTracks.of());
        }
    }

    @Test public void eachListFitsAtOrdinaryAndDoubleFontSize() throws Exception {
        for (float font : new float[] {1, 2}) {
            RuntimeEnvironment.setFontScale(font);
            Screen screen = Robolectric.buildActivity(Screen.class).setup().get();
            frames(screen);
            HudFocus.Control[] controls = {HudFocus.Control.QUALITY, HudFocus.Control.AUDIO};
            String[] names = {"qualite", "audio"};
            java.lang.reflect.Field field = HudChoices.class.getDeclaredField("scroll");
            field.setAccessible(true);
            ScrollView scroll = (ScrollView) field.get(screen.choices);
            // The subtitles open their side panel (HudCaptionPanelTest), not this list.
            assertFalse(screen.choices.key(HudFocus.Control.SUBTITLES,
                    KeyEvent.KEYCODE_DPAD_CENTER, 0));
            assertEquals(View.GONE, scroll.getVisibility());
            for (int i = 0; i < controls.length; i++) {
                assertTrue(screen.choices.key(controls[i], KeyEvent.KEYCODE_DPAD_CENTER, 0));
                frames(screen);
                assertEquals(View.VISIBLE, scroll.getVisibility());
                assertTrue(scroll.getTop() >= 0);
                assertTrue(scroll.getBottom() <= 1080);
                assertTrue(scroll.getLeft() >= 0);
                assertTrue(scroll.getRight() <= 1920);
                capture(screen, "liste-" + names[i] + "-police-" + (int) font + ".png");
                screen.choices.close();
            }
            screen.finish();
        }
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
