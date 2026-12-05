package tv.mooncast.receiver.media;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.media.DirectMusicClipTest.Fixture;

/** Boundaries between an ended clip, its retained presence and an ordinary playback. */
public class ClipHandoverEdgesTest {
    private static final String YOUTUBE = "com.google.ios.youtube";

    @Test public void stopWhileAClipPlaysNamesNoRetainedSender() {
        for (boolean music : new boolean[] {false, true}) {
            for (boolean unseen : new boolean[] {false, true}) {
                try (Fixture f = new Fixture()) {
                    f.music = music;
                    NotingPlayer first = f.play();
                    f.attach();
                    f.prepare(first);
                    if (unseen) f.leave(false);
                    List<String> devices = new ArrayList<>();
                    f.viewerStop = () -> devices.add(String.valueOf(f.media.keptSenderDevice()));
                    f.media.onViewer(ViewerCommand.STOP);
                    assertEquals("music=" + music + " unseen=" + unseen, List.of("null"), devices);
                }
            }
        }
    }

    @Test public void keptScreenAfterAnEarlierGapOpensANewPresence() {
        try (Fixture f = new Fixture()) {
            f.music = true;
            NotingPlayer first = f.play();
            f.attach();
            f.prepare(first);
            f.leave(false);
            first.reports.onEnd();
            f.main.pass(MusicClips.FOLLOW_MS);
            assertEquals(1, f.sessionCloses);
            NotingPlayer second = f.play();
            assertEquals(2, f.initial.size());
            f.attach();
            f.prepare(second);
            second.reports.onEnd();
            assertTrue(f.media.keepsScreen());
            f.main.pass(500);
            f.media.leaveKeptScreen(f, ScreenStop.VIEWER_LEFT, false, () -> true);
            f.focus.screenInFront(false);
            int requests = f.requests;
            f.play();
            assertEquals("the next clip opens its own media session", 3, f.initial.size());
            assertEquals("and asks for the focus again", requests + 1, f.requests);
        }
    }

    @Test public void otherAppKeptScreenLeftWithHomeRetainsNothing() {
        try (Fixture f = new Fixture()) {
            f.music = true;
            NotingPlayer first = f.play(YOUTUBE, "sender-a");
            f.attach();
            f.prepare(first);
            f.media.onTakenBack();
            f.main.pass(0);
            assertTrue(f.media.keepsScreen());
            f.media.leaveKeptScreen(f, ScreenStop.VIEWER_LEFT, false, () -> true);
            f.focus.screenInFront(false);
            assertFalse("nothing is shown any more", f.media.showing());
            assertNull(f.media.keptSenderDevice());
            f.media.onViewer(ViewerCommand.STOP);
            assertEquals("a Stop finds nothing to end", 0, f.viewerLeft);
        }
    }

    @Test public void directKeptScreenLeftWithHomeShowsNothing() {
        try (Fixture f = new Fixture()) {
            NotingPlayer first = f.play();
            f.attach();
            f.prepare(first);
            f.media.onTakenBack();
            f.main.pass(0);
            assertTrue(f.media.keepsScreen());
            f.media.leaveKeptScreen(f, ScreenStop.VIEWER_LEFT, false, () -> false);
            f.focus.screenInFront(false);
            assertFalse(f.media.showing());
            f.awake = false;
            f.media.onDeviceAsleep();
            assertEquals(0, f.viewerLeft);
            assertEquals(0, f.asleep);
        }
    }

    @Test public void ordinaryKeptScreenLeftWithHomeTellsNoMusicCard() {
        for (String app : new String[] {YOUTUBE, "com.apple.mobilesafari"}) {
            try (Fixture f = new Fixture()) {
                NotingPlayer first = f.play(app, "sender-a");
                f.attach();
                f.prepare(first);
                f.media.onTakenBack();
                f.main.pass(0);
                assertTrue(f.media.keepsScreen());
                f.media.leaveKeptScreen(f, ScreenStop.VIEWER_LEFT, false, () -> false);
                f.focus.screenInFront(false);
                assertEquals(app, List.of(), f.musicCards);
            }
        }
    }

    @Test public void sessionClipWithoutBundleEndsNormally() {
        for (boolean unseen : new boolean[] {false, true}) {
            try (Fixture f = new Fixture()) {
                f.music = true;
                f.media.onPlay(new PlaybackRequest("https://example.test/no-bundle", 0, 0, 1,
                        Map.of()).withSenderSession("play-x").withSenderDevice("0x02005e10abc1"),
                        f.statuses::add);
                f.main.pass(0);
                NotingPlayer first = f.players.get(f.players.size() - 1);
                f.attach();
                f.prepare(first);
                if (unseen) f.leave(false);
                first.reports.onEnd();
                assertTrue(first.released);
                f.main.pass(500);
                NotingPlayer next = f.play();
                assertNotSame(first, next);
            }
        }
    }

    @Test public void pauseAfterLeavingASessionClipKeptScreenDoesNotThrow() {
        try (Fixture f = new Fixture()) {
            f.music = true;
            NotingPlayer first = f.play();
            f.attach();
            f.prepare(first);
            first.reports.onEnd();
            assertTrue(f.media.keepsScreen());
            assertFalse(f.media.onScreenStopped(f, ScreenStop.VIEWER_LEFT, false, () -> true));
            f.focus.screenInFront(false);
            assertNotNull("the remaining wait is kept", f.media.keptSenderDevice());
            f.main.pass(300);
            f.media.onSessionOrder(ViewerCommand.PLAY_PAUSE, true);
            assertFalse(f.media.unseenUnpaused());
            NotingPlayer next = f.play();
            f.prepare(next);
            assertFalse("the next track opens paused", next.running);
            assertEquals(0, f.media.playbackState().rate, 0);
        }
    }

    @Test public void resumeInTheGapPlaysARateZeroFollower() {
        try (Fixture f = new Fixture()) {
            NotingPlayer first = f.play();
            f.attach();
            f.prepare(first);
            f.leave(false);
            first.reports.onEnd();
            f.main.pass(300);
            f.media.onViewer(ViewerCommand.PAUSE);
            f.media.onViewer(ViewerCommand.PLAY);
            f.media.onPlay(new PlaybackRequest("https://example.test/rate-zero", 0, 0, 0,
                    Map.of("clientBundleID", DirectMusicClipTest.MUSIC)).withSenderSession("play-z")
                    .withSenderDevice("0x02005e10abc1"), f.statuses::add);
            f.main.pass(0);
            NotingPlayer next = f.players.get(f.players.size() - 1);
            assertNotSame(first, next);
            assertFalse("it follows in the bubble", next.picturesAtLoad);
            f.prepare(next);
            assertTrue("the viewer's last order was to play", next.running);
        }
    }
}
