package tv.mooncast.receiver;

import static org.junit.Assert.*;

import android.app.Application;
import android.view.KeyEvent;
import android.view.ViewGroup;
import android.widget.TextView;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import tv.mooncast.receiver.hud.HudPanelRow;
import tv.mooncast.receiver.media.ForcedCatalogFixture;
import tv.mooncast.receiver.media.HudFocus;
import tv.mooncast.receiver.media.TelevisionTracks;

/** The selected pill and the side panel use the same qualifier in compiled app resources. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, application = Application.class, qualifiers = "fr-w960dp-h540dp-land-xhdpi")
public final class HudForcedLabelsTest {
    @Test public void forcedTracksStayDistinctInTheFrenchPillAndPanel() {
        check(null, null, "Piste 1", "Piste 2 · Forcés");
        check("fr", "Français (SDH)", "Français (SDH)", "Français (SDH) · Forcés");
        check("fr", "Français (forcés)", "Français (forcés)", "Français (forcés)");
    }

    @Test @Config(qualifiers = "en-w960dp-h540dp-land-xhdpi")
    public void forcedTracksStayDistinctInTheEnglishPillAndPanel() {
        check("und", null, "Track 1", "Track 2 · Forced");
        check("en", "English - original", "English - original", "English - original · Forced");
        check("fr", "Français (forcés)", "French (forcés)", "French (forcés)");
    }

    private void check(String language, String name, String full, String forced) {
        HudKnownCatalogTest.Screen screen =
                Robolectric.buildActivity(HudKnownCatalogTest.Screen.class).setup().get();
        TelevisionTracks tracks = ForcedCatalogFixture.of(language, name);
        ViewGroup root = screen.findViewById(R.id.media_root);
        HudChoiceRows rows = new HudChoiceRows(root);
        HudCaptionPanel panel = new HudCaptionPanel(root);
        rows.attach(tracks);
        panel.attach(tracks);
        TextView pill = screen.findViewById(R.id.media_hud_captions_words);
        assertEquals(screen.getString(R.string.hud_captions, forced), pill.getText().toString());
        assertTrue(panel.key(HudFocus.Control.SUBTITLES, KeyEvent.KEYCODE_DPAD_CENTER, 0));
        List<HudPanelRow> listed = rows(panel);
        assertEquals(full, listed.get(1).label().toString());
        assertEquals(forced, listed.get(2).label().toString());
        screen.finish();
    }

    @SuppressWarnings("unchecked")
    private static List<HudPanelRow> rows(HudCaptionPanel panel) {
        try {
            java.lang.reflect.Field field = HudCaptionPanel.class.getDeclaredField("rows");
            field.setAccessible(true);
            return (List<HudPanelRow>) field.get(panel);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }
}
