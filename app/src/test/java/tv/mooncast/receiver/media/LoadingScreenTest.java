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
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderResources;

/** Request, preparation, first picture and window arrival are separate events. */
public class LoadingScreenTest {
    private final HandRunThread main = new HandRunThread();
    private final List<NotingPlayer> players = new ArrayList<>();
    private final List<PlaybackStatus> told = new ArrayList<>();
    private final List<FailureCause> failures = new ArrayList<>();
    private int requested;
    private int cards;
    private boolean cardsAllowed = true;
    private Relays.Host relay;
    private final MediaPresenter presenter = new MediaPresenter(main, reports -> {
        NotingPlayer made = new NotingPlayer(reports);
        players.add(made);
        return made;
    }, new Relays() {
        @Override public Relay open(String address, SenderResources sender, Host host) {
            relay = host;
            return () -> {};
        }
        @Override public Relay look(String address, SenderResources sender, Host host) {
            relay = host;
            return () -> {};
        }
    }, new MediaPresenter.Host() {
        @Override public void openMediaScreen() { requested++; }
        @Override public void onViewerLeft() {}
        @Override public boolean mayLaySoundCards() { return cardsAllowed; }
        @Override public SoundCard laySoundCard() {
            cards++;
            return new SoundCard() {
                @Override public void show(Overlay shown) {}
                @Override public void lift() {}
            };
        }
        @Override public void sayFailure(FailureCause cause) { failures.add(cause); }
    }, ReceiverLog.NONE, 1920, 1080);
    private final SurfaceHolder surface = (SurfaceHolder) Proxy.newProxyInstance(
            SurfaceHolder.class.getClassLoader(), new Class<?>[] {SurfaceHolder.class},
            (proxy, method, arguments) -> null);

    private static final class Screen implements MediaPresenter.Screen {
        Overlay last;
        boolean ended;
        @Override public void onVideo() {}
        @Override public void onVideoSize(int width, int height) {}
        @Override public void onSoundOnly(boolean sound) {}
        @Override public void onOverlay(Overlay shown) { last = shown; }
        @Override public void onPhoto(Bitmap photo) {}
        @Override public void onMediaEnded() { ended = true; }
    }

    @After public void close() { presenter.shutdown(); }

    private NotingPlayer play(String address, boolean web) {
        return play(address, web, 1);
    }

    private NotingPlayer play(String address, boolean web, double rate) {
        presenter.onPlay(new PlaybackRequest(address, 0, 0, rate,
                Map.of("clientBundleID", web ? "com.apple.WebKit.GPU" : "video.app")),
                told::add, (location, waitMs) -> { throw new AssertionError(); });
        main.pass(0);
        return players.get(players.size() - 1);
    }

    private Screen attach() {
        Screen screen = new Screen();
        assertTrue(presenter.attach(screen));
        presenter.setDisplay(surface);
        return screen;
    }

    @Test public void aRequestOpensTheLoadingScreenBeforePreparationOverOtherApps() {
        for (boolean allowed : new boolean[] {false, true}) {
            cardsAllowed = allowed;
            int before = requested;
            NotingPlayer player = play("http://192.0.2.1/clip", false);
            assertEquals(before + 1, requested);
            Screen screen = attach();
            assertTrue("visible from arrival, without a timer", screen.last.waitInTheMiddle());
            assertEquals(Overlay.Hud.HIDDEN, screen.last.hud);
            assertFalse(player.running);
            main.pass(1_000);
            player.reports.onLoaded(45_000, 1280, 720);
            assertTrue("native apps have no web start hold", player.running);
            assertTrue("preparation is not a drawn picture", screen.last.waitInTheMiddle());
            player.reports.onNews(PlayerNews.FIRST_PICTURE, "");
            assertFalse(screen.last.waitInTheMiddle());
            presenter.onStop();
            main.pass(0);
            presenter.giveKeptScreenBack("test ends the session");
        }
    }

    @Test public void musicKeepsItsScreenUntilTheClipIsKnown() {
        for (boolean allowed : new boolean[] {false, true}) {
            cardsAllowed = allowed;
            presenter.onMusicScreenInFront(true);
            int before = requested;
            NotingPlayer player = play("http://192.0.2.1/clip", false);
            main.pass(1_000);
            assertEquals("the music already covers the launcher", before, requested);
            player.reports.onVideoTrack();
            assertEquals("a track is not preparation", before, requested);
            player.reports.onTracks(HudTracks.UNKNOWN);
            player.reports.onTitle("Clip");
            assertEquals("later reports still leave the music in front", before, requested);
            player.reports.onLoaded(45_000, 0, 0);
            assertEquals("the known video track counts once prepared", before + 1, requested);
            Screen screen = attach();
            assertTrue(screen.last.waitInTheMiddle());
            player.reports.onNews(PlayerNews.FIRST_PICTURE, "");
            assertFalse(screen.last.waitInTheMiddle());
            presenter.onStop();
            main.pass(0);
            presenter.giveKeptScreenBack("test ends the session");
        }
    }

