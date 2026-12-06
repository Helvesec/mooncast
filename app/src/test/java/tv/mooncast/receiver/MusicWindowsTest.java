package tv.mooncast.receiver;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;

/**
 * How the cards of the music and of a sound are laid as windows of their own
 * (card/CardWindow), and how the music screen uses its own presentation view. The rules
 * are tested apart (CardLayersTest, CardFitTest, MusicScreenGeometryTest); here, the
 * Android lifecycle joints keep each presentation in its proper host.
 */
public class MusicWindowsTest {
    private static String source(String name) throws Exception {
        return new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/" + name + ".java").toPath()),
                StandardCharsets.UTF_8).replaceAll("\\s+", " ");
    }

    /**
     * Over the other apps, the card takes no key, stands in the corner of the design, and
     * none is laid without the permission; the card is the glass of its window.
     */
    @Test public void theCardsOverTheOtherAppsAreWindowsOfTheService() throws Exception {
        for (String name : new String[] {"MusicCardWindow", "SoundCardWindow"}) {
            String window = source(name);
            assertTrue(name, window.contains("if (!OverlayAccess.allowed(context)) {"));
            assertTrue(name, window.contains("card.dressForBubble();"));
            assertTrue(name, window.contains("CardWindow window = CardWindow.overApps(drawn, "
                    + "card, new CardWindow.Look( glass.corner(), "
                    + "1, false, \"MoonCast card\"), glass);"));
            assertTrue(name, window.contains(
                    "new CornerPlace(resources, window, card, changes); corner.place();"));
            assertTrue(name, window.contains("if (!window.show()) {"));
            assertTrue(name, window.contains("corner.leave();"));
            assertFalse(name, window.contains("FloatingCard"));
        }
    }

    /**
     * The corner of the design, 5 % from the left and 12 % from the bottom, taken again
     * at each change of the configuration once the card is laid, until it is taken away: laid
     * once, the card of a telephone that turned kept the place and the width of the screen it
     * was laid on.
     */
    @Test public void theCardsOverTheOtherAppsAreLaidAgainWhenTheScreenTurns() throws Exception {
        String corner = source("CornerPlace");
        assertTrue(corner.contains("window.placeFromCorner(cornerWidth(), left, "
                + "resources.getFraction(R.fraction.card_audio_bottom, 1, 1));"));
        assertTrue(corner.contains("int screen = resources.getDisplayMetrics().widthPixels;"));
        assertTrue(corner.contains("app.registerComponentCallbacks(this);"));
        assertTrue(corner.contains("followed.unregisterComponentCallbacks(this);"));
        assertTrue(corner.contains("@Override public void onConfigurationChanged(Configuration "
                + "changed) { if (followed != null) place(); }"));
        for (String name : new String[] {"MusicCardWindow", "SoundCardWindow"}) {
            String window = source(name);
            int placed = window.indexOf("corner.place();");
            int shown = window.indexOf("if (!window.show()) {");
            int followed = window.indexOf("corner.follow(context);");
            int stopped = window.indexOf("corner.stop();");
            int left = window.indexOf("corner.leave();");
            assertTrue(name, placed > 0 && followed > placed && shown > followed);
            assertTrue(name, stopped > shown && left > stopped);
            assertTrue(name, window.contains("if (!window.show()) { corner.stop();"));
        }
        assertTrue(source("MusicCardWindow").contains(
                "keys.close(); changes.close(); card.stopFollowing(); volumes.leave(card); corner.leave();"));
    }

    /**
     * The card over the other apps opens no keys of its own while a clip over the music is
     * heard alone, and opens or closes them as that changes: both sessions of keys open,
     * play/pause turned the sound of the session off instead of pausing the clip (bench,
     * 19 November 2026).
     */
    @Test public void theCardOverTheAppsTakesPlayPauseOnlyWhenTheMusicDoes() throws Exception {
        String window = source("MusicCardWindow");
        assertTrue(window.contains("if (music.takesPlayPause()) keys.open(); volumes.read(card);"));
        assertTrue(window.contains("@Override public void onTrackChanged() { if"
                + " (music.takesPlayPause()) keys.open(); else keys.close(); card.refresh(); }"));
        assertTrue(window.contains("music::onViewerKey, music::onViewerCommand, "
                + "() -> music.barAim().cancelSilence(\"ok\"), soundArrives)"));
        assertTrue(window.contains("card.follow(music, keys::refreshPlayback, false,"));
    }

    /**
     * The music content takes no key, stays current under another card and stops following its
     * service when the activity is destroyed. The service remains the playback owner.
     */
    @Test public void theScreenOfTheMusicDrawsContentWithoutTakingItsKeys() throws Exception {
        String screen = source("MusicActivity");
        assertTrue(screen.contains("private MusicScreenView card;"));
        assertTrue(source("card/MusicScreenView").contains("setFocusable(false);"));
        assertFalse("another card must not suspend the full-screen music view",
                screen.contains("card.setVisibility("));
        assertTrue(screen.contains("@Override protected void onDestroy() {"
                + " if (card != null) card.stopFollowing();"));
        assertTrue(screen.contains("if (resumed && attached && SilenceKeys.onScreen(keyCode))"));
        assertFalse(screen.contains("CardWindow.inActivity"));
        assertFalse(screen.contains("setScaleX"));
    }

    /**
     * The screen's content is in its activity; its artwork replaces only CardScene's
     * background, leaving the existing clock and logo on that scene.
     */
    @Test public void theScreenOfTheMusicAttachesItsOwnContentToTheExistingScene() throws Exception {
        String screen = source("MusicActivity");
        int made = screen.indexOf("@Override protected void onCreate(Bundle savedState) {");
        int started = screen.indexOf("@Override protected void onStart()", made);
        assertTrue(made > 0 && started > made);
        String onCreate = screen.substring(made, started);
        int inflated = onCreate.indexOf("setContentView(R.layout.music_activity);");
        int content = onCreate.indexOf("card = findViewById(R.id.music_content);");
        int scene = onCreate.indexOf("card.scene((CardScene) findViewById(R.id.music_scene));");
        assertTrue(onCreate, inflated >= 0 && content > inflated && scene > content);
        assertFalse("the old window cannot cover the new presentation", onCreate.contains("window.show()"));
        assertTrue(source("card/MusicScreenView").contains("scene.artworkBackground("));
    }

    /**
     * The card tells its face whether it shows a clip heard alone, which Back does not hide:
     * the face then says nothing of the remote the card holds.
     */
    @Test public void theCardTellsItsFaceWhetherItShowsAClip() throws Exception {
        String card = source("card/MusicCard");
        assertTrue(card, card.contains("music.durationMs(), marked, !music.takesPlayPause());"));
    }
}
