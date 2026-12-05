package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.airplay.ReceiverLog;

/** When the screen of a video is kept for the next, for how long, and what it shows. */
public class KeptScreenTest {
    private final HandRunThread thread = new HandRunThread();
    private final List<String> journal = new ArrayList<>();
    private final MediaScreens<MediaPresenter.Screen> screens = new MediaScreens<>();
    /** The causes of failure said, in order, and whether the screen was given back by then. */
    private final List<String> said = new ArrayList<>();
    private final KeptScreen kept = new KeptScreen(thread, new ReceiverLog() {
        @Override public void info(String message) { journal.add(message); }

        @Override public void warn(String message, Throwable cause) { journal.add(message); }
    }, screens, cause -> said.add(cause + " " + screens.content()));
    private int ended;
    private final MediaPresenter.Screen screen = new MediaPresenter.Screen() {
        @Override public void onVideo() {}

        @Override public void onVideoSize(int width, int height) {}

        @Override public void onSoundOnly(boolean soundOnly) {}

        @Override public void onOverlay(Overlay shown) {}

        @Override public void onPhoto(Bitmap photo) {}

        @Override public void onMediaEnded() { ended++; }
    };

    private void videoUp() {
        screens.show(MediaScreens.Content.VIDEO);
        assertTrue(screens.attach(screen));
    }

    @Test public void onlyAVideoWithPicturesItsSenderTookBackOrThatEndedIsKeptOnItsScreen() {
        for (KeptScreen.End end : KeptScreen.End.values()) {
            for (int bits = 0; bits < 8; bits++) {
                boolean up = (bits & 1) != 0;
                boolean pictures = (bits & 2) != 0;
                boolean mirror = (bits & 4) != 0;
                boolean expected = end != KeptScreen.End.OTHER && up && pictures && !mirror;
                assertEquals(end + " up " + up + " pictures " + pictures + " mirror " + mirror,
                        expected, KeptScreen.keeps(end, up, pictures, mirror));
            }
        }
    }

    @Test public void theScreenIsGivenBackOnceNothingFollowedWithinItsTime() {
        videoUp();
        kept.begin();
        thread.pass(KeptScreen.KEPT_MS - 1);
        assertTrue(kept.on());
        assertEquals(0, ended);
        thread.pass(1);
        assertFalse(kept.on());
        assertEquals(1, ended);
        assertEquals(MediaScreens.Content.NONE, screens.content());
        thread.pass(10_000);
        assertEquals("once", 1, ended);
        assertTrue(journal.contains("The screen kept is given back: nothing followed within 1500"
                + " ms"));
    }

    @Test public void aVideoThatFollowsEndsTheTimeOfTheScreenKept() {
        videoUp();
        kept.begin();
        thread.pass(220);
        assertTrue(kept.follows());
        assertFalse(kept.on());
        thread.pass(KeptScreen.KEPT_MS);
        assertEquals(0, ended);
        assertFalse("a second video follows nothing", kept.follows());
        assertEquals(List.of("The screen of the video is kept for what its sender hands over next",
                "The video follows on the screen kept for it, 220 ms after"), journal);
    }

    @Test public void whatEndsTheKeepingGivesTheScreenBackOnce() {
        videoUp();
        kept.begin();
        kept.giveBack("its sender queued a video");
        kept.giveBack("its session ended");
        assertEquals(1, ended);
        thread.pass(KeptScreen.KEPT_MS);
        assertEquals(1, ended);
        assertEquals("The screen kept is given back: its sender queued a video",
                journal.get(journal.size() - 1));
    }

    @Test public void aScreenLeftIsDetachedBeforeItIsGivenBack() {
        videoUp();
        kept.begin();
        List<String> session = new ArrayList<>();
        kept.leave(screen, ScreenStop.VIEWER_LEFT, true, () -> session.add("left"));
        assertEquals("the screen closes itself", 0, ended);
        assertEquals(MediaScreens.Content.NONE, screens.content());
        assertEquals("a screen that closes leaves no session", List.of(), session);
        assertTrue(journal.contains("The screen kept is given back: closed"));

        videoUp();
        kept.begin();
        kept.leave(screen, ScreenStop.DEVICE_TOOK_IT, false, () -> session.add("left"));
        assertEquals("the device leaves the session", List.of("left"), session);
    }

