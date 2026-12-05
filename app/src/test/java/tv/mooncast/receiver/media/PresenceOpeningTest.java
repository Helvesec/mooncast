package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.view.SurfaceHolder;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.music.SoundFocus;

/** The device knows what loads before focus or a window can cover another app. */
public class PresenceOpeningTest {
    private static final class Session implements Presence.Session {
        final List<String> events;
        final List<SessionFacts> opened = new ArrayList<>();
        final List<SessionFacts> updates = new ArrayList<>();
        SessionFacts current;
        int closed;

        Session(List<String> events) { this.events = events; }

        @Override public void open(SessionFacts initial) {
            assertNull("replacement closes the previous session first", current);
            assertNotNull("activation requires its first state", initial);
            assertEquals(PlaybackStatus.LOADING, initial.status);
            current = initial;
            opened.add(initial);
            events.add("open");
        }

        @Override public void say(SessionFacts facts) {
            assertNotNull("a closed session receives no later report", current);
            current = facts;
            updates.add(facts);
            events.add("say " + facts.status);
        }

        @Override public void close() {
            assertNotNull("each opened session closes once", current);
            current = null;
            closed++;
            events.add("close");
        }
    }

    private static final class Screen implements MediaPresenter.Screen {
        int ended;
        Overlay last;
        @Override public void onVideo() {}
        @Override public void onVideoSize(int width, int height) {}
        @Override public void onSoundOnly(boolean sound) {}
        @Override public void onOverlay(Overlay shown) { last = shown; }
        @Override public void onPhoto(Bitmap photo) {}
        @Override public void onMediaEnded() { ended++; }
    }

    private static final class Fixture implements MediaPresenter.Host, AutoCloseable {
        final HandRunThread main = new HandRunThread();
        final List<String> events = new ArrayList<>();
        final Session session = new Session(events);
        final List<NotingPlayer> players = new ArrayList<>();
        final List<PlaybackStatus> told = new ArrayList<>();
        final Screen screen = new Screen();
        final SurfaceHolder surface = (SurfaceHolder) Proxy.newProxyInstance(
                SurfaceHolder.class.getClassLoader(), new Class<?>[] {SurfaceHolder.class},
                (proxy, method, arguments) -> null);
        final MediaPresenter presenter;
        boolean cardsAllowed;
        int windows;
        int cards;
        int abandoned;

        Fixture(boolean cardsAllowed) {
            this.cardsAllowed = cardsAllowed;
            presenter = new MediaPresenter(main, reports -> {
                NotingPlayer player = new NotingPlayer(reports);
                players.add(player);
                return player;
            }, this, ReceiverLog.NONE, 1920, 1080);
            presenter.presentOn(session, new SoundFocus.Platform() {
                @Override public boolean request() {
                    assertNotNull("the session has a state before focus is requested",
                            session.current);
                    events.add("focus");
                    return true;
                }
                @Override public void abandon() { abandoned++; }
            });
        }

        @Override public void openMediaScreen() {
            assertNotNull("the session has a state before its window is requested",
                    session.current);
            windows++;
            events.add("window");
        }
        @Override public void onViewerLeft() {}
        @Override public boolean mayLaySoundCards() { return cardsAllowed; }
        @Override public SoundCard laySoundCard() {
            cards++;
            return new SoundCard() {
                @Override public void show(Overlay shown) {}
                @Override public void lift() {}
            };
        }
        @Override public void close() { presenter.shutdown(); }

        NotingPlayer request(boolean web, double start, double rate) {
            presenter.onPlay(new PlaybackRequest("http://192.0.2.1/item", 0, start, rate,
                    Map.of("clientBundleID", web ? "com.apple.WebKit.GPU" : "video.app")),
                    told::add);
            main.pass(0);
            return players.get(players.size() - 1);
        }

        void attach() {
            assertTrue(presenter.attach(screen));
            presenter.setDisplay(surface);
        }

        void videoReady(NotingPlayer player) {
            player.reports.onLoaded(45_000, 1280, 720);
            player.reports.onNews(PlayerNews.FIRST_PICTURE, "");
        }
    }

    private static void loadingAt(SessionFacts facts, long startMs) {
        assertEquals(PlaybackStatus.LOADING, facts.status);
        assertEquals(startMs, facts.positionMs);
        assertEquals(0, facts.durationMs);
        assertEquals(0, facts.speed, 0);
        assertFalse(facts.moves);
        assertNull(facts.title);
        assertNull(facts.artist);
        assertNull(facts.origin);
        assertFalse(facts.named);
    }

    @Test public void openingCarriesTheRequestedStartBeforeFocusAndTheLoadingWindow() {
        for (boolean web : new boolean[] {false, true}) {
            for (double rate : new double[] {0, 1.5}) {
                try (Fixture f = new Fixture(true)) {
                    f.main.pass(42_000);
                    NotingPlayer player = f.request(web, 5.233, rate);
                    assertEquals(1, f.session.opened.size());
                    loadingAt(f.session.opened.get(0), 5_233);
                    assertEquals(List.of("open", "focus", "window"), f.events);
                    assertTrue(f.session.updates.isEmpty());
                    f.attach();
                    f.main.pass(250);
                    assertTrue("the first refresh does not repeat the opening facts",
                            f.session.updates.isEmpty());
                    assertEquals("opening must not read an unprepared player", 0, player.asked);
                    assertFalse(player.running);
                    assertEquals(1, f.windows);
                }
            }
        }
    }

