package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

/**
 * What the layout of the media screen owes its viewer and no test of the rules can hold:
 * that a sound without pictures shows on it as its card in the scene of MoonCast, and that
 * the signs of a wait and the message of the network are seen over any picture. The values
 * are read from the resource files as they are in the sources: the test runs from the
 * directory of the app module. What the screen then looks like is the proof of a trial on
 * the bench.
 */
public class MediaLayoutTest {
    private static String source(String file) throws Exception {
        return new String(Files.readAllBytes(new File("src/main/res/" + file).toPath()),
                StandardCharsets.UTF_8);
    }

    /** A source of the app that is no resource: its manifest, a class. */
    private static String code(String file) throws Exception {
        return new String(Files.readAllBytes(new File("src/main/" + file).toPath()),
                StandardCharsets.UTF_8);
    }

    /** What the view with {@code id} is given for {@code name} in a layout. */
    private static String given(String layout, String id, String name) throws Exception {
        Matcher view = Pattern.compile("<[A-Za-z.]+\\s[^<>]*android:id=\"@\\+id/" + id
                + "\"[^<>]*>").matcher(source("layout/" + layout));
        assertTrue("no view " + id + " in " + layout, view.find());
        Matcher value = Pattern.compile("android:" + name + "=\"([^\"]+)\"")
                .matcher(view.group());
        assertTrue(id + " has no " + name, value.find());
        return value.group(1);
    }

    /**
     * A sound without pictures whose card is not laid over the other apps shows on its
     * screen as the music does: the scene of MoonCast, and the card of the sound in its
     * middle (the full-screen card rule). The black screen of before, its note, its words
     * in Roboto and its white bar, is gone.
     */
    @Test public void aSoundOnItsScreenIsItsCardInTheMiddleOfTheScene() throws Exception {
        String layout = source("layout/media_activity.xml");
        Matcher sound = Pattern.compile("<FrameLayout\\s+android:id=\"@\\+id/media_sound\""
                + "[^<>]*>\\s*<tv\\.mooncast\\.receiver\\.card\\.CardScene[^<>]*/>\\s*"
                + "<include\\s+android:id=\"@\\+id/media_sound_card\"\\s+"
                + "layout=\"@layout/music_card\"").matcher(layout);
        assertTrue("the screen of a sound is not the scene with its card", sound.find());
        assertEquals("center", given("media_activity.xml", "media_sound_card", "layout_gravity"));
        assertFalse(layout.contains("media_bar"));
        assertFalse(layout.contains("media_sound_title"));
        String screen = code("java/tv/mooncast/receiver/MediaActivity.java");
        assertTrue(screen.contains("new CentredCard(soundView, overlays.soundCard(),"));
    }

    /**
     * The screen kept between two videos of a sender is black over the last picture of the one
     * before, which the surface keeps: a view of its own over the surface and the photo, under
     * the scene of a sound, the HUD and the ring, drawn when what is laid over the video says
     * so and gone with everything else.
     */
    @Test public void blackCoversThePictureBeforeUnderTheRingAndTheHud() throws Exception {
        String layout = source("layout/media_activity.xml");
        int surface = layout.indexOf("@+id/media_surface");
        int photo = layout.indexOf("@+id/media_photo");
        int curtain = layout.indexOf("@+id/media_curtain");
        int sound = layout.indexOf("@+id/media_sound\"");
        int hud = layout.indexOf("<include layout=\"@layout/media_hud\" />");
        int ring = layout.indexOf("@+id/media_waiting\"");
        assertTrue(surface >= 0 && photo > surface && curtain > photo && sound > curtain
                && hud > sound && ring > hud);
        assertEquals("@android:color/black", given("media_activity.xml", "media_curtain",
                "background"));
        assertEquals("gone", given("media_activity.xml", "media_curtain", "visibility"));
        assertEquals("match_parent", given("media_activity.xml", "media_curtain",
                "layout_width"));
        String overlays = code("java/tv/mooncast/receiver/MediaOverlays.java");
        assertTrue(overlays.contains(
                "curtain.setVisibility(shown.covered ? View.VISIBLE : View.GONE);"));
        assertTrue(overlays.contains("void clear() {\n        choices.close();\n        curtain.setVisibility(View.GONE);"));
    }

