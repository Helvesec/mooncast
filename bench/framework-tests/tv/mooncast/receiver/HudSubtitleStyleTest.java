package tv.mooncast.receiver;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.ArrayList;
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
import tv.mooncast.receiver.media.Caption;
import tv.mooncast.receiver.media.HudFocus;
import tv.mooncast.receiver.media.SubtitleFixture;
import tv.mooncast.receiver.media.SubtitleStyle;

/**
 * The look of subtitles in their side panel, through Android's real decor dispatch outside
 * touch mode, on the media layout of a television, 960 by 540 dp at 2 px a dp: the rows
 * after the subtitles, the pages they open, the preview and the captions on the screen.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 30, application = Application.class, qualifiers = "fr-w960dp-h540dp-land-xhdpi")
public final class HudSubtitleStyleTest {
    /** The text size of captions at Medium over a picture filling the screen. */
    private static final float MEDIUM = 1080 * 0.8f / 15;
    private HudCaptionPanelTest.Screen screen;
    private SubtitleFixture video;
    private CaptionView captions;

    @After public void restore() { RuntimeEnvironment.setFontScale(1); }

    private void open(float font) throws Exception {
        org.robolectric.shadows.ShadowChoreographer.setPaused(true);
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
        RuntimeEnvironment.setFontScale(font);
        video = new SubtitleFixture(2);
        screen = Robolectric.buildActivity(HudCaptionPanelTest.Screen.class).setup().get();
        screen.status = PlaybackStatus.PLAYING;
        screen.overlays.tracks(video.tracks);
        captions = screen.findViewById(R.id.media_captions);
        captions.picture(1920, 1080);
        captions.onCaptions(List.of(Caption.atTheFoot("Bonjour")));
        screen.draw();
        frame();
        View decor = screen.getWindow().getDecorView();
        Object root = decor.getClass().getMethod("getViewRootImpl").invoke(decor);
        Method touch = root.getClass().getDeclaredMethod("ensureTouchMode", boolean.class);
        touch.setAccessible(true);
        touch.invoke(root, false);
        // From the button of the HUD to the choice of the subtitles, then the panel.
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        assertEquals(HudFocus.Control.SUBTITLES, screen.remote.focused());
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals(View.VISIBLE, glass().getVisibility());
    }

    /** The screen after a key: its frames until the glass of the panel has come or gone. */
    private void frame() {
        for (int i = 0; i < 15; i++) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
        }
        screen.draw();
    }

    private void press(int code) {
        for (int action : new int[] {KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) {
            long now = SystemClock.uptimeMillis();
            screen.getWindow().getDecorView().dispatchKeyEvent(
                    new KeyEvent(now, now, action, code, 0));
            frame();
        }
    }

    private void press(int code, int times) {
        for (int i = 0; i < times; i++) press(code);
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

    private TextView sample() throws Exception { return (TextView) field(panel(), "sample"); }

    private String title() throws Exception {
        return ((TextView) field(panel(), "title")).getText().toString();
    }

    private List<String> labels() throws Exception {
        List<String> all = new ArrayList<>();
        for (HudPanelRow row : rows()) {
            CharSequence value = row.value();
            all.add(row.label() + (value.length() == 0 ? "" : " · " + value));
        }
        return all;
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

    private float captionSize() throws Exception {
        captions.draw(new Canvas(Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888)));
        return ((Paint) field(captions, "paint")).getTextSize();
    }

    private SubtitleStyle saved() { return new SubtitleStyles(screen).now(); }

    private static Rect inRoot(View view, View root) {
        int[] at = new int[2];
        int[] origin = new int[2];
        view.getLocationInWindow(at);
        root.getLocationInWindow(origin);
        int left = at[0] - origin[0];
        int top = at[1] - origin[1];
        return new Rect(left, top, left + view.getWidth(), top + view.getHeight());
    }

    /** The views before the label of a row: its sample. */
    private static View lead(HudPanelRow row) {
        ViewGroup inside = (ViewGroup) row.frame.getChildAt(0);
        ViewGroup line = (ViewGroup) inside.getChildAt(1);
        return line.getChildAt(0);
    }

    @Test public void sizeOpensItsPageAndASizeChosenIsDrawnAtOnceAndKept() throws Exception {
        open(1);
        assertEquals(MEDIUM, captionSize(), 0.01f);
        press(KeyEvent.KEYCODE_DPAD_DOWN, 3);
        assertEquals(3, focusedRow());
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals("Taille des sous-titres", title());
        assertEquals(List.of("Petite", "Moyenne", "Grande", "Très grande"), labels());
        assertEquals("Medium marked and highlighted", 1, chosenRow());
        assertEquals(1, focusedRow());
        // Each row starts with "Aa" in its size: 0.65 of its points, in sp, 2 px a sp here.
        for (int i = 0; i < 4; i++) {
            TextView aa = (TextView) lead(rows().get(i));
            assertEquals("Aa", aa.getText().toString());
            assertEquals(SubtitleStyle.Size.values()[i].points * 0.65f * 2, aa.getTextSize(),
                    0.01f);
        }
        press(KeyEvent.KEYCODE_DPAD_DOWN, 2);
        assertEquals("moving saves nothing", SubtitleStyle.DEFAULT, saved());
        assertEquals(MEDIUM, captionSize(), 0.01f);
        assertFalse(captions.isDirty());
        // OK alone, with no frame after it: the captions on the screen are to be drawn anew.
        for (int action : new int[] {KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) {
            long now = SystemClock.uptimeMillis();
            screen.getWindow().getDecorView().dispatchKeyEvent(
                    new KeyEvent(now, now, action, KeyEvent.KEYCODE_DPAD_CENTER, 0));
        }
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(SubtitleStyle.Size.EXTRA_LARGE, saved().size);
        assertTrue("the captions on the screen are drawn anew at once", captions.isDirty());
        frame();
        assertEquals("the captions on the screen at once", MEDIUM * 32 / 21, captionSize(),
                0.01f);
        assertEquals("the preview at 0.75 of the points", 32 * 0.75f * 2,
                sample().getTextSize(), 0.01f);
        assertEquals(3, chosenRow());
        assertEquals(3, focusedRow());
        assertEquals("Taille des sous-titres", title());
        press(KeyEvent.KEYCODE_BACK);
        assertEquals("Sous-titres", title());
        assertEquals("back on Size", 3, focusedRow());
        assertEquals("Taille · Très grande", labels().get(3));
        press(KeyEvent.KEYCODE_BACK);
        assertEquals(View.GONE, glass().getVisibility());
        assertEquals(0, screen.playbackOrders);
        assertEquals(0, video.applied);
        // Another screen, as after a restart, and the next video: the same size.
        screen.finish();
        open(1);
        assertEquals(MEDIUM * 32 / 21, captionSize(), 0.01f);
        assertEquals("Taille · Très grande", labels().get(3));
    }

    /** The app's own preferences, as a restarted app finds them on the disk. */
    private static android.content.SharedPreferences preferences() {
        return RuntimeEnvironment.getApplication().getSharedPreferences("mooncast",
                android.content.Context.MODE_PRIVATE);
    }

    @Test public void aStyleFoundInThePreferencesIsDrawnFromTheFirstScreen() throws Exception {
        // As after a restart: the line is on the disk before any screen is made.
        assertTrue(preferences().edit().putString("subtitle.style",
                SubtitleStyle.DEFAULT.with(SubtitleStyle.Size.EXTRA_LARGE).encode()).commit());
        open(1);
        assertEquals(MEDIUM * 32 / 21, captionSize(), 0.01f);
        assertEquals("Taille · Très grande", labels().get(3));
    }

    @Test public void aSizeChosenIsWrittenInThePreferences() throws Exception {
        open(1);
        press(KeyEvent.KEYCODE_DPAD_DOWN, 3);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        SubtitleStyle large = SubtitleStyle.DEFAULT.with(SubtitleStyle.Size.LARGE);
        assertEquals(large, saved());
        assertEquals(large.encode(), preferences().getString("subtitle.style", null));
    }

    @Test public void appearanceShowsEachLookInItsSampleAndTheCustomOneOpensItsPages()
            throws Exception {
        open(1);
        press(KeyEvent.KEYCODE_DPAD_DOWN, 4);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals("Apparence", title());
        assertEquals(List.of("Blanc avec ombre", "Blanc sur fond sombre",
                "Jaune sur fond sombre", "Personnalisé"), labels());
        assertEquals(1, chosenRow());
        assertEquals(1, focusedRow());
        TextView yellow = (TextView) ((ViewGroup) lead(rows().get(2))).getChildAt(0);
        assertEquals("Aa", yellow.getText().toString());
        assertEquals(0xFFFFFF00, yellow.getCurrentTextColor());
        assertEquals(0xB8000000, ((GradientDrawable) yellow.getBackground()).getColor()
                .getDefaultColor());
        TextView shadowed = (TextView) ((ViewGroup) lead(rows().get(0))).getChildAt(0);
        assertTrue(shadowed.getShadowRadius() > 0);
        assertTrue("the glyph of the custom look", lead(rows().get(3)) instanceof ImageView);
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals(SubtitleStyle.Appearance.YELLOW, saved().appearance);
        assertEquals(0xFFFFFF00, sample().getCurrentTextColor());
        assertEquals(0, sample().getShadowRadius(), 0);
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals("Personnalisé", title());
        assertEquals(List.of("Couleur du texte · Blanc", "Couleur du fond · Noir",
                "Opacité du fond · 75 %", "Ombre · Activée"), labels());
        assertEquals(0, focusedRow());
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals("Couleur du texte", title());
        assertEquals(List.of("Blanc", "Jaune", "Cyan", "Vert", "Rose", "Bleu", "Noir", "Gris"),
                labels());
        assertEquals(0, chosenRow());
        press(KeyEvent.KEYCODE_DPAD_DOWN, 2);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals(0xFF80DEEA, sample().getCurrentTextColor());
        press(KeyEvent.KEYCODE_BACK);
        press(KeyEvent.KEYCODE_DPAD_DOWN, 2);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals("Opacité du fond", title());
        assertEquals(List.of("0 %", "25 %", "50 %", "75 %", "100 %"), labels());
        press(KeyEvent.KEYCODE_DPAD_UP);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals(0x80000000, ((GradientDrawable) sample().getBackground()).getColor()
                .getDefaultColor());
        press(KeyEvent.KEYCODE_BACK);
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals("Ombre · Désactivée", labels().get(3));
        assertEquals(0, sample().getShadowRadius(), 0);
        assertEquals(new SubtitleStyle(SubtitleStyle.Size.MEDIUM,
                SubtitleStyle.Appearance.CUSTOM, SubtitleStyle.Colour.CYAN,
                SubtitleStyle.Colour.BLACK, 50, false), saved());
        press(KeyEvent.KEYCODE_BACK);
        assertEquals("Apparence", title());
        assertEquals(3, focusedRow());
        press(KeyEvent.KEYCODE_BACK);
        assertEquals("Apparence · Personnalisé", labels().get(4));
        assertEquals(0, screen.playbackOrders);
        assertEquals(0, video.applied);
    }

    @Test public void theAaOfEachSizeIsWholeAtLargerTextSizes() throws Exception {
        for (float font : new float[] {1.3f, 2}) {
            open(font);
            press(KeyEvent.KEYCODE_DPAD_DOWN, 3);
            press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertEquals("Taille des sous-titres", title());
            int width = lead(rows().get(0)).getWidth();
            for (int i = 0; i < 4; i++) {
                TextView aa = (TextView) lead(rows().get(i));
                float words = aa.getPaint().measureText("Aa");
                assertTrue("the Aa of " + SubtitleStyle.Size.values()[i] + " at font " + font
                        + ": " + words + " px in " + aa.getWidth(), words <= aa.getWidth());
                assertEquals("the labels stay aligned", width, aa.getWidth());
            }
            screen.finish();
        }
    }

    @Test public void theAaOfEachLookIsWholeOnItsPlateAtFontTwo() throws Exception {
        open(2);
        press(KeyEvent.KEYCODE_DPAD_DOWN, 4);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals("Apparence", title());
        for (int i = 0; i < 3; i++) {
            View column = lead(rows().get(i));
            TextView swatch = (TextView) ((ViewGroup) column).getChildAt(0);
            float needed = swatch.getPaint().measureText("Aa") + swatch.getPaddingLeft()
                    + swatch.getPaddingRight();
            assertTrue("the Aa of " + SubtitleStyle.Appearance.values()[i] + " and its margin: "
                    + needed + " px in " + swatch.getWidth(), needed <= swatch.getWidth());
            assertTrue("within its column", swatch.getLeft() >= 0
                    && swatch.getRight() <= column.getWidth());
        }
    }

    @Test public void aLongCaptionAtTheLargestSizeNeverPutsTheTitleOverTheTopBand()
            throws Exception {
        new SubtitleStyles(RuntimeEnvironment.getApplication()).save(
                SubtitleStyle.DEFAULT.with(SubtitleStyle.Size.EXTRA_LARGE));
        open(1);
        View root = screen.findViewById(R.id.media_root);
        View heading = screen.findViewById(R.id.media_hud_heading);
        int band = 2 * screen.getResources().getDimensionPixelSize(
                R.dimen.hud_top_padding_vertical)
                + screen.getResources().getDimensionPixelSize(R.dimen.hud_icon_box);
        captions.onCaptions(List.of(Caption.atTheFoot("Une très longue réplique de sous-titres"
                + " qui court sur plusieurs lignes à gauche du panneau ouvert, au pied de"
                + " l'image, et qui monte bien plus haut que deux lignes ordinaires.")));
        assertEquals("drawn at the largest size", MEDIUM * 32 / 21, captionSize(), 0.01f);
        risen();
        Rect title = inRoot(screen.findViewById(R.id.media_hud_title), root);
        Rect arrow = inRoot(screen.findViewById(R.id.media_hud_hide_tile), root);
        assertTrue("the title, at " + title + ", is under the top band, " + band
                + " px, clear of the arrow at " + arrow,
                title.top >= band && !Rect.intersects(title, arrow));
        assertEquals("no room above the captions under the band: the title gives way", 0,
                heading.getAlpha(), 0);
        // Back to a caption of a line: the title is drawn again, above it, under the band.
        captions.onCaptions(List.of(Caption.atTheFoot("Bonjour")));
        captionSize();
        risen();
        assertEquals(1, heading.getAlpha(), 0);
        title = inRoot(screen.findViewById(R.id.media_hud_title), root);
        assertTrue("at " + title, title.top >= band && !Rect.intersects(title, arrow));
    }

    /** The frames until the title has moved where the captions last drawn put it. */
    private void risen() {
        for (int i = 0; i < 40; i++) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
        }
        screen.draw();
    }

    @Test public void thePreviewStandsUnderTheRowsWithinTheGlassAboveTheBarAtBothFontSizes()
            throws Exception {
        for (float font : new float[] {1, 2}) {
            new SubtitleStyles(RuntimeEnvironment.getApplication()).save(
                    SubtitleStyle.DEFAULT.with(SubtitleStyle.Size.EXTRA_LARGE));
            open(font);
            View root = screen.findViewById(R.id.media_root);
            Rect glass = inRoot(glass(), root);
            Rect rows = inRoot((View) field(panel(), "scroll"), root);
            Rect preview = inRoot((View) field(panel(), "previewBox"), root);
            Rect plate = inRoot(sample(), root);
            Rect bar = inRoot(screen.findViewById(R.id.media_hud_bar), root);
            assertTrue("the glass above the bar: " + glass, glass.bottom <= bar.top);
            assertTrue(glass.height() <= 600);
            assertTrue("rows are seen: " + rows + " glass " + glass + " preview " + preview
                    + " lines " + sample().getMaxLines() + " line " + sample().getLineHeight()
                    + " bar " + bar, rows.height() >= 64);
            assertTrue("under the rows", preview.top > rows.bottom);
            assertTrue("within the glass", glass.contains(preview));
            assertTrue(preview.contains(plate));
            assertEquals("centred", glass.centerX(), plate.centerX(), 1);
            TextView named = (TextView) ((ViewGroup) field(panel(), "previewBox")).getChildAt(0);
            assertEquals("Aperçu", named.getText().toString());
            assertEquals("Voici un aperçu\nde vos sous-titres.", sample().getText().toString());
            assertEquals("at font 2 the preview gives up its second line for a row",
                    font == 1 ? 2 : 1, sample().getMaxLines());
            if (font == 1) {
                assertEquals(2, sample().getLineCount());
                assertEquals("nothing cut", 0, sample().getLayout().getEllipsisCount(0)
                        + sample().getLayout().getEllipsisCount(1));
            }
            assertEquals(0xB8000000, ((GradientDrawable) sample().getBackground()).getColor()
                    .getDefaultColor());
            screen.finish();
        }
    }

    @Test @Config(qualifiers = "en-w960dp-h540dp-land-xhdpi")
    public void inEnglishTheWordsOfTheReferencePlayer() throws Exception {
        open(1);
        assertEquals(List.of("Off", "French", "English", "Size · Medium",
                "Appearance · Dark background"), labels());
        TextView named = (TextView) ((ViewGroup) field(panel(), "previewBox")).getChildAt(0);
        assertEquals("Preview", named.getText().toString());
        assertEquals("Here is a preview\nof your subtitles.", sample().getText().toString());
        press(KeyEvent.KEYCODE_DPAD_DOWN, 3);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals("Subtitle size", title());
        assertEquals(List.of("Small", "Medium", "Large", "Extra large"), labels());
        press(KeyEvent.KEYCODE_BACK);
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals(List.of("White with shadow", "White on dark background",
                "Yellow on dark background", "Custom"), labels());
        press(KeyEvent.KEYCODE_DPAD_DOWN, 2);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals("Custom", title());
        assertEquals(List.of("Text colour · White", "Background colour · Black",
                "Background opacity · 75 %", "Shadow · On"), labels());
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals("Background colour", title());
        assertEquals(List.of("White", "Yellow", "Cyan", "Green", "Pink", "Blue", "Black",
                "Grey"), labels());
    }

    @Test public void capturesThePagesWhenAskedTo() throws Exception {
        String directory = System.getenv("MOONCAST_HUD_CAPTURE_DIR");
        if (directory == null) return;
        int[][] paths = {{}, {3}, {4}, {4, 3}};
        String[] names = {"style-accueil", "style-taille", "style-apparence", "style-perso"};
        for (int i = 0; i < paths.length; i++) {
            open(1);
            for (int downs : paths[i]) {
                press(KeyEvent.KEYCODE_DPAD_DOWN, downs);
                press(KeyEvent.KEYCODE_DPAD_CENTER);
            }
            if (paths[i].length == 0) press(KeyEvent.KEYCODE_DPAD_DOWN, 3);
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
            new SubtitleStyles(RuntimeEnvironment.getApplication()).save(SubtitleStyle.DEFAULT);
        }
    }
}