    @Test public void aWebVideoKeepsLoadingUntilItsExistingStartHoldEnds() {
        try (Fixture f = new Fixture(true)) {
            NotingPlayer player = f.request(true, 0, 1);
            f.attach();
            f.main.pass(200);
            f.videoReady(player);
            f.main.pass(1_299);
            assertFalse(player.running);
            assertEquals(PlaybackStatus.LOADING, f.session.current.status);
            assertEquals(0, f.session.current.speed, 0);
            assertEquals(List.of(PlaybackStatus.LOADING), f.told);
            f.main.pass(1);
            assertTrue(player.running);
            assertEquals(PlaybackStatus.PLAYING, f.session.current.status);
            assertEquals(1, f.session.current.speed, 0);
            assertEquals(1, f.session.opened.size());
            assertEquals(1, f.windows);
        }
    }

    @Test public void aSoundKeepsItsSessionWhenPreparationChoosesItsCardOrScreen() {
        for (boolean web : new boolean[] {false, true}) {
            for (boolean cardsAllowed : new boolean[] {false, true}) {
                try (Fixture f = new Fixture(cardsAllowed)) {
                    NotingPlayer player = f.request(web, 0, 1);
                    f.attach();
                    f.main.pass(200);
                    player.reports.onLoaded(45_000, 0, 0);
                    assertEquals(cardsAllowed ? 1 : 0, f.cards);
                    assertEquals(cardsAllowed ? 1 : 0, f.screen.ended);
                    assertEquals(!web, player.running);
                    assertEquals(web ? PlaybackStatus.LOADING : PlaybackStatus.PLAYING,
                            f.session.current.status);
                    if (web) {
                        f.main.pass(1_299);
                        assertFalse(player.running);
                        assertEquals(PlaybackStatus.LOADING, f.session.current.status);
                        f.main.pass(1);
                    }
                    assertTrue(player.running);
                    assertEquals(PlaybackStatus.PLAYING, f.session.current.status);
                    assertEquals(1, f.session.opened.size());
                    assertEquals(0, f.session.closed);
                    assertEquals(1, f.windows);
                }
            }
        }
    }

    @Test public void aMusicClipHasItsLoadingSessionBeforeItsHeldWindowAndKeepsItUnseen() {
        try (Fixture f = new Fixture(true)) {
            f.presenter.nameClipHeardAloneBy(
                    () -> new TrackInfo("Track", "Artist", "Album"), () -> "Sender");
            f.presenter.onMusicScreenInFront(true);
            NotingPlayer player = f.request(false, 0, 1);
            assertEquals(List.of("open", "focus"), f.events);
            loadingAt(f.session.current, 0);
            f.main.pass(250);
            assertTrue(f.session.updates.isEmpty());
            assertEquals(0, f.windows);
            player.reports.onLoaded(45_000, 1280, 720);
            assertEquals(1, f.windows);
            f.attach();
            player.reports.onNews(PlayerNews.FIRST_PICTURE, "");
            assertTrue(player.running);
            f.presenter.clearDisplay(f.surface);
            assertFalse(f.presenter.onScreenStopped(
                    f.screen, ScreenStop.VIEWER_LEFT, false, () -> true));
            assertTrue(f.presenter.unseenUnpaused());
            assertEquals(PlaybackStatus.PLAYING, f.session.current.status);
            assertEquals("Track", f.session.current.title);
            assertEquals("Artist", f.session.current.artist);
            assertTrue(f.session.current.named);
            assertEquals(1, f.session.opened.size());
            assertEquals(0, f.session.closed);
        }
    }

    @Test public void theNextVideoOpensFreshFactsWhileReusingTheKeptScreen() {
        try (Fixture f = new Fixture(true)) {
            NotingPlayer first = f.request(false, 0, 1);
            f.attach();
            f.videoReady(first);
            first.reports.onTitle("First");
            f.presenter.onTakenBack();
            f.main.pass(150);
            assertNull(f.session.current);
            assertEquals(1, f.session.closed);
            assertEquals(0, f.screen.ended);
            f.events.clear();
            NotingPlayer next = f.request(false, 7.125, 1);
            assertEquals(List.of("open", "focus"), f.events);
            assertEquals(2, f.session.opened.size());
            loadingAt(f.session.opened.get(1), 7_125);
            assertEquals(1, f.windows);
            assertTrue(f.screen.last.waitInTheMiddle());
            f.videoReady(next);
            next.reports.onMoved();
            assertTrue(next.running);
            assertEquals(PlaybackStatus.PLAYING, f.session.current.status);
            assertEquals(7_125, f.session.current.positionMs);
            assertNull(f.session.current.title);
        }
    }

    @Test public void endingFailingOrStoppingClosesTheSessionEvenBeforePreparation() {
        for (boolean prepared : new boolean[] {false, true}) {
            for (String finish : List.of("end", "protected", "sender", "viewer", "service")) {
                try (Fixture f = new Fixture(true)) {
                    NotingPlayer player = f.request(false, 0, 1);
                    f.attach();
                    if (prepared) f.videoReady(player);
                    switch (finish) {
                        case "end": player.reports.onEnd(); break;
                        case "protected":
                            player.reports.onError(FailureCause.PROTECTED, "protected");
                            break;
                        case "sender": f.presenter.onStop(); break;
                        case "viewer": f.presenter.onViewer(ViewerCommand.STOP); break;
                        case "service": f.presenter.shutdown(); break;
                        default: throw new AssertionError(finish);
                    }
                    f.main.pass(0);
                    assertNull(finish, f.session.current);
                    assertEquals(finish, 1, f.session.closed);
                    assertEquals(finish, 1, f.abandoned);
                    int reports = f.session.updates.size();
                    f.main.pass(30_000);
                    assertEquals(finish, reports, f.session.updates.size());
                    assertEquals(finish, 1, f.session.opened.size());
                    assertEquals(finish, 1, f.session.closed);
                }
            }
        }
    }
}
