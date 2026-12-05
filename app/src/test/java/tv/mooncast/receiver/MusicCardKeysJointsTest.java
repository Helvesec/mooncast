package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;

/**
 * How the media session of the card of the music joins its orders to the sound, read from the
 * source: the rule is tested apart (SilenceKeysTest); here, that each order goes through it.
 * Each order of pause that the assistant of Google TV sent to the card as the device slept
 * turned the sound off or on, 33 to 41 times in 6 s, and the viewer found the music silent
 * at wake depending on the number of orders. Orders at the end of a burst could still
 * change the sound just after wake.
 */
public class MusicCardKeysJointsTest {
    private static String keys() throws Exception {
        return new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/MusicCardKeys.java").toPath()),
                StandardCharsets.UTF_8).replaceAll("\\s+", " ");
    }

    /** An order given while Android says the device is not awake turns nothing. */
    @Test public void eachOrderOfTheSessionAsksWhetherTheDeviceIsAwake() throws Exception {
        String source = keys();
        assertTrue(source.contains("boolean awake = power == null || power.isInteractive();"));
        assertTrue(source.contains(
                "if (orders.fromViewer(awake, key, SystemClock.uptimeMillis())) viewerKey.accept(code);"));
        assertEquals("one place sends the viewer key", 1, source.split("viewerKey\\.accept\\(code\\)", -1)
                .length - 1);
    }

    /**
     * A key of the remote is told from a play or a pause with no key, which the assistant of
     * Google TV sends: the end of its burst came 2 to 23 ms after the wake and turned the sound.
     */
    @Test public void aKeyIsToldFromAPlayOrAPauseWithNoKey() throws Exception {
        String source = keys();
        assertTrue(source.contains("key.getRepeatCount() == 0) { order(true, key.getKeyCode()); }"));
        assertTrue(source.contains("public void onPlay() { command(MusicCommand.PLAY); }"));
        assertTrue(source.contains("public void onPause() { command(MusicCommand.PAUSE); }"));
        assertTrue(source.contains("orders.fromViewer(awake, false, SystemClock.uptimeMillis())"));
        assertTrue(source.contains("viewerCommand.accept(command);"));
        assertEquals("five key orders", 5, source.split("order\\((true|false),", -1).length - 1);
    }
}
