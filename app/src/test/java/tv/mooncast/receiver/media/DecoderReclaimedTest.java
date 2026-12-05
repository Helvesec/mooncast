package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.view.SurfaceHolder;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.PlaybackState;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.music.SoundFocus;

/** A decoder taken back by Android yields playback instead of blaming the content. */
public class DecoderReclaimedTest {
    private static final class Screen implements MediaPresenter.Screen {
        int ended;
        @Override public void onVideo() {}
        @Override public void onVideoSize(int width, int height) {}
        @Override public void onSoundOnly(boolean sound) {}
        @Override public void onOverlay(Overlay shown) {}
        @Override public void onPhoto(Bitmap photo) {}
        @Override public void onMediaEnded() { ended++; }
    }

    private static final class Fixture implements MediaPresenter.Host, SoundFocus.Platform,
            Presence.Session {
        final HandRunThread main = new HandRunThread();
        final List<NotingPlayer> players = new ArrayList<>();
        final List<PlaybackStatus> told = new ArrayList<>();
        final List<FailureCause> failures = new ArrayList<>();
        final List<String> events = new ArrayList<>();
        final Screen screen = new Screen();
        final SurfaceHolder surface = (SurfaceHolder) Proxy.newProxyInstance(
                SurfaceHolder.class.getClassLoader(), new Class<?>[] {SurfaceHolder.class},
                (proxy, method, arguments) -> null);
        final MediaPresenter presenter = new MediaPresenter(main, reports -> {
            NotingPlayer player = new NotingPlayer(reports);
            players.add(player);
            return player;
        }, this, ReceiverLog.NONE, 1920, 1080);
        final Presence presence = presenter.presentOn(this, this);
        int screensAsked;
        int yielded;
        int viewerLeft;
        int sessionsClosed;
        int requests;
        int abandoned;

        Fixture() { presenter.trial().holdStarts(0); }
        @Override public void openMediaScreen() { screensAsked++; }
        @Override public void onViewerLeft() { viewerLeft++; }
        @Override public void onPlaybackTaken() {
            yielded++;
            events.add("yield");
        }
        @Override public void onShowing(boolean showing) {
            if (!showing) events.add("screen given back");
        }
        @Override public void sayFailure(FailureCause cause) { failures.add(cause); }
        @Override public boolean request() { requests++; return true; }
        @Override public void abandon() { abandoned++; }
        @Override public void open(SessionFacts initial) {}
        @Override public void say(SessionFacts facts) {}
        @Override public void close() { sessionsClosed++; }

        NotingPlayer play() {
            presenter.onPlay(new PlaybackRequest("https://cdn.example/clip.mp4", 0, 0, 1,
                    Collections.emptyMap()), told::add);
            main.pass(0);
            return players.get(players.size() - 1);
        }

        void attach() {
            assertTrue(presenter.attach(screen));
            presenter.setDisplay(surface);
        }

        void prepared(NotingPlayer player, boolean drawn) {
            player.reports.onLoaded(45_000, 1280, 720);
            if (drawn) player.reports.onNews(PlayerNews.FIRST_PICTURE, "");
            assertTrue(player.running);
        }

        void error(NotingPlayer player, int code) {
            player.reports.onError(Failures.ofMedia3(code, false, 0, null,
                    ClockDoubt.WRITTEN_MS), "media3 error " + code);
        }

        void assertYielded(NotingPlayer player) {
            assertEquals("the sender session must end too", 1, yielded);
            assertEquals("this is not a viewer departure", 0, viewerLeft);
            assertTrue(player.released);
            assertFalse(player.running);
            assertFalse(presenter.showing());
            assertFalse(presenter.keepsScreen());
            assertEquals(0, presenter.playing());
            assertSame(PlaybackState.NOT_READY, presenter.playbackState());
            assertEquals(PlaybackStatus.FAILED, told.get(told.size() - 1));
            assertEquals(players.size(), sessionsClosed);
            assertEquals(requests, abandoned);
            assertTrue("no failure card", failures.isEmpty());
            assertEquals(List.of("yield", "screen given back"), events);
            assertFalse("a window still arriving has nothing to show",
                    presenter.attach(new Screen()));
            int opened = screensAsked;
            error(player, 4006);
            presence.onRegained();
            presence.onLost();
            main.pass(60_000);
            assertEquals("no delayed failure card", List.of(), failures);
            assertEquals("no late window request", opened, screensAsked);
            assertEquals("late player/focus news cannot yield twice", 1, yielded);
        }

        void shutdown() { presenter.shutdown(); }
    }

