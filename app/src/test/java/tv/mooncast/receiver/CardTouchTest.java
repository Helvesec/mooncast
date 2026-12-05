package tv.mooncast.receiver;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;

/**
 * Touching or clicking the music card over another app opens MoonCast on every device,
 * including a television. Each window that handles the action is read from the sources.
 */
public class CardTouchTest {
    private static String source(String name) throws Exception {
        return new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/" + name + ".java").toPath()),
                StandardCharsets.UTF_8).replaceAll("\\s+", " ");
    }

    /**
     * A click on a television opens the app as a touch does on a telephone: no kind of
     * device is left out (it was a telephone or a tablet only, the non-focusable card rule of the
     * study, which his request of 19 November replaces).
     */
    @Test public void aTouchOrAClickOpensTheAppOnEveryDevice() throws Exception {
        String touch = source("CardTouch");
        assertFalse(touch.contains("ThisDevice.kind"));
        assertFalse(touch.contains("DeviceKind"));
        int wired = touch.indexOf("static void wire(Context context, View card) {");
        assertTrue(wired > 0);
        assertTrue(touch.indexOf("card.setOnClickListener(touched -> "
                + "context.startActivity(launch(context)));") > wired);
        assertFalse(touch.substring(wired, touch.indexOf("}", wired)).contains("return;"));
    }

    /** The app opens as its icon opens it, from the window of a service. */
    @Test public void theAppOpensAsItsLauncherOpensIt() throws Exception {
        String touch = source("CardTouch");
        assertTrue(touch.contains("card.setOnClickListener(touched -> "
                + "context.startActivity(launch(context)));"));
        assertTrue(touch.contains("new Intent(Intent.ACTION_MAIN)"
                + ".addCategory(Intent.CATEGORY_LAUNCHER) .setClass(context, MainActivity.class)"
                + " .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK"));
    }

    /** The card of the music laid over the other apps takes a touch, once it is dressed. */
    @Test public void theCardOfTheMusicOverTheOtherAppsTakesTheTouch() throws Exception {
        String window = source("MusicCardWindow");
        int dressed = window.indexOf("card.dressForBubble();");
        int touched = window.indexOf("CardTouch.wire(context, card);");
        assertTrue(dressed > 0 && touched > dressed);
        assertFalse(source("MusicActivity").contains("CardTouch"));
    }

    /** Ordinary sounds take no touch; only a music clip opts in to its return to the screen. */
    @Test public void theCardOfASoundTakesNoTouch() throws Exception {
        String window = source("SoundCardWindow");
        int clip = window.indexOf("@Override public void forMusicClip(Runnable hide) {");
        int shown = window.indexOf("@Override public void show(Overlay now) {");
        assertTrue(clip > 0 && shown > clip);
        assertFalse(window.substring(0, clip).contains("CardTouch.wire("));
        assertTrue(window.substring(clip, shown).contains("CardTouch.wire(context, card);"));
        assertFalse(window.substring(shown).contains("CardTouch.wire("));
    }
}