    @Test public void aWebSoundLeavesTheLoadingScreenAsSoonAsPreparationIdentifiesIt() {
        NotingPlayer sound = play("http://192.0.2.1/item", true);
        assertEquals(1, requested);
        Screen screen = attach();
        main.pass(200);
        assertTrue(screen.last.waitInTheMiddle());
        sound.reports.onLoaded(45_000, 0, 0);
        assertTrue("preparation closes the window, attached at t=0 in this test", screen.ended);
        assertEquals(1, cards);
        assertFalse("the protocol hold remains", sound.running);
        assertEquals(List.of(PlaybackStatus.LOADING), told);
        main.pass(1_299);
        assertFalse(sound.running);
        main.pass(1);
        assertTrue(sound.running);
        assertEquals(1, requested);
    }

    @Test public void picturesReportedAfterAnEarlySoundCardTakeItsScreenBack() {
        NotingPlayer player = play("http://192.0.2.1/item", true);
        Screen loading = attach();
        main.pass(200);
        player.reports.onLoaded(45_000, 0, 0);
        assertTrue(loading.ended);
        presenter.clearDisplay(surface);
        player.reports.onPictureSize(1280, 720);
        assertEquals(2, requested);
        Screen pictures = attach();
        assertTrue(pictures.last.waitInTheMiddle());
        assertFalse(player.running);
        main.pass(1_300);
        assertTrue(player.running);
        player.reports.onNews(PlayerNews.FIRST_PICTURE, "");
        assertFalse(pictures.last.waitInTheMiddle());
    }

    @Test public void theFollowingVideoKeepsTheWindowAndCoversTheOldPictureUntilItsOwn() {
        NotingPlayer first = play("http://192.0.2.1/first", false);
        Screen screen = attach();
        first.reports.onLoaded(45_000, 1280, 720);
        first.reports.onNews(PlayerNews.FIRST_PICTURE, "");
        presenter.onTakenBack();
        main.pass(150);
        assertFalse(screen.ended);
        NotingPlayer next = play("http://192.0.2.1/next", false);
        assertEquals("the retained window is reused", 1, requested);
        assertTrue(screen.last.waitInTheMiddle());
        assertTrue(screen.last.covered);
        next.reports.onLoaded(45_000, 1280, 720);
        assertTrue(screen.last.waitInTheMiddle());
        assertTrue("preparation must not reveal the old frame", screen.last.covered);
        next.reports.onNews(PlayerNews.FIRST_PICTURE, "");
        assertFalse(screen.last.waitInTheMiddle());
        assertFalse(screen.last.covered);
    }

    @Test public void aSenderRelayOpensTheScreenBeforeItHasAnyPlaylist() {
        NotingPlayer player = play("mlhls://localhost/item/master.m3u8", false);
        assertNotNull(relay);
        assertNull(player.location);
        assertEquals(1, requested);
        assertTrue(attach().last.waitInTheMiddle());
    }

    @Test public void aWebPageOpensImmediatelyButKeepsItsProtocolStartHold() {
        NotingPlayer player = play("http://192.0.2.1/clip", true);
        assertEquals(1, requested);
        Screen screen = attach();
        assertTrue(screen.last.waitInTheMiddle());
        player.reports.onLoaded(45_000, 1280, 720);
        main.pass(1_499);
        assertFalse(player.running);
        assertEquals(List.of(PlaybackStatus.LOADING), told);
        main.pass(1);
        assertTrue(player.running);
        assertTrue(screen.last.waitInTheMiddle());
        player.reports.onNews(PlayerNews.FIRST_PICTURE, "");
        assertFalse(screen.last.waitInTheMiddle());
    }

    @Test public void aDiscoveredSoundReleasesTheLoadingScreenAndStoppingItOpensNothing() {
        NotingPlayer player = play("http://192.0.2.1/item", false);
        Screen screen = attach();
        assertTrue(screen.last.waitInTheMiddle());
        player.reports.onLoaded(45_000, 0, 0);
        assertTrue(player.running);
        assertEquals(1, cards);
        assertTrue(screen.ended);
        assertFalse(presenter.attach(new Screen()));
        presenter.onStop();
        main.pass(60_000);
        assertEquals(1, requested);
        assertFalse(presenter.showing());
    }

