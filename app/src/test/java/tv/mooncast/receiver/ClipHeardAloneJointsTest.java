package tv.mooncast.receiver;

import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;

/**
 * How the service joins the clip over the music, heard alone once its viewer went elsewhere,
 * to what does not know of it, read from the source. The rules are tested apart
 * (ScreenTakenTest, NowPlayingTest); here, that the service hands them on. Taken out, no test
 * fell.
 */
public class ClipHeardAloneJointsTest {
    private static String service() throws Exception {
        return new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/ReceiverService.java").toPath()),
                StandardCharsets.UTF_8).replaceAll("\\s+", " ");
    }

    /**
     * The card of the music says the clip plays, its two bars, while it plays unseen, or
     * loads to play. A paused music stream is not mistaken for awaited sound, even when
     * it opened a moment ago; it does not pause a clip heard alone over that music. The rule
     * is SoundPlayingTest's; here, that the service hands it what it knows.
     */
    @Test public void theSoundPlaysWhileTheClipPlaysUnseen() throws Exception {
        assertTrue(service().contains("public boolean soundPlaying() { return SoundPlaying.of("
                + "media.unseenUnpaused(), sink.soundPaused(), desk.soundAwaited(), "
                + "desk.music().soundOpen() && sink.soundArrives(SOUND_GAP_NS), "
                + "desk.music().knownPaused()); }"));
    }

    /** The clip heard alone that ended as the device goes to sleep ends the session under it. */
    @Test public void theClipEndedAsleepEndsTheSessionUnderIt() throws Exception {
        assertTrue(service().contains("@Override public void onClipEndedAsleep() { "
                + "desk.onClipEndedAsleep(); }"));
    }

    /**
     * The clip that becomes heard alone after the display went off asks Android whether the
     * device is awake.
     */
    @Test public void theMediaAskWhetherTheDeviceIsAwake() throws Exception {
        assertTrue(service().contains("@Override public boolean deviceAwake() { "
                + "return displayPower == null || displayPower.on(); }"));
    }

    /** The display that goes off is told to the media: a clip heard alone ends with its session. */
    @Test public void theDisplayOffIsToldToTheMedia() throws Exception {
        assertTrue(service().contains("displayPower.watch(main, this::onDisplayOff, "
                + "this::onDisplayOn);"));
        assertTrue(service().contains("private void onDisplayOff() { announcer.onSleep(); "
                + "media.onDeviceAsleep(); desk.music().onDeviceAsleep(); }"));
    }

    /**
     * The end of the session ends the clip heard alone, which has no screen to end with: told
     * before anything else of the end.
     */
    @Test public void theEndOfTheSessionEndsTheClipHeardAlone() throws Exception {
        assertTrue(service().contains("@Override public void onSession(boolean open) { "
                + "if (!open) media.onSessionEnded(); locks.onSession(open);"));
    }
}