    @Test public void aReclaimedDecoderYieldsDuringLoadingBeforeOrAfterTheWindowArrives() {
        for (boolean attached : new boolean[] {false, true}) {
            Fixture f = new Fixture();
            try {
                NotingPlayer player = f.play();
                if (attached) f.attach();
                f.error(player, 4006);
                f.assertYielded(player);
                assertEquals(attached ? 1 : 0, f.screen.ended);
            } finally { f.shutdown(); }
        }
    }

    @Test public void aReclaimedDecoderYieldsAfterPicturesWereShown() {
        Fixture f = new Fixture();
        try {
            NotingPlayer player = f.play();
            f.attach();
            f.prepared(player, true);
            f.error(player, 4006);
            f.assertYielded(player);
            assertEquals(1, f.screen.ended);
        } finally { f.shutdown(); }
    }

    @Test public void aReclaimedDecoderYieldsTheClipHeardWithoutItsScreen() {
        Fixture f = new Fixture();
        try {
            NotingPlayer player = f.play();
            f.attach();
            f.prepared(player, true);
            f.presenter.clearDisplay(f.surface);
            assertFalse(f.presenter.onScreenStopped(f.screen, ScreenStop.VIEWER_LEFT,
                    false, () -> true));
            assertTrue(f.presenter.unseenUnpaused());
            assertTrue(player.running);
            assertEquals(1, f.screen.ended);
            f.events.clear();
            f.error(player, 4006);
            f.assertYielded(player);
            assertFalse(f.presenter.unseenUnpaused());
        } finally { f.shutdown(); }
    }

    @Test public void aReclaimedDecoderClosesTheKeptScreenBeforeTheFollowingFirstPicture() {
        for (boolean previousDrawn : new boolean[] {false, true}) {
            for (boolean nextPrepared : new boolean[] {false, true}) {
                Fixture f = new Fixture();
                try {
                    NotingPlayer first = f.play();
                    f.attach();
                    f.prepared(first, previousDrawn);
                    first.reports.onEnd();
                    assertTrue(f.presenter.keepsScreen());
                    f.main.pass(200);
                    NotingPlayer next = f.play();
                    assertEquals("the next video uses the kept window", 1, f.screensAsked);
                    assertTrue(next.onScreen);
                    if (nextPrepared) f.prepared(next, false);
                    f.error(next, 4006);
                    f.assertYielded(next);
                    assertEquals("no renewed hold for a reclaimed decoder", 1, f.screen.ended);
                } finally { f.shutdown(); }
            }
        }
    }

    @Test public void aTrueUnsupportedFormatStillGetsItsFailureCard() {
        for (int code : new int[] {3002, 4003, 4005}) {
            Fixture f = new Fixture();
            try {
                NotingPlayer player = f.play();
                f.attach();
                f.error(player, code);
                assertEquals(List.of(FailureCause.UNSUPPORTED), f.failures);
                assertEquals(0, f.yielded);
                assertEquals(1, f.screen.ended);
                assertTrue(player.released);
            } finally { f.shutdown(); }
        }
    }

    @Test public void aTrueUnsupportedFollowingVideoKeepsTheExistingDelayedNotice() {
        Fixture f = new Fixture();
        try {
            NotingPlayer first = f.play();
            f.attach();
            f.prepared(first, true);
            first.reports.onEnd();
            NotingPlayer next = f.play();
            f.error(next, 4003);
            assertTrue(f.presenter.keepsScreen());
            assertEquals(0, f.screen.ended);
            assertTrue(f.failures.isEmpty());
            f.main.pass(KeptScreen.FAILED_KEPT_MS);
            assertEquals(1, f.screen.ended);
            assertEquals(List.of(FailureCause.UNSUPPORTED), f.failures);
            assertEquals(0, f.yielded);
        } finally { f.shutdown(); }
    }
}