    /**
     * The sign of a wait is the thin ring of the design in a pill of glass, in the middle
     * (state 21, .loader-wrap, the design): over a picture nothing is blurred, and
     * the glass takes its plain fill, opaque enough to be seen over any picture.
     */
    @Test public void theSignOfAWaitIsTheThinRingInAPillOfGlass() throws Exception {
        assertTrue(source("layout/media_activity.xml").contains(
                "<tv.mooncast.receiver.card.GlassPill\n        android:id=\"@+id/media_waiting\""));
        assertEquals("center", given("media_activity.xml", "media_waiting", "layout_gravity"));
        assertEquals("@dimen/card_ring_small_size",
                given("media_activity.xml", "media_waiting_ring", "layout_width"));
        String overlays = code("java/tv/mooncast/receiver/MediaOverlays.java");
        assertTrue(overlays.contains("waiting.glaze(resources.getDimension(R.dimen.card_corner))"));
        assertTrue(overlays.contains("ThinRingDrawable ring = ThinRingDrawable.small(resources)"));
        assertTrue(code("java/tv/mooncast/receiver/card/GlassPill.java")
                .contains("glass.setFill(CardGlass.Fill.PLAIN)"));
        Matcher start = Pattern.compile("<color name=\"card_glass_start\">#([0-9A-F]{2})")
                .matcher(source("values/card.xml"));
        assertTrue(start.find());
        assertTrue("the picture shows through it", Integer.parseInt(start.group(1), 16) >= 0xE0);
    }

    /**
     * A video that played and waits for data shows the small thin ring in a dark disc at the
     * bottom left (state 26, .quiet-loader, the design), with the values the
     * matter gives it; when it shows is the rule of {@link tv.mooncast.receiver.media.Overlay}.
     * At the left written from right to left as well: the screen moves it to the right, which
     * from the start, then the right, took it off the screen.
     */
    @Test public void aWaitInTheCourseOfAVideoIsTheSmallRingInADarkDisc() throws Exception {
        assertEquals("bottom|left",
                given("media_activity.xml", "media_wait_disc", "layout_gravity"));
        assertTrue(source("layout/media_activity.xml").contains(
                "tools:ignore=\"RtlHardcoded\""));
        assertEquals("@drawable/media_wait_disc",
                given("media_activity.xml", "media_wait_disc", "background"));
        assertEquals("@dimen/card_wait_disc_padding",
                given("media_activity.xml", "media_wait_disc", "padding"));
        assertEquals("@dimen/card_ring_small_size",
                given("media_activity.xml", "media_wait_disc_ring", "layout_width"));
        assertTrue(source("drawable/media_wait_disc.xml")
                .contains("android:color=\"@color/card_wait_disc\""));
        assertTrue(source("values/card.xml")
                .contains("<color name=\"card_wait_disc\">#7007111A</color>"));
    }

    /**
     * While the network of the video is lost and waited for, the message of the design
     * stands in glass at the bottom, in place of the ring (state 27), in both languages; the
     * screen keeps its glass 9 % of the height above the bottom.
     */
    @Test public void theMessageOfTheNetworkTakesThePlaceOfTheRingAtTheBottom()
            throws Exception {
        assertEquals("bottom|center_horizontal",
                given("media_activity.xml", "media_network", "layout_gravity"));
        assertEquals("@drawable/card_wifi", Pattern.compile(
                "android:src=\"(@drawable/card_wifi)\"").matcher(
                source("layout/media_activity.xml")).results().findFirst().get().group(1));
        assertEquals("@string/media_network_title",
                given("media_activity.xml", "media_network_title", "text"));
        assertEquals("@string/media_network_sentence",
                given("media_activity.xml", "media_network_sentence", "text"));
        String french = source("values-fr/strings.xml");
        assertTrue(french.contains(
                "<string name=\"media_network_title\">Connexion interrompue</string>"));
        assertTrue(french.contains("<string name=\"media_network_sentence\">"
                + "La lecture reprendra au retour du réseau.</string>"));
        String english = source("values/strings.xml");
        assertTrue(english.contains("<string name=\"media_network_title\">"));
        assertTrue(english.contains("<string name=\"media_network_sentence\">"));
    }

