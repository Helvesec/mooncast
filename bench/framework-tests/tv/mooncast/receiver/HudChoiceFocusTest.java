package tv.mooncast.receiver;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ScrollView;
import android.widget.LinearLayout;
import java.lang.reflect.Method;
import java.time.Duration;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.media.*;

/** Android's real decor dispatch, outside touch mode, using the compiled media layout. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 30, application = Application.class, qualifiers = "w960dp-h540dp-land-xhdpi")
public final class HudChoiceFocusTest {
    public static final class Screen extends Activity {
        MediaOverlays overlays;
        final HudRemote remote = new HudRemote();
        final OverlayRules rules = new OverlayRules();
        int playbackOrders;

        @Override protected void onCreate(Bundle saved) {
            setTheme(R.style.MirrorTheme);
            super.onCreate(saved);
            setContentView(R.layout.media_activity);
            overlays = new MediaOverlays(findViewById(R.id.media_root), speed -> {});
            rules.at(now(), PlaybackStatus.PLAYING, 1_000, 60_000, "Movie", false);
            rules.raised(now());
            draw();
        }

        void draw() {
            Overlay shown = overlays.holdChoices(rules.at(now(), PlaybackStatus.PLAYING,
                    1_000, 60_000, "Movie", false));
            remote.seen(shown);
            overlays.show(shown);
            overlays.focus(remote.focused());
        }

        @Override public boolean onKeyDown(int code, KeyEvent event) {
            if (overlays.choiceKey(remote.focused(), code, event.getRepeatCount())) {
                rules.raised(now());
                draw();
                return true;
            }
            remote.choicesOnRow(overlays.choicesOnRow());
            ViewerKeys.Pressed press = remote.pressed(code, event.getRepeatCount(), now());
            for (ViewerCommand order : press.orders) {
                if (order == ViewerCommand.PLAY_PAUSE) playbackOrders++;
                rules.asked(order, now());
            }
            draw();
            return press.system ? super.onKeyDown(code, event) : true;
        }

        @SuppressWarnings("deprecation")
        @Override public void onBackPressed() {
            if (overlays.closeChoices()) return;
            super.onBackPressed();
        }

        private static long now() { return SystemClock.uptimeMillis(); }
    }

    private Screen screen;
    private TelevisionTracks tracks;

    private void open(int count, float font) throws Exception {
        org.robolectric.shadows.ShadowChoreographer.setPaused(true);
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
        RuntimeEnvironment.setFontScale(font);
        screen = Robolectric.buildActivity(Screen.class).setup().get();
        tracks = ChoiceFixture.of(count);
        screen.overlays.tracks(tracks);
        frame();
        View decor = screen.getWindow().getDecorView();
        Object root = decor.getClass().getMethod("getViewRootImpl").invoke(decor);
        Method touch = root.getClass().getDeclaredMethod("ensureTouchMode", boolean.class);
        touch.setAccessible(true);
        touch.invoke(root, false);
        assertFalse(decor.isInTouchMode());
        press(KeyEvent.KEYCODE_DPAD_DOWN); // play -> quality
    }

    private void frame() {
        for (int i = 0; i < 4; i++) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
        }
        screen.draw();
    }

    private void key(int action, int code, int repeat) {
        long now = SystemClock.uptimeMillis();
        screen.getWindow().getDecorView().dispatchKeyEvent(
                new KeyEvent(now, now, action, code, repeat));
        frame();
    }

    private void press(int code) {
        key(KeyEvent.ACTION_DOWN, code, 0);
        key(KeyEvent.ACTION_UP, code, 0);
    }

    private ScrollView list() {
        ViewGroup root = screen.findViewById(R.id.media_root);
        return (ScrollView) root.getChildAt(root.getChildCount() - 1);
    }

    @Test @Config(qualifiers = "fr-w960dp-h540dp-land-xhdpi")
    public void frenchChoiceArrowsFollowTheMeasuredRowAtBothFontSizes() throws Exception {
        for (float font : new float[] {1, 2}) {
            open(3, font);
            assertEquals("fr", screen.getResources().getConfiguration().getLocales().get(0)
                    .getLanguage());
            LinearLayout quick = screen.findViewById(R.id.media_hud_quick);
            assertEquals(LinearLayout.HORIZONTAL, quick.getOrientation());
            assertFocus(HudFocus.Control.QUALITY);
            press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertFocus(HudFocus.Control.QUALITY);
            press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertFocus(HudFocus.Control.AUDIO);
            press(KeyEvent.KEYCODE_DPAD_UP);
            assertFocus(HudFocus.Control.PLAY);
            press(KeyEvent.KEYCODE_DPAD_DOWN);
            press(KeyEvent.KEYCODE_DPAD_RIGHT);
            press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertFocus(HudFocus.Control.SUBTITLES);
            press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertFocus(HudFocus.Control.SUBTITLES);
            press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertFocus(HudFocus.Control.SUBTITLES);
            press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertFocus(HudFocus.Control.AUDIO);
            press(KeyEvent.KEYCODE_DPAD_RIGHT);
            press(KeyEvent.KEYCODE_DPAD_UP);
            assertFocus(HudFocus.Control.PLAY);
            assertEquals(0, screen.playbackOrders);
            screen.finish();
        }
    }

    @Test @Config(qualifiers = "ar-ldrtl-w960dp-h540dp-land-xhdpi")
    public void arabicChoiceArrowsWalkTheVisibleRowFromLeftToRight() throws Exception {
        for (float font : new float[] {1, 2}) {
            open(3, font);
            assertEquals(View.LAYOUT_DIRECTION_RTL,
                    screen.getResources().getConfiguration().getLayoutDirection());
            LinearLayout quick = screen.findViewById(R.id.media_hud_quick);
            assertEquals(LinearLayout.HORIZONTAL, quick.getOrientation());
            int[] choices = {R.id.media_hud_quality, R.id.media_hud_sound,
                    R.id.media_hud_captions};
            HudFocus.Control[] controls = {HudFocus.Control.QUALITY,
                    HudFocus.Control.AUDIO, HudFocus.Control.SUBTITLES};
            for (int n = 0; n < choices.length; n++) {
                assertFocus(controls[n]);
                if (n > 0) {
                    View before = screen.findViewById(choices[n - 1]);
                    View here = screen.findViewById(choices[n]);
                    assertTrue("Right moves to a tile right of the previous one",
                            here.getLeft() > before.getRight());
                }
                press(KeyEvent.KEYCODE_DPAD_RIGHT);
            }
            assertFocus(HudFocus.Control.SUBTITLES);
            press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertFocus(HudFocus.Control.AUDIO);
            press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertFocus(HudFocus.Control.QUALITY);
            press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertFocus(HudFocus.Control.QUALITY);
            press(KeyEvent.KEYCODE_DPAD_UP);
            assertFocus(HudFocus.Control.PLAY);
            assertEquals(0, screen.playbackOrders);
            screen.finish();
        }
    }

    @Test @Config(qualifiers = "fr-w960dp-h540dp-land-xhdpi")
    public void frenchLongChoicesKeepVerticalArrowsAtFontTwo() throws Exception {
        open(3, 2);
        screen.overlays.tracks(ChoiceFixture.withLongNames());
        frame();
        LinearLayout quick = screen.findViewById(R.id.media_hud_quick);
        assertEquals(LinearLayout.VERTICAL, quick.getOrientation());
        assertFocus(HudFocus.Control.QUALITY);
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        assertFocus(HudFocus.Control.QUALITY);
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        assertFocus(HudFocus.Control.AUDIO);
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        assertFocus(HudFocus.Control.SUBTITLES);
        press(KeyEvent.KEYCODE_DPAD_LEFT);
        assertFocus(HudFocus.Control.SUBTITLES);
        press(KeyEvent.KEYCODE_DPAD_UP);
        assertFocus(HudFocus.Control.AUDIO);
        press(KeyEvent.KEYCODE_DPAD_UP);
        assertFocus(HudFocus.Control.QUALITY);
        press(KeyEvent.KEYCODE_DPAD_UP);
        assertFocus(HudFocus.Control.PLAY);
        assertEquals(0, screen.playbackOrders);
        screen.finish();
    }

    private void assertFocus(HudFocus.Control expected) {
        assertEquals(expected, screen.remote.focused());
    }

    @Test public void unknownTracksShowNoInventedValueOrEmptyList() throws Exception {
        open(3, 1);
        screen.overlays.tracks(ChoiceFixture.empty());
        int[] words = {R.id.media_hud_quality_words, R.id.media_hud_sound_words,
                R.id.media_hud_captions_words};
        for (int id : words) {
            assertEquals("", ((android.widget.TextView) screen.findViewById(id)).getText());
            press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertEquals(View.GONE, list().getVisibility());
            if (id != R.id.media_hud_captions_words) press(KeyEvent.KEYCODE_DPAD_RIGHT);
        }
        // Nor does the side panel of the subtitles open before they are reported.
        java.lang.reflect.Field field = MediaOverlays.class.getDeclaredField("captionPanel");
        field.setAccessible(true);
        HudCaptionPanel panel = (HudCaptionPanel) field.get(screen.overlays);
        assertFalse(panel.open());
        assertEquals(HudFocus.Control.SUBTITLES, screen.remote.focused());
        assertEquals(0, screen.playbackOrders);
        screen.overlays.tracks(tracks);
        for (int id : words) assertFalse(
                ((android.widget.TextView) screen.findViewById(id)).getText().toString().isEmpty());
    }

    @Test public void theListUsesApplicationGlassAndItsHighlightedRowUsesHudGround()
            throws Exception {
        open(3, 1);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertTrue(list().getBackground()
                instanceof tv.mooncast.receiver.card.CardGlassDrawable);
        ViewGroup rows = (ViewGroup) list().getChildAt(0);
        android.graphics.drawable.ColorDrawable focused =
                (android.graphics.drawable.ColorDrawable) rows.getChildAt(0).getBackground();
        assertEquals(screen.getColor(R.color.hud_focus_ground), focused.getColor());
    }

    @Test public void heldOkAndEnterOnlyOpenTheList() throws Exception {
        open(3, 1);
        for (int code : new int[] {KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER}) {
            int before = ChoiceFixture.applied;
            key(KeyEvent.ACTION_DOWN, code, 0);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500));
            key(KeyEvent.ACTION_DOWN, code, 1);
            key(KeyEvent.ACTION_DOWN, code, 2);
            key(KeyEvent.ACTION_UP, code, 0);
            assertEquals(View.VISIBLE, list().getVisibility());
            assertEquals(before, ChoiceFixture.applied);
            press(KeyEvent.KEYCODE_BACK);
        }
    }

    @Test public void reopeningTheSameListChoosesItsHighlight() throws Exception {
        open(3, 1);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals(2160, ChoiceFixture.height(tracks));
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals(2040, ChoiceFixture.height(tracks));
        assertEquals(0, screen.playbackOrders);
    }

    @Test public void audioAfterQualityKeepsTheHighlightedLanguage() throws Exception {
        open(3, 1);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        press(KeyEvent.KEYCODE_BACK);
        press(KeyEvent.KEYCODE_DPAD_RIGHT); // quality -> audio
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals("en", ChoiceFixture.sound(tracks));
    }

    @Test public void aLongReopenedListScrollsAtFontTwoWithoutTakingTheKeys() throws Exception {
        open(12, 2);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        press(KeyEvent.KEYCODE_BACK);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        for (int i = 0; i < 12; i++) press(KeyEvent.KEYCODE_DPAD_DOWN);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(700));
        assertTrue("the highlighted last row is scrolled into view", list().getScrollY() > 0);
        assertFalse(list().isFocusable());
        assertEquals(ViewGroup.FOCUS_BLOCK_DESCENDANTS, list().getDescendantFocusability());
        ViewGroup rows = (ViewGroup) list().getChildAt(0);
        for (int i = 0; i < rows.getChildCount(); i++) assertFalse(rows.getChildAt(i).isFocusable());
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals(840, ChoiceFixture.height(tracks));
    }

    @Test public void closingAnOldMenuRenewsTheHudSoNextOkReopensRatherThanPauses()
            throws Exception {
        open(3, 1);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        for (int i = 0; i < 3; i++) press(KeyEvent.KEYCODE_DPAD_DOWN);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(12));
        screen.draw();
        press(KeyEvent.KEYCODE_DPAD_UP);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals(View.GONE, list().getVisibility());
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals(View.VISIBLE, list().getVisibility());
        assertEquals(0, screen.playbackOrders);
    }
}
