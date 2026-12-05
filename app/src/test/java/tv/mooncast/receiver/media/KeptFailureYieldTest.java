package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.view.SurfaceHolder;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.music.SoundFocus;

/** A failed following clip cannot retain its screen or its failure after playback yields. */
public class KeptFailureYieldTest {
    private static final class Screen implements MediaPresenter.Screen {
        int ended;
        @Override public void onVideo() {}
        @Override public void onVideoSize(int width, int height) {}
        @Override public void onSoundOnly(boolean sound) {}
        @Override public void onOverlay(Overlay shown) {}
        @Override public void onPhoto(Bitmap photo) {}
        @Override public void onMediaEnded() { ended++; }
    }

    private final HandRunThread main = new HandRunThread();
    private final List<NotingPlayer> players = new ArrayList<>();
    private final List<FailureCause> failures = new ArrayList<>();
    private int yielded;
    private final Screen screen = new Screen();
    private final SurfaceHolder surface = (SurfaceHolder) Proxy.newProxyInstance(
            SurfaceHolder.class.getClassLoader(), new Class<?>[] {SurfaceHolder.class},
            (proxy, method, arguments) -> null);
    private final MediaPresenter presenter = new MediaPresenter(main, reports -> {
        NotingPlayer player = new NotingPlayer(reports);
        players.add(player);
        return player;
    }, new MediaPresenter.Host() {
        @Override public void openMediaScreen() {}
        @Override public void onViewerLeft() {}
        @Override public void onPlaybackTaken() { yielded++; }
        @Override public void sayFailure(FailureCause cause) { failures.add(cause); }
    }, ReceiverLog.NONE, 1920, 1080);

    @Before public void presentWithoutHoldingTheStart() {
        presenter.presentOn(new Presence.Session() {
            @Override public void open(SessionFacts initial) {}
            @Override public void say(SessionFacts facts) {}
            @Override public void close() {}
        }, new SoundFocus.Platform() {
            @Override public boolean request() { return true; }
            @Override public void abandon() {}
        });
        presenter.trial().holdStarts(0);
    }

    @After public void closePresenter() { presenter.shutdown(); }

    private NotingPlayer play() {
        presenter.onPlay(new PlaybackRequest("https://cdn.example/clip.mp4", 0, 0, 1,
                Collections.emptyMap()), status -> {});
        main.pass(0);
        return players.get(players.size() - 1);
    }

    private void failFollowingClip() {
        NotingPlayer first = play();
        assertTrue(presenter.attach(screen));
        presenter.setDisplay(surface);
        first.reports.onLoaded(45_000, 1280, 720);
        first.reports.onNews(PlayerNews.FIRST_PICTURE, "");
        first.reports.onEnd();
        assertTrue(presenter.keepsScreen());
        NotingPlayer next = play();
        next.reports.onError(Failures.ofMedia3(4003, false, 0, null, ClockDoubt.WRITTEN_MS),
                "media3 error 4003");
        assertTrue("the failed follower keeps the screen", presenter.keepsScreen());
        assertTrue(failures.isEmpty());
    }

    @Test public void yieldingDuringTheFailedKeepClosesItAndCancelsTheFailure() {
        failFollowingClip();
        presenter.yieldPlayback();
        assertEquals(1, yielded);
        assertFalse("the keep ends as soon as playback yields", presenter.keepsScreen());
        assertEquals(1, screen.ended);
        main.pass(KeptScreen.FAILED_KEPT_MS + 1_000);
        assertTrue("no late failure card after the yield", failures.isEmpty());
        assertFalse(presenter.keepsScreen());
        assertEquals(1, screen.ended);
    }

    @Test public void withoutAYieldTheFailureIsSaidAfterTheKeptScreenCloses() {
        failFollowingClip();
        main.pass(KeptScreen.FAILED_KEPT_MS - 1);
        assertTrue(failures.isEmpty());
        assertEquals(0, screen.ended);
        main.pass(1);
        assertFalse(presenter.keepsScreen());
        assertEquals(1, screen.ended);
        assertEquals(List.of(FailureCause.UNSUPPORTED), failures);
        assertEquals(0, yielded);
    }
}
