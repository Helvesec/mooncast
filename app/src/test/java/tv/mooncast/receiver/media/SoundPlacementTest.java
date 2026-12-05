package tv.mooncast.receiver.media;

import static org.junit.Assert.*;

import android.graphics.Bitmap;
import android.view.SurfaceHolder;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.ReceiverLog;

/** Preparation chooses a sound's place once; later reports do not ask for it again. */
public class SoundPlacementTest {
    private static final class Screen implements MediaPresenter.Screen {
        int ended;
        @Override public void onVideo() {}
        @Override public void onVideoSize(int width, int height) {}
        @Override public void onSoundOnly(boolean sound) {}
        @Override public void onOverlay(Overlay shown) {}
        @Override public void onPhoto(Bitmap photo) {}
        @Override public void onMediaEnded() { ended++; }
    }

    private static final class Fixture implements AutoCloseable {
        final HandRunThread main = new HandRunThread();
        final List<NotingPlayer> players = new ArrayList<>();
        int requested;
        int cards;
        int lifted;
        boolean refusesCard;
        final SurfaceHolder surface = (SurfaceHolder) Proxy.newProxyInstance(
                SurfaceHolder.class.getClassLoader(), new Class<?>[] {SurfaceHolder.class},
                (proxy, method, arguments) -> null);
        final MediaPresenter presenter = new MediaPresenter(main, reports -> {
            NotingPlayer player = new NotingPlayer(reports);
            players.add(player);
            return player;
        }, new MediaPresenter.Host() {
            @Override public void openMediaScreen() { requested++; }
            @Override public void onViewerLeft() {}
            @Override public boolean mayLaySoundCards() { return true; }
            @Override public SoundCard laySoundCard() {
                cards++;
                if (refusesCard) return null;
                return new SoundCard() {
                    @Override public void show(Overlay shown) {}
                    @Override public void lift() { lifted++; }
                };
            }
        }, ReceiverLog.NONE, 1920, 1080);

        NotingPlayer play(boolean web) {
            presenter.onPlay(new PlaybackRequest("http://192.0.2.1/sound", 0, 0, 1,
                    Map.of("clientBundleID", web ? "com.apple.WebKit.GPU" : "music.app")),
                    ignored -> {});
            main.pass(0);
            return players.get(players.size() - 1);
        }

        void scene(boolean home, boolean shown) {
            if (home) presenter.onAppHome(shown, !shown);
            else presenter.onMusicScreenInFront(shown);
        }

        void report(NotingPlayer player, int which) {
            switch (which) {
                case 0: presenter.onRate(0); break;
                case 1: presenter.onRate(1); break;
                case 2: player.reports.onTitle("A sound"); break;
                case 3: player.reports.onTracks(HudTracks.UNKNOWN); break;
                case 4: player.reports.onNews(PlayerNews.STALLED, ""); break;
                case 5: player.reports.onNews(PlayerNews.RESUMED, ""); break;
                default: throw new AssertionError(which);
            }
            main.pass(0);
        }

        @Override public void close() { presenter.shutdown(); }
    }

    @Test public void aSoundTakenFromItsCardKeepsItsScreenAfterTheSceneGoesBehind() {
        for (boolean home : new boolean[] {false, true}) {
            for (boolean surfaceFirst : new boolean[] {false, true}) {
                try (Fixture f = new Fixture()) {
                    NotingPlayer player = f.play(false);
                    player.reports.onLoaded(40_000, 0, 0);
                    assertEquals(1, f.cards);
                    f.scene(home, true);
                    assertEquals(2, f.requested);
                    assertEquals(1, f.lifted);
                    Screen screen = new Screen();
                    assertTrue(f.presenter.attach(screen));
                    if (surfaceFirst) f.presenter.setDisplay(f.surface);
                    f.scene(home, false);
                    if (!surfaceFirst) f.presenter.setDisplay(f.surface);
                    for (int round = 0; round < 3; round++) {
                        for (int report = 0; report < 6; report++) {
                            f.report(player, report);
                            assertEquals("a later report must not request another card", 1, f.cards);
                            assertEquals(2, f.requested);
                            assertEquals("the promoted screen stays", 0, screen.ended);
                        }
                    }
                }
            }
        }
    }

    @Test public void aRefusedCardIsNotAskedAgainAtTheSameOrLaterPlayerReport() {
        for (boolean web : new boolean[] {false, true}) {
            try (Fixture f = new Fixture()) {
                f.refusesCard = true;
                NotingPlayer player = f.play(web);
                Screen screen = new Screen();
                assertTrue(f.presenter.attach(screen));
                f.presenter.setDisplay(f.surface);
                f.main.pass(200);
                player.reports.onLoaded(40_000, 0, 0);
                assertEquals("one attempt at preparation", 1, f.cards);
                f.main.pass(1_300);
                for (int report = 0; report < 6; report++) {
                    f.report(player, report);
                    assertEquals(1, f.cards);
                    assertEquals(1, f.requested);
                    assertEquals(0, screen.ended);
                }
            }
        }
    }

    @Test public void theNextSoundMakesItsOwnPlacementDecision() {
        try (Fixture f = new Fixture()) {
            f.play(false).reports.onLoaded(40_000, 0, 0);
            assertEquals(1, f.cards);
            f.presenter.onStop();
            f.main.pass(0);
            f.play(false).reports.onLoaded(40_000, 0, 0);
            assertEquals(2, f.cards);
            assertEquals(1, f.lifted);
        }
    }
}
