package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Intent;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.Test;

public class ScreenLaunchTest {
    /**
     * A sender asked for the code, the viewer went nowhere. Opened as a move of the viewer,
     * the card made the music screen under it hold its viewer for gone: sent away with
     * Back, or taken down by a television that went to sleep, it left a music screen that
     * closed for the rest of its session at the next sleep.
     */
    /**
     * A video failed, the viewer went nowhere: the mirror or the music that comes back
     * under the card of the failure must not hold its viewer for gone.
     */
    @Test public void theCardOfAFailureIsNotOpenedAsAMoveOfTheViewer() {
        int flags = ScreenLaunch.flags(FailureCardActivity.class);

        assertEquals(Intent.FLAG_ACTIVITY_NO_USER_ACTION,
                flags & Intent.FLAG_ACTIVITY_NO_USER_ACTION);
        assertEquals("opened from a service", Intent.FLAG_ACTIVITY_NEW_TASK,
                flags & Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    @Test public void theCardOfACodeIsNotOpenedAsAMoveOfTheViewer() {
        int flags = ScreenLaunch.flags(PairingCodeActivity.class);

        assertEquals("what is under the card is not told that its viewer leaves",
                Intent.FLAG_ACTIVITY_NO_USER_ACTION, flags & Intent.FLAG_ACTIVITY_NO_USER_ACTION);
        assertEquals("opened from a service", Intent.FLAG_ACTIVITY_NEW_TASK,
                flags & Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    /**
     * A screen opened under the screen saver of the device, or while it sleeps, is not
     * seen: Android starts it and stops it again. A paused video its sender had go on
     * asked for its screen and stayed on "loading" for as long as nobody pressed a key
     * of the television, and a video handed over then was ended within a second. The
     * manifest, read as it is in the sources (the test runs from the directory of the
     * app module), asks Android to end its screen saver, or to wake, for the media
     * screen, as for the other screens a sender brings up, and for no other screen; no
     * wake lock is held for it: the locks of the app keep the processor awake, never the
     * display, and no permission to turn the screen on is asked for.
     */
    @Test public void theDeviceIsWokenForTheScreenOfAVideoOrAPhoto() throws Exception {
        String manifest = new String(Files.readAllBytes(
                new File("src/main/AndroidManifest.xml").toPath()), StandardCharsets.UTF_8);
        Matcher screen = Pattern.compile("<activity\\s[^<>]*>").matcher(manifest);
        int screens = 0;
        boolean media = false;
        while (screen.find()) {
            screens++;
            boolean home = screen.group().contains("android:name=\".MainActivity\"");
            boolean music = screen.group().contains("android:name=\".MusicActivity\"");
            boolean privacy = screen.group().contains("android:name=\".PrivacyPolicyActivity\"");
            media |= screen.group().contains("android:name=\".MediaActivity\"")
                    && screen.group().contains("android:turnScreenOn=\"true\"");
            assertEquals(screen.group(), !home && !music && !privacy,
                    screen.group().contains("android:turnScreenOn=\"true\""));
        }
        assertEquals("the screens of the app", 7, screens);
        assertTrue("the media screen wakes the device", media);
        assertFalse(manifest.contains("TURN_SCREEN_ON"));
        try (Stream<Path> sources = Files.walk(new File("src/main/java").toPath())) {
            for (Path source : (Iterable<Path>) sources.filter(Files::isRegularFile)::iterator) {
                String code = new String(Files.readAllBytes(source), StandardCharsets.UTF_8);
                for (String lit : List.of("ACQUIRE_CAUSES_WAKEUP", "FULL_WAKE_LOCK",
                        "SCREEN_BRIGHT_WAKE_LOCK", "SCREEN_DIM_WAKE_LOCK")) {
                    assertFalse(source + " lights the display with " + lit,
                            code.contains(lit));
                }
            }
        }
    }

    /**
     * A sender handed a video over, the viewer went nowhere. Opened as a move of the
     * viewer, the media screen made the music screen under it hold its viewer for gone:
     * the session of the music stays open under the video of its own sender, and after
     * the video its sound went on with no music screen to come back.
     */
    @Test public void theMediaScreenIsNotOpenedAsAMoveOfTheViewer() {
        int flags = ScreenLaunch.flags(MediaActivity.class);

        assertEquals("what is under the media screen is not told that its viewer leaves",
                Intent.FLAG_ACTIVITY_NO_USER_ACTION, flags & Intent.FLAG_ACTIVITY_NO_USER_ACTION);
        assertEquals("opened from a service", Intent.FLAG_ACTIVITY_NEW_TASK,
                flags & Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    @Test public void theReturningMusicDoesNotTellTheClosingVideoThatItsViewerLeft() {
        int flags = ScreenLaunch.flags(MusicActivity.class);

        assertEquals(Intent.FLAG_ACTIVITY_NO_USER_ACTION,
                flags & Intent.FLAG_ACTIVITY_NO_USER_ACTION);
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, flags & Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    /** The mirror still takes the place of what was in front as it always did. */
    @Test public void theMirrorScreenIsOpenedAsItWas() {
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, ScreenLaunch.flags(MirrorActivity.class));
    }
}
