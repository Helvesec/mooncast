package tv.mooncast.receiver;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import org.junit.Test;

/** The Android window connects a direct clip to the tested music-card controls. */
public class ClipCardWindowTest {
    private static String source(String name) throws Exception {
        return new String(Files.readAllBytes(
                Path.of("src/main/java/tv/mooncast/receiver/" + name + ".java")),
                StandardCharsets.UTF_8)
                .replaceAll("\\s+", " ");
    }

    private static String clip() throws Exception {
        String window = source("SoundCardWindow");
        return window.substring(window.indexOf("@Override public void forMusicClip("),
                window.indexOf("@Override public void show("));
    }

    @Test public void onlyAClipEnablesTouchAndTheRemoteAfterTheWindowIsShown() throws Exception {
        String window = source("SoundCardWindow");
        int shown = window.indexOf("if (!window.show()) {");
        int clip = window.indexOf("@Override public void forMusicClip(");
        assertTrue(shown >= 0 && clip > shown);
        assertFalse(window.substring(0, clip).contains("new LaidCardRemote("));
        assertFalse(window.substring(0, clip).contains("CardRemoteLink.ON_MAIN.laid("));
        assertTrue(clip().contains("if (lifted || remote != null) return;"));
        assertTrue(clip().contains("CardTouch.wire(context, card);"));
        assertTrue(clip().contains("remote = new LaidCardRemote(card::mark, main::postDelayed, "
                + "() -> true,"));
        assertTrue(clip().contains("ViewConfiguration.getKeyRepeatTimeout(), android.os.SystemClock::uptimeMillis); "
                + "remote.mirrorBar(card::mirroredThumbnail); "
                + "CardRemoteLink.ON_MAIN.laid(remote);"));
    }

    @Test public void clipControlsOpenTheAppAndOrderItsActualPlayer() throws Exception {
        assertTrue(clip().contains("new ClipCardOrders(() -> "
                + "context.startActivity(CardTouch.launch(context)), clipOrder, hide)"));
        assertTrue(source("SessionCards").contains("new SoundCardWindow(context, main, sender, "
                + "volumes, (order, heldMs) -> media.onSessionOrder(order, true, heldMs), log)"));
    }

    @Test public void liftingTheCardDisconnectsAndStopsItsRemoteBeforeItsWindowLeaves()
            throws Exception {
        String window = source("SoundCardWindow");
        String lift = window.substring(window.indexOf("@Override public void lift() {"));
        assertTrue(lift.contains("if (lifted) return; lifted = true;"));
        int disconnected = lift.indexOf("CardRemoteLink.ON_MAIN.lifted(remote);");
        int stopped = lift.indexOf("remote.lifted();");
        int left = lift.indexOf("corner.leave();");
        assertTrue(disconnected > 0 && stopped > disconnected && left > stopped);
        assertTrue(lift.contains("card.setOnClickListener(null);"));
        assertTrue(lift.contains("card.setKeepScreenOn(false);"));
    }

    @Test public void aClipKeepsTheExistingSoundFaceIncludingItsPauseAndSleepRule()
            throws Exception {
        String window = source("SoundCardWindow");
        String show = window.substring(window.indexOf("@Override public void show(Overlay now) {"),
                window.indexOf("@Override public void lift() {"));
        assertTrue(show.contains("SoundFace face = SoundFace.of(now);"));
        assertTrue(show.contains("card.showSound(face, sender);"));
        assertTrue(show.contains("card.setKeepScreenOn(face.keepsAwake);"));
        assertFalse(show.contains("setText("));
        assertFalse(clip().contains("setText("));
    }
}
