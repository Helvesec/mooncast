package tv.mooncast.receiver;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Looper;
import java.lang.reflect.Field;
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
import tv.mooncast.receiver.media.Caption;
import tv.mooncast.receiver.media.SubtitleStyle;
import tv.mooncast.receiver.media.SubtitleStyle.Appearance;
import tv.mooncast.receiver.media.SubtitleStyle.Colour;
import tv.mooncast.receiver.media.SubtitleStyle.Size;

/**
 * The captions of a video drawn in the style the viewer chose, on Android's own canvas:
 * the media layout of a television, 1920 by 1080 px, the picture filling it.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 30, application = Application.class, qualifiers = "fr-w960dp-h540dp-land-xhdpi")
public final class CaptionStyleTest {
    /** A caption at the foot whose plate shows left of its first letter. */
    private static final String SAID = "Hop";
    private HudCaptionPanelTest.Screen screen;

    @After public void restore() { RuntimeEnvironment.setFontScale(1); }

    private CaptionView captions(String said) {
        // The HUD's motions run frame by frame, as on the television.
        org.robolectric.shadows.ShadowChoreographer.setPaused(true);
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
        screen = Robolectric.buildActivity(HudCaptionPanelTest.Screen.class).setup().get();
        CaptionView captions = screen.findViewById(R.id.media_captions);
        captions.picture(1920, 1080);
        captions.onCaptions(List.of(Caption.atTheFoot(said)));
        idle();
        return captions;
    }

    private void save(SubtitleStyle style) {
        new SubtitleStyles(screen).save(style);
        idle();
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50));
    }

    private static Bitmap drawn(CaptionView captions) {
        Bitmap image = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888);
        captions.draw(new Canvas(image));
        return image;
    }

    private static int[] pixels(Bitmap image) {
        int[] all = new int[image.getWidth() * image.getHeight()];
        image.getPixels(all, 0, image.getWidth(), 0, 0, image.getWidth(), image.getHeight());
        return all;
    }

    /** The bounds of everything drawn at least half opaque. */
    private static Rect ink(Bitmap image) {
        int[] all = pixels(image);
        int width = image.getWidth();
        Rect at = null;
        for (int i = 0; i < all.length; i++) {
            if (Color.alpha(all[i]) < 128) continue;
            int x = i % width;
            int y = i / width;
            if (at == null) at = new Rect(x, y, x + 1, y + 1);
            else at.union(x, y);
        }
        return at;
    }

    /** How many pixels are drawn in about this colour, at least a quarter opaque. */
    private static int count(Bitmap image, int rgb) {
        int found = 0;
        for (int pixel : pixels(image)) {
            if (Color.alpha(pixel) >= 64 && near(pixel, rgb)) found++;
        }
        return found;
    }

    private static boolean near(int pixel, int rgb) {
        return Math.abs(Color.red(pixel) - Color.red(rgb)) < 40
                && Math.abs(Color.green(pixel) - Color.green(rgb)) < 40
                && Math.abs(Color.blue(pixel) - Color.blue(rgb)) < 40;
    }

    private static float textSize(CaptionView captions) throws Exception {
        Field paint = CaptionView.class.getDeclaredField("paint");
        paint.setAccessible(true);
        return ((Paint) paint.get(captions)).getTextSize();
    }

    private static int field(CaptionView captions, String name) throws Exception {
        Field field = CaptionView.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.getInt(captions);
    }

    @Test public void byDefaultMediumWhiteWordsOnABlackPlateAt72PercentAsBefore()
            throws Exception {
        CaptionView captions = captions(SAID);
        Bitmap image = drawn(captions);
        assertEquals("Medium is today's size", 1080 * 0.8f / 15, textSize(captions), 0.01f);
        Rect plate = ink(image);
        int inside = image.getPixel(plate.left + 4, plate.centerY());
        assertEquals(184, Color.alpha(inside), 2);
        assertTrue(near(inside, 0x000000));
        assertTrue("its corners are round", Color.alpha(image.getPixel(plate.left,
                plate.top)) < 150);
        assertTrue(count(image, 0xFFFFFF) > 200);
        assertEquals("no other colour", 0, count(image, 0xFFFF00));
    }

    @Test public void aStyleSavedIsDrawnAtOnceAndByEveryLaterScreen() throws Exception {
        CaptionView captions = captions(SAID);
        assertTrue(count(drawn(captions), 0xFFFFFF) > 200);
        save(SubtitleStyle.DEFAULT.with(Appearance.YELLOW));
        Bitmap now = drawn(captions);
        assertTrue("yellow at once", count(now, 0xFFFF00) > 200);
        assertEquals(0, count(now, 0xFFFFFF));
        screen.finish();
        CaptionView later = captions(SAID);
        assertTrue("and for the next video", count(drawn(later), 0xFFFF00) > 200);
    }

    @Test public void theSizeOfTheTextFollowsThePointsOfEachSize() throws Exception {
        CaptionView captions = captions(SAID);
        drawn(captions);
        float medium = textSize(captions);
        assertEquals(1080 * 0.8f / 15, medium, 0.01f);
        float[] heights = new float[Size.values().length];
        for (Size size : Size.values()) {
            save(SubtitleStyle.DEFAULT.with(size));
            Bitmap image = drawn(captions);
            assertEquals(size.name(), medium * size.points / 21, textSize(captions), 0.01f);
            heights[size.ordinal()] = ink(image).height();
        }
        assertEquals("the plate grows with the words", 32f / 17,
                heights[Size.EXTRA_LARGE.ordinal()] / heights[Size.SMALL.ordinal()], 0.08f);
    }

    @Test public void theCustomLookGivesItsColoursAndOpacityToTheWordsAndThePlate()
            throws Exception {
        CaptionView captions = captions(SAID);
        save(SubtitleStyle.DEFAULT.with(Appearance.CUSTOM).withText(Colour.PINK)
                .withBackground(Colour.BLUE).withOpacity(50).withShadow(false));
        Bitmap image = drawn(captions);
        Rect plate = ink(image);
        int inside = image.getPixel(plate.left + 4, plate.centerY());
        assertEquals(128, Color.alpha(inside), 2);
        assertTrue(near(inside, 0x90CAF9));
        assertTrue(count(image, 0xF8BBD0) > 200);
        assertEquals(0, count(image, 0xFFFFFF));
    }

    @Test public void theShadowIsDrawnUnderTheWordsOnlyWhenTheStyleHasOne() throws Exception {
        CaptionView captions = captions(SAID);
        save(SubtitleStyle.DEFAULT.with(Appearance.SHADOW));
        Bitmap shadowed = drawn(captions);
        assertTrue("white words", count(shadowed, 0xFFFFFF) > 200);
        int dark = count(shadowed, 0x000000);
        save(SubtitleStyle.DEFAULT.with(Appearance.CUSTOM).withOpacity(0).withShadow(false));
        Bitmap bare = drawn(captions);
        assertTrue(count(bare, 0xFFFFFF) > 200);
        assertEquals("no plate, no shadow", 0, count(bare, 0x000000));
        assertTrue("a black shadow: " + dark, dark > 100);
        // In the same drawing: the shadow falls below the words, and soft.
        float words = middle(shadowed, 0xFFFFFF, 128);
        float shadow = middle(shadowed, 0x000000, 16);
        assertTrue("the shadow at " + shadow + " under the words at " + words,
                shadow >= words + 2);
        int darkest = 0;
        for (int pixel : pixels(shadowed)) {
            if (near(pixel, 0x000000)) darkest = Math.max(darkest, Color.alpha(pixel));
        }
        assertTrue("a blurred shadow, at most " + darkest + " opaque", darkest < 200);
    }

    /** How high pixels of about this colour stand, on average by their opacity. */
    private static float middle(Bitmap image, int rgb, int least) {
        int[] all = pixels(image);
        double weight = 0;
        double sum = 0;
        for (int i = 0; i < all.length; i++) {
            int alpha = Color.alpha(all[i]);
            if (alpha < least || !near(all[i], rgb)) continue;
            weight += alpha;
            sum += (double) alpha * (i / image.getWidth());
        }
        return (float) (sum / weight);
    }

    @Test public void theLargestSizeStillFitsTheScreenAboveTheHudWithoutClipping()
            throws Exception {
        CaptionView captions = captions("Une très longue phrase de sous-titres qui ne tient "
                + "pas sur une seule ligne de l'écran, même au plus petit des réglages");
        save(SubtitleStyle.DEFAULT.with(Size.EXTRA_LARGE));
        Bitmap image = drawn(captions);
        Rect plate = ink(image);
        float size = textSize(captions);
        assertTrue("broken into lines: " + plate, plate.height() > 2 * size);
        int below = field(captions, "clearBelow");
        assertTrue("clear of the HUD", below > 0);
        assertTrue(plate.bottom <= 1080 - below);
        assertTrue(plate.top > 0);
        assertTrue("within the picture's edges: " + plate,
                plate.left >= 1920 * 0.05f - size / 4 && plate.right <= 1920 * 0.95f + size / 4);
    }
}
