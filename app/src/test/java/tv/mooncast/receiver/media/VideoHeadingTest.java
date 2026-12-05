package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.view.SurfaceHolder;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import tv.mooncast.receiver.airplay.PlaybackListener;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.TrackInfo;

public class VideoHeadingTest {
    private final HandRunThread main = new HandRunThread();
    private final List<NotingPlayer> players = new ArrayList<>();
    private final MediaPresenter presenter = new MediaPresenter(main, reports -> {
        NotingPlayer player = new NotingPlayer(reports);
        players.add(player);
        return player;
    }, new MediaPresenter.Host() {
        @Override public void openMediaScreen() {}
        @Override public void onViewerLeft() {}
    }, ReceiverLog.NONE, 1920, 1080);
    private final SurfaceHolder surface = (SurfaceHolder) Proxy.newProxyInstance(
            SurfaceHolder.class.getClassLoader(), new Class<?>[] {SurfaceHolder.class},
            (proxy, method, args) -> null);
    private Overlay overlay;
    private boolean attached;
    private final MediaPresenter.Screen screen = new MediaPresenter.Screen() {
        @Override public void onVideo() {}
        @Override public void onVideoSize(int width, int height) {}
        @Override public void onSoundOnly(boolean sound) {}
        @Override public void onOverlay(Overlay shown) { overlay = shown; }
        @Override public void onPhoto(Bitmap photo) {}
        @Override public void onMediaEnded() { attached = false; overlay = null; }
    };

    @Test public void senderTitleTakesPriorityAndChannelOnlyUpdatesAreDrawn() {
        PlaybackListener video = play();
        engine().reports.onTitle("Embedded");
        assertEquals("Embedded", overlay.hudTitle());
        assertNull(overlay.hudChannel());

        metadata(video, "Sender", "First");
        assertEquals("Sender", overlay.hudTitle());
        assertEquals("First", overlay.hudChannel());
        engine().reports.onTitle("Another embedded title");
        assertEquals("Sender", overlay.hudTitle());
        metadata(video, "Sender", "Second");
        assertEquals("Second", overlay.withTrackMenu().hudChannel());
        assertFalse(overlay.toString().contains("Sender"));
        assertFalse(overlay.toString().contains("Second"));
    }

    @Test public void fieldsAreIndependentAndRejectAddressesAndBlankText() {
        PlaybackListener video = play();
        metadata(video, " 	 ", "チャネル");
        assertNull(overlay.hudTitle());
        assertEquals("チャネル", overlay.hudChannel());

        metadata(video, "Title", "https://example.invalid/resource");
        assertEquals("Title", overlay.hudTitle());
        assertNull(overlay.hudChannel());
    }

    @Test public void replacementStartsBlankAndAnOldUpdateCannotRedrawIt() {
        PlaybackListener old = play();
        metadata(old, "First", "Previous");
        assertEquals("Previous", overlay.hudChannel());

        PlaybackListener current = play();
        assertNull(overlay.hudTitle());
        assertNull(overlay.hudChannel());
        metadata(current, "Next", "Current");
        Overlay drawn = overlay;
        metadata(old, "Old", "Late");
        assertSame(drawn, overlay);
        assertEquals("Current", overlay.hudChannel());
    }

    @Test public void aStoppedVideoCannotGiveItsHeadingToTheNextVideo() {
        PlaybackListener old = play();
        metadata(old, "First", "Previous");
        assertEquals("Previous", overlay.hudChannel());
        presenter.onStop();
        metadata(old, "Old", "Late");
        assertNull(overlay);

        play();
        assertNull(overlay.hudTitle());
        assertNull(overlay.hudChannel());
    }

    @Test public void theHeadingReturnsAfterBufferingWithoutANewSenderUpdate() {
        PlaybackListener video = play();
        metadata(video, "Title", "Channel");
        assertEquals("Channel", overlay.hudChannel());
        engine().reports.onNews(PlayerNews.STALLED, "");
        main.pass(OverlayRules.WAIT_SHOWN_AFTER_MS + 250);
        assertTrue(overlay.waiting);
        assertNull(overlay.hudTitle());
        assertNull(overlay.hudChannel());
        engine().reports.onNews(PlayerNews.RESUMED, "");
        assertEquals("Title", overlay.hudTitle());
        assertEquals("Channel", overlay.hudChannel());
    }

    private PlaybackListener play() {
        presenter.trial().holdStarts(0);
        PlaybackListener video = new ArrayList<PlaybackStatus>()::add;
        presenter.onPlay(new PlaybackRequest("https://example.invalid/video.mp4",
                0, 0, 1, Map.of()), video);
        main.pass(0);
        if (!attached) {
            attached = presenter.attach(screen);
            assertTrue(attached);
            presenter.setDisplay(surface);
        }
        engine().reports.onLoaded(45_000, 1280, 720);
        engine().reports.onNews(PlayerNews.FIRST_PICTURE, "");
        presenter.onViewer(ViewerCommand.SHOW_HUD);
        return video;
    }

    private NotingPlayer engine() { return players.get(players.size() - 1); }

    private void metadata(PlaybackListener video, String title, String channel) {
        presenter.onVideoMetadata(video, new TrackInfo(title, channel, "Album"));
        main.pass(0);
    }
}
