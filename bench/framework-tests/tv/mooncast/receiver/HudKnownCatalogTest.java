package tv.mooncast.receiver;

import static org.junit.Assert.*;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import tv.mooncast.receiver.media.KnownCatalogFixture;
import tv.mooncast.receiver.media.HudFocus;
import tv.mooncast.receiver.media.TelevisionTracks;

/** Empty and unknown catalogs have different words in the compiled French HUD. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, application = Application.class, qualifiers = "fr-w960dp-h540dp-land-xhdpi")
public final class HudKnownCatalogTest {
    public static final class Screen extends Activity {
        @Override protected void onCreate(Bundle saved) {
            setTheme(R.style.MirrorTheme);
            super.onCreate(saved);
            setContentView(R.layout.media_activity);
        }
    }

    @Test public void knownEmptyTypesReadAutoAndDisabledUntilTheVideoChanges() {
        Screen screen = Robolectric.buildActivity(Screen.class).setup().get();
        KnownCatalogFixture player = new KnownCatalogFixture();
        HudChoiceRows rows = new HudChoiceRows(screen.findViewById(R.id.media_root));
        rows.attach(player.tracks);
        TextView quality = screen.findViewById(R.id.media_hud_quality_words);
        TextView captions = screen.findViewById(R.id.media_hud_captions_words);
        TextView audio = screen.findViewById(R.id.media_hud_sound_words);
        assertEquals("", quality.getText().toString());
        assertEquals("", captions.getText().toString());
        player.empty(TelevisionTracks.Kind.SUBTITLES);
        assertEquals("Sous-titres · Désactivés", captions.getText().toString());
        assertEquals("", quality.getText().toString());
        player.empty(TelevisionTracks.Kind.QUALITY);
        assertEquals("Qualité · Auto", quality.getText().toString());
        assertEquals("", audio.getText().toString());
        assertFalse(player.tracks.hasChoices(TelevisionTracks.Kind.QUALITY));
        assertFalse(player.tracks.hasChoices(TelevisionTracks.Kind.SUBTITLES));
        player.nextVideo();
        assertEquals("", quality.getText().toString());
        assertEquals("", captions.getText().toString());
        player.empty(TelevisionTracks.Kind.SUBTITLES);
        player.detach();
        assertEquals("", captions.getText().toString());
    }
    @Test public void knownSilentVideoReadsAudioAutoWithoutOpeningAList() {
        for (float font : new float[] {1, 2}) {
            RuntimeEnvironment.setFontScale(font);
            Screen screen = Robolectric.buildActivity(Screen.class).setup().get();
            KnownCatalogFixture player = new KnownCatalogFixture();
            ViewGroup root = screen.findViewById(R.id.media_root);
            HudChoiceRows rows = new HudChoiceRows(root);
            HudChoices menus = new HudChoices(root, speed -> {});
            rows.attach(player.tracks);
            menus.attach(player.tracks);
            TextView audio = screen.findViewById(R.id.media_hud_sound_words);
            assertEquals("", audio.getText().toString());
            player.empty(TelevisionTracks.Kind.AUDIO);
            assertEquals("Audio · Auto", audio.getText().toString());
            assertFalse(player.tracks.hasChoices(TelevisionTracks.Kind.AUDIO));
            assertTrue(menus.key(HudFocus.Control.AUDIO, KeyEvent.KEYCODE_DPAD_CENTER, 0));
            ScrollView list = (ScrollView) root.getChildAt(root.getChildCount() - 1);
            assertEquals(View.GONE, list.getVisibility());
            assertFalse(menus.key(HudFocus.Control.AUDIO, KeyEvent.KEYCODE_DPAD_CENTER, 1));
            assertEquals(View.GONE, list.getVisibility());
            player.nextVideo();
            assertEquals("", audio.getText().toString());
            player.empty(TelevisionTracks.Kind.AUDIO);
            player.detach();
            assertEquals("", audio.getText().toString());
            screen.finish();
        }
    }

}