    @Test public void afterARefusalTheScreenIsKeptLongerAndTheFailureSaidOnceItIsBack() {
        videoUp();
        kept.beginAfterFailure(FailureCause.UNSUPPORTED);
        thread.pass(KeptScreen.FAILED_KEPT_MS - 1);
        assertTrue(kept.on());
        assertEquals(List.of(), said);
        thread.pass(1);
        assertEquals(1, ended);
        assertEquals("after the screen", List.of("UNSUPPORTED NONE"), said);
        thread.pass(10_000);
        assertEquals(1, said.size());
        assertTrue(journal.contains("The screen kept is given back: nothing followed within 3000"
                + " ms"));
    }

    @Test public void aVideoThatFollowsARefusalTakesTheScreenAndNothingIsSaid() {
        videoUp();
        kept.beginAfterFailure(FailureCause.UNSUPPORTED);
        thread.pass(2_100);
        assertTrue(kept.follows());
        thread.pass(10_000);
        assertEquals(List.of(), said);
        assertEquals(0, ended);

        // The next video taken back is kept for its own time, with no failure to say.
        kept.begin();
        thread.pass(KeptScreen.KEPT_MS);
        assertEquals(1, ended);
        assertEquals(List.of(), said);
    }

    @Test public void aVideoThatComesLateAfterTheScreenWasGivenBackIsSaid() {
        videoUp();
        kept.begin();
        thread.pass(KeptScreen.KEPT_MS + 300);
        assertFalse(kept.follows());
        assertTrue(journal.contains("A video came 300 ms after the kept screen was given back"));

        journal.clear();
        videoUp();
        kept.begin();
        thread.pass(KeptScreen.KEPT_MS + 11_000);
        assertFalse(kept.follows());
        assertFalse(journal.stream().anyMatch(line -> line.startsWith("A video came")));
    }

    /**
     * The next video shows the ring of MoonCast from its request, and black over the picture
     * before until its own first picture; once it plays, or for a sound, its rules alone.
     */
    @Test public void theVideoThatFollowsShowsTheRingAndBlackUntilItsFirstPicture() {
        OverlayRules rules = new OverlayRules();
        Overlay loading = rules.at(0, PlaybackStatus.LOADING, 0, 0, null, false);
        assertFalse("its rules wait half a second", loading.waiting);
        Overlay over = KeptScreen.onIt(loading, false);
        assertTrue(over.waitInTheMiddle());
        assertTrue(over.covered);
        Overlay drawn = KeptScreen.onIt(loading, true);
        assertTrue("the ring until it plays", drawn.waitInTheMiddle());
        assertFalse("its picture is seen", drawn.covered);

        Overlay playing = rules.at(1_200, PlaybackStatus.PLAYING, 0, 45_000, null, false);
        assertEquals(playing, KeptScreen.onIt(playing, false));
        Overlay sound = new OverlayRules().at(0, PlaybackStatus.LOADING, 0, 0, null, true);
        assertEquals(sound, KeptScreen.onIt(sound, false));
        assertFalse(sound.covered);
    }

    @Test public void theScreenKeptIsDarkWithNothingOverIt() {
        Overlay dark = Overlay.keptDark();
        assertTrue(dark.covered);
        assertEquals(Overlay.Hud.HIDDEN, dark.hud);
        assertFalse(dark.waitInTheMiddle());
        assertFalse(dark.waitInTheCorner());
        assertFalse(dark.networkMessage());
        assertTrue("it keeps the device awake as the video did", dark.awake);
        HudFocus focus = new HudFocus();
        focus.seen(dark);
        assertFalse("no control of the HUD to hide", focus.held());
        assertFalse("black counts", dark.equals(KeptScreen.onIt(
                new OverlayRules().at(0, PlaybackStatus.LOADING, 0, 0, null, false), true)));
    }
}
