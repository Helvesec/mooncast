package tv.mooncast.receiver.volume;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import java.time.Duration;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import tv.mooncast.receiver.R;

/** The column of the volume over the screen of a video, beside a panel of its HUD. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, application = Application.class, qualifiers = "w960dp-h540dp-land-xhdpi")
public final class VolumePanelClearTest {
    public static final class Screen extends Activity {
        @Override protected void onCreate(Bundle saved) {
            setTheme(R.style.MirrorTheme);
            super.onCreate(saved);
            setContentView(R.layout.media_activity);
        }
    }

    @Test public void theColumnIsNotDrawnOverAPanelOfTheHudAndComesBackAfterIt() {
        Screen screen = Robolectric.buildActivity(Screen.class).setup().get();
        VolumeView volume = screen.findViewById(R.id.volume);
        volume.onVolume(VolumeShown.of(-12));
        idle();
        assertEquals(View.VISIBLE, volume.getVisibility());
        assertTrue("against the right edge", volume.getLeft() > 1288);
        // A panel 280 dp wide, 36 dp from the right edge, 2 px a dp.
        volume.keepClearOfPanel(new VolumeRoom.Avoided(1920 - 72 - 560, 1920 - 72));
        idle();
        assertEquals(View.INVISIBLE, volume.getVisibility());
        // The card of a sound told meanwhile, far from it, does not bring it back.
        volume.keepClearOf(new VolumeRoom.Avoided(600, 900));
        volume.onVolume(VolumeShown.of(-6));
        idle();
        assertEquals(View.INVISIBLE, volume.getVisibility());
        volume.keepClearOfPanel(VolumeRoom.Avoided.NOTHING);
        idle();
        assertEquals(View.VISIBLE, volume.getVisibility());
        screen.finish();
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50));
    }
}
