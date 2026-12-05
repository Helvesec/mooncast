package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SessionInfo;
import tv.mooncast.receiver.airplay.TestSessions;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.media.FailureCause;
import tv.mooncast.receiver.media.FailureNoticeBridge;
import tv.mooncast.receiver.media.HandRunThread;
import tv.mooncast.receiver.media.KeptScreen;
import tv.mooncast.receiver.media.MediaPresenter;
import tv.mooncast.receiver.music.NowPlaying;
import tv.mooncast.receiver.music.SharedFocus;
import tv.mooncast.receiver.music.SoundFocus;

/** A replacement cannot reopen playback after releasing the clip made its session yield. */
public class PlaybackReplacementYieldTest {
    private static final class Face implements NowPlaying.Screen {
        int ended;
        @Override public void onTrackChanged() {}
        @Override public void onMusicEnded() { ended++; }
    }

    private final HandRunThread main = new HandRunThread();
    private final List<String> focus = new ArrayList<>();
    private final List<FailureCause> failures = new ArrayList<>();
    private final SharedFocus shared = new SharedFocus(new SoundFocus.Platform() {
        @Override public boolean request() { focus.add("request@" + main.nowMs()); return true; }
        @Override public void abandon() { focus.add("abandon@" + main.nowMs()); }
    }, main);
    private final List<Face> cards = new ArrayList<>();
    private SessionDesk desk;
    private FailureNoticeBridge media;
    private int ended;
    private int mediaScreensAsked;
    private int yieldsSeen;

    private void build() {
        VolumeBoard volumes = new VolumeBoard(new WhileInFront.Timer() {
            @Override public void after(long delay, Runnable task) {
                main.postDelayed(task, delay);
            }
            @Override public void cancel(Runnable task) { main.removeCallbacks(task); }
        }, main::nowMs, ReceiverLog.NONE);
        SharedFocus.Part sessionPart = shared.part();
        SharedFocus.Part mediaPart = shared.part();
        desk = new SessionDesk(main, ReceiverLog.NONE, () -> "", new KeptScreen.Holder() {
            @Override public boolean holdsScreen() {
                return media != null && media.presenter.holdsScreen();
            }
        }, () -> 0, volumes, sessionPart, image -> null, () -> new SessionDesk.Cards() {
            @Override public void openMirror() {}
            @Override public void openMusic() {}
            @Override public NowPlaying.Screen layMusicCard() {
                Face card = new Face();
                cards.add(card);
                return card;
            }
        }, new SessionDesk.Host() {
            @Override public void onSession(boolean open) {}
            @Override public void lookAtLifetime() {}
            @Override public void picturesHidden(boolean hidden) {}
            @Override public void soundSilenced(boolean silent) {}
            @Override public void endSession(SessionInfo target) { ended++; }
            @Override public void onPlaybackTaken(SessionInfo target) {
                ended++;
                media.presenter.yieldPlayback();
            }
        });
        media = new FailureNoticeBridge(main, new MediaPresenter.Host() {
            @Override public void openMediaScreen() { mediaScreensAsked++; }
            @Override public void onViewerLeft() {}
            @Override public void onPlaybackTaken() {
                yieldsSeen++;
                desk.onPlaybackTaken();
            }
            @Override public void onShowing(boolean showing) { desk.onMediaShowing(showing); }
            @Override public void sayFailure(FailureCause cause) { failures.add(cause); }
        }, mediaPart);
    }

    @Test public void aClipStartedByThePlayRequestThatYieldedTheSessionDoesNotPlay() {
        build();
        try {
            desk.onSessionOpened(TestSessions.of("Sender"));
            desk.onTrackInfo(new TrackInfo("Track", "Artist", "Album"));
            desk.onSoundOpened();
            main.pass(NowPlaying.OPEN_DELAY_MS);
            Face screen = new Face();
            assertTrue(desk.music().attach(screen));
            shared.screenInFront(true);
            shared.screenInFront(false);
            desk.music().detach(screen, true);
            desk.onTrackPlaybackState(TrackPlaybackState.STOPPED);
            main.pass(5_000);
            desk.onSoundClosed();
            main.pass(10_000);
            assertTrue(desk.music().knownPaused());
            assertEquals(1, cards.size());

            // The clip of the track, over the held pause: its start is protected.
            media.play();
            desk.onSessionCovered(true, 1);
            main.pass(500);
            shared.onLost();
            assertEquals("the protected start holds the loss", 0, ended);
            int screensBefore = mediaScreensAsked;

            // The sender replaces that clip with the next one, within its three seconds.
            media.play();
            assertEquals("releasing the first clip delivered the loss: the session yields",
                    1, yieldsSeen);
            assertFalse(desk.inSession());
            assertEquals("MoonCast stepped aside: no new focus request", List.of("request@0"),
                    focus);
            assertTrue("the replacing clip is not left playing after the yield",
                    media.released());
            assertEquals("no new player was opened", 0, media.presenter.playing());
            assertFalse("nothing holds the screen after the yield",
                    media.presenter.holdsScreen());
            assertEquals("no media screen is asked for after the yield", screensBefore,
                    mediaScreensAsked);
            main.pass(60_000);
            assertEquals("no delayed replacement retries focus", List.of("request@0"), focus);
            assertEquals("no delayed failure covers the other app", List.of(), failures);

            // A separate request after the completed yield remains a new playback.
            media.play();
            assertFalse(media.released());
            assertTrue(media.presenter.holdsScreen());
            assertEquals(screensBefore + 1, mediaScreensAsked);
            assertEquals(2, focus.size());
        } finally {
            desk.onSessionClosed();
            main.pass(0);
            desk.ending();
            media.close();
        }
    }
}