    /**
     * Before the first picture of a session, the mirror screen says that it connects to the
     * device, after half a second, in the pill of a wait (state 17).
     */
    @Test public void theMirrorScreenSaysThatItConnectsUntilItsFirstPicture()
            throws Exception {
        assertEquals("@string/mirror_connecting",
                given("mirror_activity.xml", "mirror_connecting_words", "text"));
        assertEquals("@dimen/card_wait_size",
                given("mirror_activity.xml", "mirror_connecting_words", "textSize"));
        assertEquals("@dimen/card_ring_small_size",
                given("mirror_activity.xml", "mirror_connecting_ring", "layout_width"));
        String screen = code("java/tv/mooncast/receiver/MirrorActivity.java");
        assertTrue(screen.contains("new CardMotion(resources).appearAfterWait(connecting)"));
        assertTrue(screen.contains("firstPicture.copied(FirstPicture.Copy.of(result))"));
        assertTrue(source("values-fr/strings.xml").contains(
                "<string name=\"mirror_connecting\">Connexion à votre appareil…</string>"));
        assertTrue(source("values/strings.xml").contains("<string name=\"mirror_connecting\">"));
    }

    /**
     * The media screen says in the manifest that it deals with a turn of the screen
     * itself, so Android does not make it anew, which would take the video off it. The
     * glass of the card of a sound takes its width from the screen: it is given it again
     * when the screen is told of the turn.
     */
    @Test public void theScreenGivesItsSizesAgainWhenItIsTurned() throws Exception {
        Matcher screen = Pattern.compile(
                "<activity\\s[^<>]*android:name=\"\\.MediaActivity\"[^<>]*>")
                .matcher(code("AndroidManifest.xml"));
        assertTrue("no media screen in the manifest", screen.find());
        Matcher itself = Pattern.compile("android:configChanges=\"([^\"]+)\"")
                .matcher(screen.group());
        assertTrue("the media screen is made anew when it is turned", itself.find()
                && itself.group(1).contains("orientation")
                && itself.group(1).contains("screenSize"));
        String told = code("java/tv/mooncast/receiver/MediaActivity.java");
        assertTrue("the screen is not told of a turn", told.contains(
                "void onConfigurationChanged(") && told.contains("soundCard.placeGlass()"));
    }

    /**
     * The screen of a sound does what it is told of another card of the app: its card goes
     * with the move of the cards and comes back the same way, and is set at once when it is
     * not in sight, as when the screen attaches. Read from its source, as the system alone
     * runs it.
     */
    @Test public void theScreenOfASoundMovesItsCardAsItIsTold() throws Exception {
        String screen = code("java/tv/mooncast/receiver/MediaActivity.java")
                .replaceAll("\\s+", " ");
        assertTrue(screen, screen.contains("@Override public void onOtherCard(boolean up) {"
                + " if (soundView.getVisibility() != View.VISIBLE) { placeSoundCard(up);"
                + " return; } if (soundCardMove != null) soundCardMove.cancel();"
                + " View card = overlays.soundCard();"
                + " soundCardMove = up ? motion.leave(card, null) : motion.enter(card); }"));
        assertTrue(screen.contains("private void placeSoundCard(boolean gone) {"
                + " if (soundCardMove != null) soundCardMove.cancel(); soundCardMove = null;"
                + " View card = overlays.soundCard(); card.setAlpha(gone ? 0 : 1);"
                + " card.setTranslationY(0); }"));
        assertTrue(screen.contains("placeSoundCard(false); if (!presenter.attach(this)) {"));
    }

    /**
     * Back leaves the app from whatever the screen shows: the HUD of a video goes first, then
     * the screen, attached no more, asks for the end of all that plays. It neither asks for
     * the launcher nor goes behind: on a Philips television the launcher asked for was the
     * choice of the app of the home screen, and the screen was never stopped (20 November
     * 2026). The closing window's callbacks are exercised by BackDuringMusicReturnTest.
     */
    @Test public void backOnTheClipOverTheMusicLeavesTheAppOnceNoHudIsUp() throws Exception {
        String screen = code("java/tv/mooncast/receiver/MediaActivity.java")
                .replaceAll("\\s+", " ");
        int back = screen.indexOf("@Override public void onBackPressed() {");
        assertTrue("no Back of its own", back >= 0);
        String body = screen.substring(back, screen.indexOf("/**", back));
        assertTrue(body, body.contains("if (!attached) { if (!leaveReturnedMusic())"
                + " super.onBackPressed(); return; }"));
        assertTrue(body, body.contains("ViewerCommand hide = showsVideo"
                + " && !presenter.keepsScreen() ? remote.back() : null;"));
        assertTrue(body, body.contains("presenter.onViewer(hide);"
                + " overlays.focus(remote.focused()); return; }"));
        assertTrue(body, body.contains("return; } attached = false;"
                + " backOnMusicReturn = null; backLeaving = false;"
                + " SessionExit.withBack(this, service); }"));
        assertFalse("the launcher is asked for", screen.contains("CATEGORY_HOME"));
        assertFalse("the screen goes behind", screen.contains("moveTaskToBack"));
        assertTrue(screen.contains("takenByDevice = stopped(ScreenStop.of(endedByMedia, closing,"
                + " viewerLeaving), closing);"));
        assertTrue(screen.contains("private boolean stopped(ScreenStop why, boolean closing) {"
                + " attached = false;"));
        assertTrue(code("java/tv/mooncast/receiver/AppHomeTask.java").replaceAll("\\s+", " ")
                .contains("if (base != null && MainActivity.class.getName()"
                + ".equals(base.getClassName())) { task.finishAndRemoveTask(); return true; }"));
    }

