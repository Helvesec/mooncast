package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;
import tv.mooncast.receiver.card.MusicScreenDrawing.Box;
import tv.mooncast.receiver.card.MusicScreenDrawing.Layout;

/** Television proportions and the Android joints using the same commands as the captures. */
public final class MusicScreenGeometryTest {
    @Test public void theCoverAndGlassKeepTheMusicScreenProportions() {
        for (int[] size : new int[][] {{1672, 941}, {1920, 1080}, {3840, 2160}, {1280, 720}}) {
            int width = size[0], height = size[1];
            Layout at = MusicScreenDrawing.layout(width, height, width / 960f);
            assertEquals(width * .185f, at.cover().width(), .1f);
            assertEquals(at.cover().width(), at.cover().height(), .001f);
            assertEquals(width / 2f, (at.cover().left() + at.cover().right()) / 2, .001f);
            assertTrue(at.cover().top() <= height * .184f);
            assertEquals(width * .66f, at.panel().width(), .1f);
            assertEquals(width / 2f, (at.panel().left() + at.panel().right()) / 2, .001f);
            assertTrue(at.cover().bottom() < at.title().top());
            assertTrue(at.title().bottom() <= at.artist().top());
            assertTrue(at.artist().bottom() <= at.album().top());
            assertTrue("album stays above the panel", at.album().bottom() < at.panel().top());
            inside(at.airplay(), at.panel());
            inside(at.origin(), at.panel());
            inside(at.bar(), at.panel());
            inside(at.played(), at.panel());
            inside(at.length(), at.panel());
            inside(at.round(), at.panel());
            assertTrue("the round never covers the bar", at.bar().right() < at.round().left());
            assertTrue("the times are below the bar", at.played().top() > at.bar().bottom());
            assertTrue("a state stays on screen", at.state().bottom() <= height);
        }
    }

    @Test public void theAlbumKeepsRoomAboveTheGlassAtNormalAndLargeFontSettings() {
        for (int[] size : new int[][] {{1920, 1080}, {3840, 2160}, {1280, 720}}) {
            float unit = size[0] / 1920f;
            for (float fontScale : new float[] {1, 1.3f, 1.5f, 2}) {
                float density = 2 * unit * fontScale;
                Layout at = MusicScreenDrawing.layout(size[0], size[1], density);
                assertTrue("album has a visible gap before the glass",
                        at.panel().top() - at.album().bottom() >= 24 * unit - .001f);
                assertEquals(Math.max(44 * unit, 17.8f * density), at.titleSize(), .001f);
                assertEquals(Math.max(32 * unit, 12 * density), at.textSize(), .001f);
                assertTrue("cover stays below the header", at.cover().top() >= size[1] * .1f);
            }
        }
    }

    @Test public void thePanelControlsFollowTheReferenceAtItsNativeSize() {
        Layout at = MusicScreenDrawing.layout(1672, 941, 1672 / 960f);
        assertEquals(284, at.panel().left(), 1);
        assertEquals(630, at.panel().top(), 1);
        assertEquals(838, at.panel().bottom(), 1);
        assertEquals(348, at.bar().left(), 1);
        assertEquals(1198, at.bar().right(), 1);
        assertEquals(745, at.bar().top(), 1);
        assertEquals(755, at.bar().bottom(), 1);
        assertEquals(1294, (at.round().left() + at.round().right()) / 2, 2);
        assertEquals(734, (at.round().top() + at.round().bottom()) / 2, 3);
        assertEquals(44, at.round().width() / 2, 1);
        assertEquals(46, at.corner(), 1);
    }

    @Test public void theBackdropEnlargesBroadAreasFromTheLeftWithoutMovingTheCover() {
        int[] pixels = new int[320 * 320];
        for (int y = 0; y < 320; y++) for (int x = 0; x < 320; x++) {
            int grey = Math.round(x * 255f / 319);
            pixels[y * 320 + x] = 0xff000000 | grey << 16 | grey << 8 | grey;
        }
        try (AwtMusicPen pen = new AwtMusicPen(960, 540)) {
            MusicScreenDrawing.drawBackdrop(pen, new Box(0, 0, 960, 540),
                    new AwtMusicPen.Picture(320, 320, pixels), 1);
            assertTrue("the left colour area stays at the left", (pen.pixel(1, 270) & 255) < 3);
            int right = pen.pixel(958, 270) & 255;
            assertTrue("broad areas fill the enlarged backdrop", right >= 150 && right <= 158);
            Layout at = MusicScreenDrawing.layout(960, 540, 1);
            assertEquals("the foreground cover remains centred", 480,
                    (at.cover().left() + at.cover().right()) / 2, .01f);
        }
    }

    @Test public void narrowScreensAndLargeSystemTextNeverShrinkTheExistingType() {
        for (float scaledDensity : new float[] {1, 2, 3, 4}) {
            Layout at = MusicScreenDrawing.layout(720, 405, scaledDensity);
            assertTrue(at.titleSize() >= 17.8f * scaledDensity);
            assertTrue(at.textSize() >= 12 * scaledDensity);
        }
    }

