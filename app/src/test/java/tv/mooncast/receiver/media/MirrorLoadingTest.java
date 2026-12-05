package tv.mooncast.receiver.media;

import static org.junit.Assert.*;

import android.graphics.Bitmap;
import android.view.SurfaceHolder;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.After;
import org.junit.Test;
import tv.mooncast.receiver.MirroredSession;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.airplay.ReceiverLog;

/** The session's actual screen loan reaches the player before a URL asks for a window. */
public class MirrorLoadingTest {
    private final HandRunThread main = new HandRunThread();
    private final List<NotingPlayer> players = new ArrayList<>();
    private final List<PlaybackStatus> statuses = new ArrayList<>();
    private final List<FailureCause> failures = new ArrayList<>();
    private MirroredSession session;
    private int windows;
    private int cards;
    private boolean cardsAllowed = true;
    private final MediaPresenter presenter = new MediaPresenter(main, reports -> {
        NotingPlayer player = new NotingPlayer(reports);
        players.add(player);
        return player;
    }, new MediaPresenter.Host() {
        @Override public void openMediaScreen() { windows++; }
        @Override public void onViewerLeft() {}
        @Override public void onShowing(boolean showing) { session.mediaShowing(showing); }
        @Override public boolean mayLaySoundCards() { return cardsAllowed; }
        @Override public SoundCard laySoundCard() {
            cards++;
            return new SoundCard() {
                @Override public void show(Overlay overlay) {}
                @Override public void lift() {}
            };
        }
        @Override public void sayFailure(FailureCause cause) { failures.add(cause); }
    }, ReceiverLog.NONE, 1920, 1080);
    private final SurfaceHolder surface = (SurfaceHolder) Proxy.newProxyInstance(
            SurfaceHolder.class.getClassLoader(), new Class<?>[] {SurfaceHolder.class},
            (proxy, method, arguments) -> null);

    public MirrorLoadingTest() { session = new MirroredSession(main, presenter); }

    @After public void close() {
        presenter.shutdown();
        session.close();
        main.pass(0);
    }

    private void mirror() {
        session.open();
        main.pass(0);
        assertEquals(1, session.screenRequests);
        assertTrue(session.attach());
        session.cover();
        main.pass(0);
        assertTrue(session.picturesHidden);
    }

    private NotingPlayer play(boolean web) {
        presenter.onPlay(new PlaybackRequest("http://192.0.2.1/media", 0, 0, 1,
                Map.of("clientBundleID", web ? "com.apple.WebKit.GPU" : "video.app")),
                statuses::add);
        main.pass(0);
        return players.get(players.size() - 1);
    }

    private Screen attach() {
        Screen screen = new Screen();
        assertTrue(presenter.attach(screen));
        presenter.setDisplay(surface);
        return screen;
    }

    @Test public void mirroringKeepsItsWindowUntilTheUrlHasPicturesThenReturnsAfterTheVideo() {
        mirror();
        NotingPlayer player = play(false);
        assertEquals(0, windows);
        main.pass(1_000);
        assertEquals(0, windows);
        assertFalse(session.screenEnded);
        player.reports.onLoaded(45_000, 1280, 720);
        assertEquals(1, windows);
        Screen shown = attach();
        assertTrue(session.staysUnder());
        assertTrue(shown.overlay.waitInTheMiddle());
        assertTrue(player.running);
        player.reports.onNews(PlayerNews.FIRST_PICTURE, "");
        assertFalse(shown.overlay.waitInTheMiddle());
        presenter.onTakenBack();
        main.pass(0);
        assertTrue(shown.ended);
        assertFalse(presenter.keepsScreen());
        session.uncover();
        main.pass(0);
        assertEquals(2, session.screenRequests);
        assertFalse(session.picturesHidden);
        assertFalse(session.screenEnded);
        assertEquals(0, session.endRequests);
    }

    @Test public void aWebVideoAlsoWaitsForPicturesAndThenKeepsItsStartHold() {
        mirror();
        NotingPlayer player = play(true);
        main.pass(200);
        assertEquals(0, windows);
        player.reports.onLoaded(45_000, 1280, 720);
        assertEquals(1, windows);
        Screen shown = attach();
        assertTrue(shown.overlay.waitInTheMiddle());
        assertFalse(player.running);
        main.pass(1_300);
        assertTrue(player.running);
    }

    @Test public void pictureSizeCanReleaseTheWindowBeforePreparationFinishes() {
        mirror();
        NotingPlayer player = play(false);
        assertEquals(0, windows);
        player.reports.onPictureSize(1280, 720);
        assertEquals(1, windows);
        assertFalse(player.running);
        assertTrue(attach().overlay.waitInTheMiddle());
    }

    @Test public void aSoundOverMirroringUsesItsCardWithoutOpeningALoadingWindow() {
        mirror();
        NotingPlayer player = play(false);
        assertEquals(0, windows);
        player.reports.onLoaded(45_000, 0, 0);
        main.pass(0);
        assertEquals(0, windows);
        assertEquals(1, cards);
        assertTrue(player.running);
        assertFalse(session.screenEnded);
    }

    @Test public void aProtectedUrlLeavesTheMirrorWindowAlone() {
        mirror();
        NotingPlayer player = play(false);
        assertEquals(0, windows);
        player.reports.onError(FailureCause.PROTECTED, "protected");
        assertEquals(0, windows);
        assertEquals(List.of(FailureCause.PROTECTED), failures);
        assertFalse(presenter.showing());
        session.uncover();
        main.pass(0);
        assertEquals(1, session.screenRequests);
        assertFalse(session.picturesHidden);
        assertFalse(session.screenEnded);
    }

    @Test public void anExistingVideoWindowIsKeptForTheNextUrlOverMirroring() {
        mirror();
        NotingPlayer first = play(false);
        first.reports.onLoaded(45_000, 1280, 720);
        Screen shown = attach();
        first.reports.onNews(PlayerNews.FIRST_PICTURE, "");
        play(false);
        assertEquals(1, windows);
        assertFalse(shown.ended);
        assertTrue(shown.overlay.waitInTheMiddle());
    }

    @Test public void homeAndOtherAppsStillGetTheLoadingWindowAtTheRequest() {
        for (boolean home : new boolean[] {false, true}) {
            presenter.onAppHome(home, false);
            int before = windows;
            play(false);
            assertEquals(before + 1, windows);
            Screen shown = attach();
            assertTrue(shown.overlay.waitInTheMiddle());
            presenter.onStop();
            main.pass(0);
        }
    }

    private static final class Screen implements MediaPresenter.Screen {
        Overlay overlay;
        boolean ended;
        @Override public void onVideo() {}
        @Override public void onVideoSize(int width, int height) {}
        @Override public void onSoundOnly(boolean soundOnly) {}
        @Override public void onOverlay(Overlay shown) { overlay = shown; }
        @Override public void onPhoto(Bitmap photo) {}
        @Override public void onMediaEnded() { ended = true; }
    }
}