    /**
     * The screen kept between two videos and left by its viewer, with Home, closes as
     * it is left: under a screen laid over it that lets it be seen, the card of the app or a
     * panel of the device, Android never stops it, and it came back in front, black and
     * attached to nothing, once that screen was gone. Read from its source, as the system
     * alone runs it.
     */
    @Test public void theScreenKeptBetweenTwoVideosClosesAsItsViewerLeavesIt() throws Exception {
        String screen = code("java/tv/mooncast/receiver/MediaActivity.java")
                .replaceAll("\\s+", " ");
        int kept = screen.indexOf("private void leaveKeptScreen() {");
        assertTrue("no departure from the screen kept", kept >= 0);
        String body = screen.substring(kept, screen.indexOf("/**", kept));
        // Only a screen kept leaves this way: a video that plays goes on as Android stops it.
        // Detached first, the screen hears nothing more of what it gives back.
        assertTrue(body, body.contains("if (!attached || service == null"
                + " || !presenter.keepsScreen()) return; attached = false;"));
        int detached = body.indexOf("attached = false;");
        int given = body.indexOf("presenter.leaveKeptScreen(this, ScreenStop.VIEWER_LEFT,"
                + " false, () -> false);");
        assertTrue(body, detached >= 0 && given > detached);
        assertTrue(body, body.indexOf("if (!isFinishing()) finish();") > given);
    }

    /**
     * The screen kept between two videos is left at the word of its viewer, not once Android
     * stops it, 0.55 to 0.71 s after Home, when its time may have run out: Home, or a screen
     * opened over it, as Android says the viewer leaves; Back as it is pressed, with no rule
     * of the HUD, which has nothing to hide over that black. Home tells the music
     * that its viewer went elsewhere, and before the screen is given back: given back first,
     * the screen of the music that waited under it would open in front of where the viewer
     * went. None of it was held by a test. Read from its source, as the system alone runs it.
     */
    @Test public void theScreenKeptBetweenTwoVideosIsLeftAtTheWordOfItsViewer() throws Exception {
        String screen = code("java/tv/mooncast/receiver/MediaActivity.java")
                .replaceAll("\\s+", " ");
        assertTrue(screen.contains("@Override protected void onUserLeaveHint() {"
                + " viewerLeaving = true; backLeaving = false; backControls = false;"
                + " backOnMusicReturn = null; if (attached) service.music().onMediaLeaving(true);"
                + " leaveKeptScreen(); super.onUserLeaveHint(); }"));
        assertTrue("Back takes no word of the HUD there", screen.contains(
                "showsVideo && !presenter.keepsScreen() ? remote.back() : null;"));
        int left = screen.indexOf("private void leaveKeptScreen() {");
        String body = screen.substring(left, screen.indexOf("/**", left));
        int told = body.indexOf("service.music().onViewerWentElsewhere(");
        assertTrue(body, told >= 0 && told < body.indexOf("presenter.leaveKeptScreen("));
    }
    /** Home alone reads whether a music clip was kept, before the screen is given back. */
    @Test public void homeOnAKeptMusicClipReadsItBeforeGivingItsScreenBack()
            throws Exception {
        String screen = code("java/tv/mooncast/receiver/MediaActivity.java")
                .replaceAll("\\s+", " ");
        int left = screen.indexOf("private void leaveKeptScreen() {");
        String body = screen.substring(left, screen.indexOf("/**", left));
        assertTrue(body, body.contains(
                "service.music().onViewerWentElsewhere(presenter.keepsMusicClip());"));
        assertTrue(body, body.indexOf("presenter.keepsMusicClip()")
                < body.indexOf("presenter.leaveKeptScreen("));
        assertEquals("Back does not give it back", 1,
                screen.split("presenter.leaveKeptScreen\\(", -1).length - 1);
    }

}