    @Test public void androidDrawsTheProductionLayoutWithoutAnAutosizePath() throws Exception {
        String draw = CardSource.body("MusicScreenView", "@Override protected void onDraw(");
        assertTrue(draw.contains("Layout at = layout()"));
        assertTrue(draw.contains("AndroidMusicPen pen = pen(canvas)"));
        assertTrue(draw.contains("pen.unbind()"));
        String layout = CardSource.body("MusicScreenView", "private Layout layout(");
        assertTrue(layout.contains("getResources().getDisplayMetrics().scaledDensity"));
        assertTrue(layout.contains("MusicScreenDrawing.layout("));
        assertTrue(draw.contains("drawCoverTransition(pen, at,"));
        assertTrue(CardSource.body("MusicScreenDrawing",
                "public static float drawCoverTransition(Pen pen, Layout at, Content older")
                .contains("drawCoverImage(pen, at, content, degrees)"));
        assertTrue(draw.contains("drawWords(pen, at,"));
        assertTrue(draw.contains("Controls shown = progress(picture);"));
        assertTrue(draw.contains("picture.times.alpha(presentationTime(), transition.alpha(),"
                + " ValueAnimator.areAnimatorsEnabled())"));
        assertTrue(draw.contains("drawPanel(pen, at, controls, shown, progressAlpha,"));
        String text = CardSource.body("AndroidMusicPen", "@Override public void text(");
        assertTrue(text.contains("text.setTextSize(size)"));
        assertTrue(text.contains("Line line = line(value, box.width(), size, bold)"));
        assertTrue(CardSource.body("AndroidMusicPen", "private Line line(")
                .contains("TextUtils.ellipsize(value, text, Math.max(0, room)"));
        assertFalse(text.contains("setTextScaleX"));
        assertFalse(text.contains("setTextSize(size *"));
        assertFalse(text.contains("setTextSize(size /"));
    }

    @Test public void theMusicActivityBindsTheNewPresentationAndKeepsPlaybackInTheService()
            throws Exception {
        String activity = source("java/tv/mooncast/receiver/MusicActivity.java");
        String layout = source("res/layout/music_activity.xml");
        assertTrue(activity.contains("MusicScreenView"));
        assertTrue(activity.contains("findViewById(R.id.music_content)"));
        assertTrue(activity.contains("service::soundPlaying"));
        assertTrue(activity.contains("music.attach(this, requestId)"));
        assertTrue(activity.contains("service.onMusicScreenLeft()"));
        assertTrue(layout.contains("tv.mooncast.receiver.card.MusicScreenView"));
        assertTrue(layout.contains("tv.mooncast.receiver.card.CardScene"));
        assertFalse("the former card window must not cover the new screen",
                activity.contains("CardWindow.inActivity"));
    }

    @Test public void theLandscapeCreditOnlyAppearsWithALandscapeAndTheHeaderRemains()
            throws Exception {
        String scene = CardSource.body("CardScene", "@Override protected void onDraw(");
        assertTrue(scene.contains("drawLandscapeLayer(canvas, width, height)"));
        assertTrue(scene.contains("artworkBackground.draw(canvas)"));
        assertTrue(scene.contains("drawLogo(canvas, width, height)"));
        assertTrue(scene.contains("drawClock(canvas, width, height)"));
        assertTrue(scene.contains("creditAlpha * landscapeCreditReveal()"));
        assertTrue(scene.contains("if (shownCredit > 0)"));
        String work = CardSource.body("CardScene", "private void showLandscapes(");
        assertTrue("a hidden landscape decodes only when music has asked to show it next",
                work.contains("sceneVisible && !coveredByOpaqueCard"
                        + " && (landscapeAlpha > 0 || landscapeRequested)"));
        String music = source("java/tv/mooncast/receiver/card/MusicScreenView.java");
        assertTrue(music.contains("scene.musicBackground(backdrop, FALLBACK_VEIL)"));
        assertTrue(CardSource.body("CardScene", "private void drawLandscapeLayer(")
                .contains("canvas.drawColor(landscapeShade)"));
        assertTrue("music's shade leaves the header on top",
                scene.indexOf("drawLandscapeLayer(") < scene.indexOf("drawLogo("));
        assertFalse("the home scene has no music shade",
                source("java/tv/mooncast/receiver/MainActivity.java").contains("landscapeShade"));
    }

    @Test public void aPausedPresentationCannotHoldTheDisplayAwake() throws Exception {
        String refresh = CardSource.body("MusicScreenView", "public void refresh(");
        assertTrue(refresh.contains("boolean arrives = playing.getAsBoolean()"));
        assertTrue(refresh.contains("setKeepScreenOn(arrives)"));
        assertFalse(refresh.contains("setKeepScreenOn(true)"));
        String stopped = CardSource.body("MusicScreenView", "public void stopFollowing(");
        assertTrue(stopped.contains("setKeepScreenOn(false)"));
        assertFalse(stopped.contains("scene.artworkBackground(null)"));
        assertTrue(stopped.contains("artwork.close()"));
    }

    private static void inside(Box inner, Box outer) {
        assertTrue(inner.left() >= outer.left());
        assertTrue(inner.top() >= outer.top());
        assertTrue(inner.right() <= outer.right());
        assertTrue(inner.bottom() <= outer.bottom());
    }

    private static String source(String path) throws Exception {
        return new String(Files.readAllBytes(new File("src/main/" + path).toPath()),
                StandardCharsets.UTF_8);
    }
}