    @Test public void aPauseBeforeTheFirstPictureKeepsItsBarInsteadOfTheLoadingRing() {
        NotingPlayer player = play("http://192.0.2.1/clip", false, 0);
        Screen screen = attach();
        player.reports.onLoaded(45_000, 1280, 720);
        assertEquals(Overlay.Hud.HIDDEN, screen.last.hud);
        assertFalse(screen.last.waitInTheMiddle());
        main.pass(499);
        assertEquals(Overlay.Hud.HIDDEN, screen.last.hud);
        main.pass(1);
        assertEquals(PlaybackStatus.PAUSED, told.get(told.size() - 1));
        assertFalse(screen.last.waitInTheMiddle());
        assertFalse(screen.last.waitInTheCorner());
        assertEquals(Overlay.Hud.FULL, screen.last.hud);
    }

    @Test public void aJumpBeforeTheFirstPictureShowsItsHudThenReturnsToLoading() {
        NotingPlayer player = play("http://192.0.2.1/clip", false);
        Screen screen = attach();
        player.latestMs = 45_000;
        player.reports.onLoaded(45_000, 1280, 720);
        main.pass(1_100);
        presenter.onViewer(ViewerCommand.FORWARD);
        assertEquals(List.of(10_000L), player.moves);
        assertEquals(Overlay.Hud.MINIMAL, screen.last.hud);
        assertFalse(screen.last.waitInTheMiddle());
        player.reports.onMoved();
        main.pass(OverlayRules.MINIMAL_MS + 250);
        assertTrue(screen.last.waitInTheMiddle());
        assertEquals(Overlay.Hud.HIDDEN, screen.last.hud);
    }

    @Test public void aWaitBeforeTheFirstPictureKeepsItsRingUnderTheRequestedHud() {
        for (boolean full : new boolean[] {false, true}) {
            NotingPlayer player = play("http://192.0.2.1/clip", false);
            Screen screen = attach();
            player.reports.onLoaded(45_000, 1280, 720);
            main.pass(1_100);
            if (full) presenter.onViewer(ViewerCommand.SHOW_HUD);
            else presenter.onViewer(ViewerCommand.FORWARD);
            Overlay.Hud hud = full ? Overlay.Hud.FULL : Overlay.Hud.MINIMAL;
            assertEquals(hud, screen.last.hud);
            assertFalse(screen.last.waitInTheMiddle());
            player.reports.onNews(PlayerNews.STALLED, "");
            main.pass(250);
            assertEquals(hud, screen.last.hud);
            assertFalse(screen.last.waiting);
            main.pass(500);
            assertEquals(hud, screen.last.hud);
            assertTrue("waiting remains visible beneath the controls", screen.last.waitInTheCorner());
            assertFalse(screen.last.waitInTheMiddle());
            main.pass(OverlayRules.FULL_LINGERS_MS);
            assertEquals("waiting holds the HUD", hud, screen.last.hud);
            assertTrue(screen.last.waitInTheCorner());
            presenter.onStop();
            main.pass(0);
            presenter.giveKeptScreenBack("test ends the session");
        }
    }

    @Test public void protectedContentClosesAnArrivedScreenAndRejectsALateOne() {
        for (boolean arrived : new boolean[] {true, false}) {
            int before = requested;
            NotingPlayer player = play("http://192.0.2.1/protected", false);
            assertEquals("the window is requested at play, before any refusal", before + 1, requested);
            Screen screen = arrived ? attach() : new Screen();
            if (arrived) assertTrue(screen.last.waitInTheMiddle());
            player.reports.onError(FailureCause.PROTECTED, "content is protected");
            relay.onRelayFailed(FailureCause.PROTECTED, "content is protected");
            assertTrue(player.released);
            if (arrived) assertTrue(screen.ended);
            assertFalse(presenter.showing());
            assertFalse(presenter.attach(new Screen()));
            assertEquals(PlaybackStatus.FAILED, told.get(told.size() - 1));
            main.pass(MediaPresenter.SCREEN_LIMIT_MS + 1);
            assertEquals("a refused video does not request its window again", before + 1, requested);
        }
        assertEquals(List.of(FailureCause.PROTECTED, FailureCause.PROTECTED), failures);
    }
}
