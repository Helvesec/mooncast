package tv.mooncast.receiver;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Rect;
import android.graphics.RenderNode;
import android.os.Bundle;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.List;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.hud.HudPanelRow;
import tv.mooncast.receiver.media.*;
import tv.mooncast.receiver.volume.VolumeShown;

/**
 * The side panel of the subtitles through Android's real decor dispatch, outside touch mode,
 * with the compiled media layout of a television, 960 by 540 dp at 2 px a dp.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 30, application = Application.class, qualifiers = "fr-w960dp-h540dp-land-xhdpi")
public final class HudCaptionPanelTest {
    public static final class Screen extends Activity {
        MediaOverlays overlays;
        final HudRemote remote = new HudRemote();
        final OverlayRules rules = new OverlayRules();
        PlaybackStatus status = PlaybackStatus.PLAYING;
        /** Orders to the video: none but those that show or hide the HUD. */
        int playbackOrders;
        Overlay last;
        /** The overlay drawn anew after a key or a frame, without the remote's focus. */
        boolean showOnly;

        @Override protected void onCreate(Bundle saved) {
            setTheme(R.style.MirrorTheme);
            super.onCreate(saved);
            setContentView(R.layout.media_activity);
            overlays = new MediaOverlays(findViewById(R.id.media_root), speed -> {});
            rules.at(now(), status, 1_000, 60_000, "Movie", false);
            rules.raised(now());
            draw();
        }

        void draw() { draw(true); }

        private void draw(boolean focus) {
            Overlay shown = overlays.holdChoices(rules.at(now(), status, 1_000, 60_000,
                    "Movie", false));
            last = shown;
            remote.seen(shown);
            overlays.show(shown);
            if (focus) overlays.focus(remote.focused());
        }

        @Override public boolean onKeyDown(int code, KeyEvent event) {
            if (overlays.choiceKey(remote.focused(), code, event.getRepeatCount())) {
                rules.raised(now());
                draw(!showOnly);
                return true;
            }
            remote.choicesOnRow(overlays.choicesOnRow());
            ViewerKeys.Pressed press = remote.pressed(code, event.getRepeatCount(), now());
            for (ViewerCommand order : press.orders) {
                if (order != ViewerCommand.SHOW_HUD && order != ViewerCommand.HIDE_HUD) {
                    playbackOrders++;
                }
                rules.asked(order, now());
            }
            draw();
            return press.system ? super.onKeyDown(code, event) : true;
        }

        @SuppressWarnings("deprecation")
        @Override public void onBackPressed() {
            if (overlays.closeChoices()) {
                rules.raised(now());
                draw(!showOnly);
                return;
            }
            super.onBackPressed();
        }

        private static long now() { return SystemClock.uptimeMillis(); }
    }

    private Screen screen;

    @After public void restore() { RuntimeEnvironment.setFontScale(1); }

    private void open(TelevisionTracks tracks, float font, PlaybackStatus status)
            throws Exception {
        org.robolectric.shadows.ShadowChoreographer.setPaused(true);
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
        RuntimeEnvironment.setFontScale(font);
        screen = Robolectric.buildActivity(Screen.class).setup().get();
        screen.status = status;
        screen.overlays.tracks(tracks);
        screen.draw();
        frame();
        View decor = screen.getWindow().getDecorView();
        Object root = decor.getClass().getMethod("getViewRootImpl").invoke(decor);
        Method touch = root.getClass().getDeclaredMethod("ensureTouchMode", boolean.class);
        touch.setAccessible(true);
        touch.invoke(root, false);
        assertFalse(decor.isInTouchMode());
    }

    /** The screen after a key: its frames until the glass of the panel has come or gone. */
    private void frame() {
        for (int i = 0; i < 15; i++) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
        }
        screen.draw(!screen.showOnly);
    }

    private void key(int action, int code, int repeat) {
        long now = SystemClock.uptimeMillis();
        screen.getWindow().getDecorView().dispatchKeyEvent(
                new KeyEvent(now, now, action, code, repeat));
        frame();
    }

    /** A key event alone, with no time after it. */
    private void send(int action, int code) {
        long now = SystemClock.uptimeMillis();
        screen.getWindow().getDecorView().dispatchKeyEvent(
                new KeyEvent(now, now, action, code, 0));
    }

    /** So much time, frame by frame. */
    private static void idle(int millis) {
        for (int at = 0; at < millis; at += 16) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
        }
    }

    private void press(int code) {
        key(KeyEvent.ACTION_DOWN, code, 0);
        key(KeyEvent.ACTION_UP, code, 0);
    }

    /** From the button of the HUD to the choice of the subtitles, the last of its row. */
    private void toSubtitles() {
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        assertEquals(HudFocus.Control.SUBTITLES, screen.remote.focused());
    }

    private static Object field(Object owner, String name) throws Exception {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }

    private HudCaptionPanel panel() throws Exception {
        return (HudCaptionPanel) field(screen.overlays, "captionPanel");
    }

    private LinearLayout glass() throws Exception { return (LinearLayout) field(panel(), "box"); }

    @SuppressWarnings("unchecked")
    private List<HudPanelRow> rows() throws Exception {
        return (List<HudPanelRow>) field(panel(), "rows");
    }

    /** The centred glass list of the quality and the audio. */
    private ScrollView list() throws Exception {
        return (ScrollView) field(field(screen.overlays, "choices"), "scroll");
    }

    private int focusedRow() throws Exception {
        int found = -1;
        for (int i = 0; i < rows().size(); i++) {
            if (rows().get(i).focused()) {
                assertEquals("one row has the focus", -1, found);
                found = i;
            }
        }
        return found;
    }

    private int chosenRow() throws Exception {
        int found = -1;
        for (int i = 0; i < rows().size(); i++) if (rows().get(i).chosen()) found = i;
        return found;
    }

    private static Rect inRoot(View view, View root) {
        int[] at = new int[2];
        int[] origin = new int[2];
        view.getLocationInWindow(at);
        root.getLocationInWindow(origin);
        int left = at[0] - origin[0];
        int top = at[1] - origin[1];
        return new Rect(left, top, left + view.getWidth(), top + view.getHeight());
    }

    private String title() throws Exception {
        return ((TextView) field(panel(), "title")).getText().toString();
    }

    private String chip() {
        return ((TextView) screen.findViewById(R.id.media_hud_captions_words)).getText()
                .toString();
    }

    @Test public void okOnTheSubtitlesOpensThePanelAtTheRightAboveTheBarAtBothFontSizes()
            throws Exception {
        for (float font : new float[] {1, 2}) {
            SubtitleFixture video = new SubtitleFixture(2);
            open(video.tracks, font, PlaybackStatus.PLAYING);
            toSubtitles();
            assertEquals(View.GONE, glass().getVisibility());
            press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertEquals(View.VISIBLE, glass().getVisibility());
            assertEquals("the glass list stays closed", View.GONE, list().getVisibility());
            View root = screen.findViewById(R.id.media_root);
            Rect at = inRoot(glass(), root);
            assertEquals(1920 - 72, at.right);
            assertEquals(224, at.top);
            assertEquals(560, at.width());
            Rect bar = inRoot(screen.findViewById(R.id.media_hud_bar), root);
            Rect play = inRoot(screen.findViewById(R.id.media_hud_play), root);
            assertTrue("above the bar", at.bottom <= Math.min(bar.top, play.top));
            assertTrue(at.height() <= 600);
            assertEquals("Sous-titres", ((TextView) field(panel(), "title")).getText()
                    .toString());
            assertEquals(5, rows().size());
            assertEquals("Désactivés", rows().get(0).label().toString());
            assertEquals("Français", rows().get(1).label().toString());
            assertEquals("Anglais", rows().get(2).label().toString());
            assertEquals("Taille", rows().get(3).label().toString());
            assertEquals("Moyenne", rows().get(3).value().toString());
            assertEquals("Apparence", rows().get(4).label().toString());
            assertEquals("Fond sombre", rows().get(4).value().toString());
            assertEquals("the current one is marked", 0, chosenRow());
            assertEquals("the focus on the current one", 0, focusedRow());
            assertEquals(HudFocus.Control.SUBTITLES, screen.remote.focused());
            assertEquals(0, video.applied);
            screen.finish();
        }
    }

    @Test public void upAndDownMoveOkAppliesTheHighlightedRowAndBackClosesToTheChip()
            throws Exception {
        SubtitleFixture video = new SubtitleFixture(2);
        open(video.tracks, 1, PlaybackStatus.PLAYING);
        toSubtitles();
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        press(KeyEvent.KEYCODE_DPAD_UP);
        assertEquals(0, focusedRow());
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        assertEquals("down to Size, after the subtitles", 3, focusedRow());
        press(KeyEvent.KEYCODE_DPAD_UP);
        press(KeyEvent.KEYCODE_DPAD_UP);
        assertEquals(1, focusedRow());
        assertEquals("moving commits nothing", 0, video.applied);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals("fr", video.shown());
        assertEquals(View.VISIBLE, glass().getVisibility());
        assertEquals("the mark follows the row applied", 1, chosenRow());
        assertEquals(1, focusedRow());
        assertEquals("Sous-titres · Français", chip());
        // Back: the panel closes back to the chip, the HUD up.
        press(KeyEvent.KEYCODE_BACK);
        assertEquals(View.GONE, glass().getVisibility());
        assertEquals(HudFocus.Control.SUBTITLES, screen.remote.focused());
        assertEquals(Overlay.Hud.FULL, screen.last.hud);
        assertFalse(screen.isFinishing());
        // Closing never commits the highlighted row.
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals("reopened on the current one", 1, focusedRow());
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        press(KeyEvent.KEYCODE_BACK);
        assertEquals(View.GONE, glass().getVisibility());
        assertEquals("fr", video.shown());
        assertEquals(1, video.applied);
        assertEquals(0, screen.playbackOrders);
    }

    @Test public void theHudStaysAndAPausedVideoStaysPausedWhileThePanelIsOpen()
            throws Exception {
        SubtitleFixture video = new SubtitleFixture(2);
        open(video.tracks, 1, PlaybackStatus.PAUSED);
        toSubtitles();
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        for (int code : new int[] {KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_NEXT}) {
            press(code);
        }
        assertEquals(0, screen.playbackOrders);
        press(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
        assertEquals("the play keys are the video's", 1, screen.playbackOrders);
        press(KeyEvent.KEYCODE_MEDIA_PLAY);
        assertEquals(2, screen.playbackOrders);
        assertEquals(View.VISIBLE, glass().getVisibility());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(12));
        screen.draw();
        assertEquals(View.VISIBLE, glass().getVisibility());
        assertEquals(Overlay.Hud.FULL, screen.last.hud);
        assertTrue(screen.last.paused);
        assertEquals(0, video.applied);
    }

    @Test public void afterALanguageIsChosenPlayPauseGivesItsOrderAndThePanelStays()
            throws Exception {
        SubtitleFixture video = new SubtitleFixture(2);
        open(video.tracks, 1, PlaybackStatus.PAUSED);
        toSubtitles();
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals("fr", video.shown());
        press(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
        assertEquals(1, screen.playbackOrders);
        assertEquals(View.VISIBLE, glass().getVisibility());
        assertEquals(1, focusedRow());
        assertEquals(Overlay.Hud.FULL, screen.last.hud);
        // On a page of the look too, which stays as it is.
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals("Taille des sous-titres", title());
        press(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
        assertEquals(2, screen.playbackOrders);
        assertEquals("Taille des sous-titres", title());
        assertEquals(View.VISIBLE, glass().getVisibility());
        assertEquals(1, video.applied);
    }

    /** Whether the subtitles' chip under the bar draws the focus. */
    private boolean chipLit() throws Exception {
        return (Boolean) field(screen.findViewById(R.id.media_hud_captions), "focused");
    }

    @Test public void onlyTheHighlightedRowGlowsWhileThePanelIsOpen() throws Exception {
        SubtitleFixture video = new SubtitleFixture(2);
        open(video.tracks, 1, PlaybackStatus.PLAYING);
        toSubtitles();
        assertTrue(chipLit());
        screen.showOnly = true;
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertFalse("the chip is not lit under the panel", chipLit());
        assertEquals(0, focusedRow());
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        assertFalse(chipLit());
        assertEquals(1, focusedRow());
        // The overlay drawn anew with the remote's focus, as each change of it is.
        screen.draw();
        assertFalse(chipLit());
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals("Taille des sous-titres", title());
        assertFalse("nor on another page", chipLit());
        assertEquals(1, focusedRow());
        screen.draw();
        assertFalse(chipLit());
        press(KeyEvent.KEYCODE_BACK);
        assertFalse(chipLit());
        press(KeyEvent.KEYCODE_BACK);
        assertEquals(View.GONE, glass().getVisibility());
        assertEquals(HudFocus.Control.SUBTITLES, screen.remote.focused());
        assertTrue("the chip has its focus again", chipLit());
        assertEquals(0, screen.playbackOrders);
    }

    @Test public void theGlassCastsItsShadowAtEachSizeItTakes() throws Exception {
        SubtitleFixture video = new SubtitleFixture(2);
        open(video.tracks, 1, PlaybackStatus.PLAYING);
        toSubtitles();
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        castsItsShadow();
        for (int i = 0; i < 3; i++) press(KeyEvent.KEYCODE_DPAD_DOWN);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        int medium = glass().getHeight();
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertNotEquals("the largest size heightens its preview and the glass", medium,
                glass().getHeight());
        castsItsShadow();
    }

    /** The outline of the glass is its whole shape, opaque, and its node casts a shadow. */
    private void castsItsShadow() throws Exception {
        LinearLayout box = glass();
        Outline outline = new Outline();
        box.getOutlineProvider().getOutline(box, outline);
        assertTrue("an outline that casts", outline.getAlpha() > 0);
        assertTrue(outline.canClip());
        Rect shape = new Rect();
        assertTrue(outline.getRect(shape));
        assertEquals(new Rect(0, 0, box.getWidth(), box.getHeight()), shape);
        Field node = View.class.getDeclaredField("mRenderNode");
        node.setAccessible(true);
        screen.findViewById(R.id.media_root).draw(new Canvas(
                Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888)));
        assertTrue("its node casts the shadow", ((RenderNode) node.get(box)).hasShadow());
    }

    @Test public void theGlassFadesInAndOutButNotForAPage() throws Exception {
        assertTrue(android.animation.ValueAnimator.areAnimatorsEnabled());
        SubtitleFixture video = new SubtitleFixture(2);
        open(video.tracks, 1, PlaybackStatus.PLAYING);
        toSubtitles();
        send(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER);
        idle(16);
        assertEquals(View.VISIBLE, glass().getVisibility());
        assertTrue("it fades in", glass().getAlpha() < 1);
        assertTrue("from the right", glass().getTranslationX() > 0);
        send(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER);
        idle(240);
        assertEquals(1, glass().getAlpha(), 0);
        assertEquals(0, glass().getTranslationX(), 0);
        // A page shown anew, or a size chosen, does not move it.
        for (int i = 0; i < 3; i++) press(KeyEvent.KEYCODE_DPAD_DOWN);
        send(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER);
        idle(16);
        assertEquals("Taille des sous-titres", title());
        assertEquals(1, glass().getAlpha(), 0);
        assertEquals(0, glass().getTranslationX(), 0);
        send(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER);
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        send(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER);
        idle(16);
        assertEquals(1, glass().getAlpha(), 0);
        send(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER);
        send(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK);
        send(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK);
        idle(16);
        assertEquals("Sous-titres", title());
        assertEquals(1, glass().getAlpha(), 0);
        // Closed, it fades out to the left; the captions are free of it at once.
        send(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK);
        send(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK);
        idle(64);
        assertFalse(panel().open());
        assertNull(panel().shown());
        assertEquals(View.VISIBLE, glass().getVisibility());
        assertTrue("it fades out", glass().getAlpha() < 1);
        assertTrue("to the left", glass().getTranslationX() < 0);
        // Opened again before it is gone: it comes back, and stays.
        send(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER);
        idle(16);
        send(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER);
        idle(400);
        assertTrue(panel().open());
        assertEquals(View.VISIBLE, glass().getVisibility());
        assertEquals(1, glass().getAlpha(), 0);
        assertEquals(0, glass().getTranslationX(), 0);
        assertNotNull(panel().shown());
        send(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK);
        send(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK);
        idle(200);
        assertEquals(View.GONE, glass().getVisibility());
        assertEquals("ready to come in anew", 1, glass().getAlpha(), 0);
        assertEquals(0, glass().getTranslationX(), 0);
        assertEquals(0, screen.playbackOrders);
    }

    @Test public void withoutAnimatorsTheGlassIsThereOrGoneAtOnce() throws Exception {
        Method scale = android.animation.ValueAnimator.class.getMethod("setDurationScale",
                float.class);
        float before = android.animation.ValueAnimator.getDurationScale();
        scale.invoke(null, 0f);
        try {
            assertFalse(android.animation.ValueAnimator.areAnimatorsEnabled());
            SubtitleFixture video = new SubtitleFixture(2);
            open(video.tracks, 1, PlaybackStatus.PLAYING);
            toSubtitles();
            send(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER);
            assertEquals(View.VISIBLE, glass().getVisibility());
            assertEquals(1, glass().getAlpha(), 0);
            assertEquals(0, glass().getTranslationX(), 0);
            send(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER);
            send(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK);
            send(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK);
            assertEquals(View.GONE, glass().getVisibility());
        } finally {
            scale.invoke(null, before);
        }
    }

    @Test public void heldOkAndEnterOnlyOpenThePanel() throws Exception {
        SubtitleFixture video = new SubtitleFixture(2);
        open(video.tracks, 1, PlaybackStatus.PLAYING);
        toSubtitles();
        for (int code : new int[] {KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER}) {
            key(KeyEvent.ACTION_DOWN, code, 0);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500));
            key(KeyEvent.ACTION_DOWN, code, 1);
            key(KeyEvent.ACTION_DOWN, code, 2);
            key(KeyEvent.ACTION_UP, code, 0);
            assertEquals(View.VISIBLE, glass().getVisibility());
            assertEquals(0, video.applied);
            press(KeyEvent.KEYCODE_BACK);
            assertEquals(View.GONE, glass().getVisibility());
        }
        assertEquals(0, screen.playbackOrders);
    }

    @Test public void qualityAndAudioKeepTheirGlassListAndNeverShareTheScreenWithThePanel()
            throws Exception {
        TelevisionTracks tracks = ChoiceFixture.of(3);
        open(tracks, 1, PlaybackStatus.PLAYING);
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals(View.VISIBLE, list().getVisibility());
        assertTrue(list().getBackground()
                instanceof tv.mooncast.receiver.card.CardGlassDrawable);
        assertEquals(View.GONE, glass().getVisibility());
        press(KeyEvent.KEYCODE_BACK);
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals(View.VISIBLE, list().getVisibility());
        assertEquals(View.GONE, glass().getVisibility());
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals("en", ChoiceFixture.sound(tracks));
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals(View.GONE, list().getVisibility());
        assertEquals(View.VISIBLE, glass().getVisibility());
        ViewGroup root = screen.findViewById(R.id.media_root);
        assertSame("the glass list is still the last view", list(),
                root.getChildAt(root.getChildCount() - 1));
        assertEquals(0, screen.playbackOrders);
    }

    @Test public void withoutSubtitlesOneRowSaysSoAndTheirLookCanStillBeChosen()
            throws Exception {
        open(new SubtitleFixture(0).tracks, 1, PlaybackStatus.PLAYING);
        toSubtitles();
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals(View.VISIBLE, glass().getVisibility());
        assertEquals(3, rows().size());
        assertEquals("Sous-titres", rows().get(0).label().toString());
        assertEquals("Indisponibles", rows().get(0).value().toString());
        assertFalse(rows().get(0).enabled());
        assertEquals("the highlight on Size", 1, focusedRow());
        press(KeyEvent.KEYCODE_DPAD_UP);
        assertEquals("the row that says so is passed over", 1, focusedRow());
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals("Taille des sous-titres", title());
        press(KeyEvent.KEYCODE_BACK);
        assertEquals("Sous-titres", title());
        assertEquals(1, focusedRow());
        press(KeyEvent.KEYCODE_BACK);
        assertEquals(View.GONE, glass().getVisibility());
        assertEquals(HudFocus.Control.SUBTITLES, screen.remote.focused());
        assertEquals(0, screen.playbackOrders);
    }

    @Test public void subtitlesNotYetReportedNeitherOpenThePanelNorEmptyIt() throws Exception {
        SubtitleFixture video = new SubtitleFixture(2);
        open(ChoiceFixture.empty(), 1, PlaybackStatus.PLAYING);
        toSubtitles();
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals("nothing to show yet", View.GONE, glass().getVisibility());
        screen.overlays.tracks(video.tracks);
        frame();
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals(View.VISIBLE, glass().getVisibility());
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        // The next video, before its player reports its subtitles: the rows stay.
        video.nextVideoUnreported();
        frame();
        assertEquals(View.VISIBLE, glass().getVisibility());
        assertEquals(5, rows().size());
        String unavailable = screen.getString(R.string.hud_panel_unavailable);
        for (HudPanelRow row : rows()) {
            assertNotEquals(unavailable, String.valueOf(row.value()));
        }
        assertEquals("Français", rows().get(1).label().toString());
        assertEquals(1, focusedRow());
        video.report(2, null);
        frame();
        assertEquals(5, rows().size());
        assertEquals("the highlight on the same subtitles", 1, focusedRow());
        assertEquals(0, screen.playbackOrders);
    }

    @Test public void aLongListScrollsWithinThePanelAtFontTwo() throws Exception {
        SubtitleFixture video = new SubtitleFixture(14);
        open(video.tracks, 2, PlaybackStatus.PLAYING);
        toSubtitles();
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        ScrollView scroll = (ScrollView) field(panel(), "scroll");
        View more = (View) field(panel(), "more");
        assertEquals("the subtitles, Size and Appearance", 17, rows().size());
        assertTrue(scroll.getHeight() < scroll.getChildAt(0).getHeight());
        assertTrue(scroll.getHeight() <= 268);
        assertEquals(View.VISIBLE, more.getVisibility());
        View root = screen.findViewById(R.id.media_root);
        assertTrue("the arrow down is under the rows", inRoot(more, root).top
                >= inRoot(scroll, root).bottom);
        assertFalse("rows scrolled out of sight are not drawn past the list",
                drawsBeyond(scroll));
        Rect bar = inRoot(screen.findViewById(R.id.media_hud_bar), root);
        assertTrue(inRoot(glass(), root).bottom <= bar.top);
        for (int i = 0; i < 14; i++) press(KeyEvent.KEYCODE_DPAD_DOWN);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(700));
        assertEquals(14, focusedRow());
        View last = rows().get(14).frame;
        assertTrue("the highlighted last subtitles are scrolled into view",
                last.getBottom() <= scroll.getScrollY() + scroll.getHeight());
        assertFalse(scroll.isFocusable());
        assertEquals(ViewGroup.FOCUS_BLOCK_DESCENDANTS, scroll.getDescendantFocusability());
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals("hu", video.shown());
        for (int i = 0; i < 4; i++) press(KeyEvent.KEYCODE_DPAD_DOWN);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(700));
        assertEquals("Appearance, the last row", 16, focusedRow());
        assertTrue(rows().get(16).frame.getBottom() <= scroll.getScrollY() + scroll.getHeight());
        assertEquals(View.INVISIBLE, more.getVisibility());
        assertEquals(0, screen.playbackOrders);
    }

    @Test public void aListLongerThanThePanelShowsWholeRowsAtEachSizeOfText() throws Exception {
        SubtitleStyle large = SubtitleStyle.DEFAULT.with(SubtitleStyle.Size.EXTRA_LARGE);
        SubtitleStyle[] styles = {large, SubtitleStyle.DEFAULT, SubtitleStyle.DEFAULT};
        float[] fonts = {1, 1.3f, 1};
        int[] counts = {2, 2, 14};
        for (int i = 0; i < styles.length; i++) {
            new SubtitleStyles(RuntimeEnvironment.getApplication()).save(styles[i]);
            SubtitleFixture video = new SubtitleFixture(counts[i]);
            open(video.tracks, fonts[i], PlaybackStatus.PLAYING);
            toSubtitles();
            press(KeyEvent.KEYCODE_DPAD_CENTER);
            ScrollView scroll = (ScrollView) field(panel(), "scroll");
            String shown = styles[i].size + " at font " + fonts[i] + ", " + counts[i]
                    + " subtitles";
            assertTrue("longer than the panel: " + shown,
                    scroll.getHeight() < scroll.getChildAt(0).getHeight());
            wholeRowsOnly(scroll, shown + ", opened");
            for (int down = 1; down < rows().size(); down++) press(KeyEvent.KEYCODE_DPAD_DOWN);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(700));
            assertEquals(rows().size() - 1, focusedRow());
            wholeRowsOnly(scroll, shown + ", at the last row");
            screen.finish();
        }
    }

    /** Each row of the list is wholly seen or wholly out of sight; none is cut. */
    private void wholeRowsOnly(ScrollView scroll, String shown) throws Exception {
        int divider = Math.max(1, Math.round(screen.getResources().getDimension(
                R.dimen.hud_panel_divider_height)));
        int pitch = screen.getResources().getDimensionPixelSize(R.dimen.hud_panel_row_height)
                + divider;
        int top = scroll.getScrollY();
        int bottom = top + scroll.getHeight();
        assertEquals("a height of whole rows: " + scroll.getHeight() + " px, " + shown, 0,
                (scroll.getHeight() + divider) % pitch);
        for (int i = 0; i < rows().size(); i++) {
            View row = rows().get(i).frame;
            boolean whole = row.getTop() >= top && row.getBottom() <= bottom;
            boolean away = row.getBottom() <= top || row.getTop() >= bottom;
            assertTrue("row " + i + " at " + row.getTop() + ".." + row.getBottom()
                    + " in a list seen from " + top + " to " + bottom + ", " + shown,
                    whole || away);
        }
    }

    @Test public void aChoiceOfTheSenderMovesTheMarkAndAChoiceSurvivesTheNextVideo()
            throws Exception {
        SubtitleFixture video = new SubtitleFixture(2);
        open(video.tracks, 1, PlaybackStatus.PLAYING);
        toSubtitles();
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        video.report(2, "en");
        frame();
        assertEquals(2, chosenRow());
        assertEquals("the highlight stays where it was", 0, focusedRow());
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals("fr", video.shown());
        press(KeyEvent.KEYCODE_BACK);
        video.nextVideo(2);
        frame();
        assertEquals("fr", video.shown());
        assertEquals("Sous-titres · Français", chip());
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals(1, chosenRow());
        assertEquals(1, focusedRow());
    }

    @Test @Config(qualifiers = "ar-ldrtl-w960dp-h540dp-land-xhdpi")
    public void writtenFromRightToLeftThePanelStaysAtTheRightAboveTheRowOfChoices()
            throws Exception {
        SubtitleFixture video = new SubtitleFixture(2);
        open(video.tracks, 1, PlaybackStatus.PLAYING);
        assertEquals(View.LAYOUT_DIRECTION_RTL,
                screen.getResources().getConfiguration().getLayoutDirection());
        LinearLayout quick = screen.findViewById(R.id.media_hud_quick);
        assertEquals(View.LAYOUT_DIRECTION_LTR, quick.getLayoutDirection());
        toSubtitles();
        View root = screen.findViewById(R.id.media_root);
        Rect chip = inRoot(screen.findViewById(R.id.media_hud_captions), root);
        Rect audio = inRoot(screen.findViewById(R.id.media_hud_sound), root);
        assertTrue("the row still goes from left to right", chip.left > audio.right);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        Rect at = inRoot(glass(), root);
        assertEquals(1920 - 72, at.right);
        assertTrue(at.bottom <= chip.top);
        assertEquals(View.LAYOUT_DIRECTION_RTL, glass().getLayoutDirection());
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        assertEquals(1, focusedRow());
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals("fr", video.shown());
        press(KeyEvent.KEYCODE_BACK);
        assertEquals(View.GONE, glass().getVisibility());
        assertEquals(0, screen.playbackOrders);
    }

    @Test public void captionsStayLeftOfThePanelAndComeBackAfterIt() throws Exception {
        SubtitleFixture video = new SubtitleFixture(2);
        open(video.tracks, 1, PlaybackStatus.PLAYING);
        CaptionView captions = screen.findViewById(R.id.media_captions);
        captions.picture(1920, 1080);
        captions.onCaptions(List.of(Caption.atTheFoot(
                "Une longue phrase de sous-titres qui traverse presque tout l'écran")));
        toSubtitles();
        frame();
        assertTrue("without the panel the words reach the right", inked(captions, 1288, 1920));
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        frame();
        View root = screen.findViewById(R.id.media_root);
        Rect at = inRoot(glass(), root);
        assertFalse("no word under or past the panel", inked(captions, at.left, 1920));
        assertTrue("the words are still drawn", inked(captions, 0, at.left));
        press(KeyEvent.KEYCODE_BACK);
        frame();
        assertTrue(inked(captions, 1288, 1920));
    }

    @Test public void theVolumeIsNotDrawnOverThePanel() throws Exception {
        SubtitleFixture video = new SubtitleFixture(2);
        open(video.tracks, 1, PlaybackStatus.PLAYING);
        tv.mooncast.receiver.volume.VolumeView volume = screen.findViewById(R.id.volume);
        volume.onVolume(VolumeShown.of(-12));
        frame();
        assertEquals(View.VISIBLE, volume.getVisibility());
        toSubtitles();
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        frame();
        Rect at = inRoot(glass(), screen.findViewById(R.id.media_root));
        Rect column = inRoot(volume, screen.findViewById(R.id.media_root));
        assertTrue("they would cross", Rect.intersects(at, column));
        assertEquals(View.INVISIBLE, volume.getVisibility());
        press(KeyEvent.KEYCODE_BACK);
        frame();
        assertEquals(View.VISIBLE, volume.getVisibility());
    }

    @Test public void capturesThePanelWhenAskedTo() throws Exception {
        String directory = System.getenv("MOONCAST_HUD_CAPTURE_DIR");
        if (directory == null) return;
        int[] counts = {2, 14, 0};
        String[] names = {"panneau-deux", "panneau-long", "panneau-vide"};
        for (int i = 0; i < counts.length; i++) {
            SubtitleFixture video = new SubtitleFixture(counts[i]);
            open(video.tracks, 1, PlaybackStatus.PLAYING);
            toSubtitles();
            press(KeyEvent.KEYCODE_DPAD_CENTER);
            if (counts[i] > 0) press(KeyEvent.KEYCODE_DPAD_DOWN);
            frame();
            Bitmap image = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(image);
            canvas.drawColor(0xFF405060);
            screen.findViewById(R.id.media_root).draw(canvas);
            File folder = new File(directory);
            assertTrue(folder.isDirectory() || folder.mkdirs());
            try (FileOutputStream out = new FileOutputStream(new File(folder, names[i] + ".png"))) {
                assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, out));
            }
            screen.finish();
        }
    }

    /**
     * Whether a list draws anything under its bounds once scrolled to its end: what
     * holds it lets the halo of a row spill, which must not let its rows spill.
     */
    private boolean drawsBeyond(ScrollView scroll) throws Exception {
        View root = screen.findViewById(R.id.media_root);
        Rect list = inRoot(scroll, root);
        Bitmap with = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(with));
        scroll.setVisibility(View.INVISIBLE);
        Bitmap without = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(without));
        scroll.setVisibility(View.VISIBLE);
        Rect more = inRoot((View) field(panel(), "more"), root);
        for (int y = list.bottom + 1; y < inRoot(glass(), root).bottom; y++) {
            for (int x = list.left; x < list.right; x++) {
                if (more.contains(x, y)) continue;
                if (with.getPixel(x, y) != without.getPixel(x, y)) return true;
            }
        }
        return false;
    }

    /** Whether the captions draw anything from {@code from} to {@code to} across the screen. */
    private static boolean inked(View captions, int from, int to) {
        Bitmap image = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888);
        captions.draw(new Canvas(image));
        for (int y = 0; y < 1080; y += 2) {
            for (int x = Math.max(0, from); x < Math.min(1920, to); x += 2) {
                if ((image.getPixel(x, y) >>> 24) != 0) return true;
            }
        }
        return false;
    }
}
