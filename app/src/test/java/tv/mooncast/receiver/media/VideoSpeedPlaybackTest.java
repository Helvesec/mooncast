package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.SurfaceHolder;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.ReceiverLog;

public class VideoSpeedPlaybackTest {
    private final HandRunThread main = new HandRunThread();
    private final List<NotingPlayer> players = new ArrayList<>();
    private final LinkPlayer.Host host = new LinkPlayer.Host() {
        @Override public void onVideoSize(LinkPlayer player, int width, int height) {}
        @Override public void onPlayerChanged(LinkPlayer player) {}
        @Override public void onPlayerOver(LinkPlayer player) {}
        @Override public int loadingReads(LinkPlayer player) { return 0; }
    };
    private final SurfaceHolder surface = (SurfaceHolder) Proxy.newProxyInstance(
            SurfaceHolder.class.getClassLoader(), new Class<?>[] {SurfaceHolder.class},
            (proxy, method, args) -> null);

    private LinkPlayer play() {
        Trial trial = new Trial();
        trial.holdStarts(0);
        PlaybackRequest request = new PlaybackRequest("http://example.invalid/video.mp4",
                0, 0, 1, Map.of());
        LinkPlayer video = new LinkPlayer(request, status -> {}, host, main, reports -> {
            NotingPlayer player = new NotingPlayer(reports);
            players.add(player);
            return player;
        }, ReceiverLog.NONE, trial, null, null);
        video.open();
        video.setDisplay(surface);
        players.get(players.size() - 1).reports.onLoaded(45_000, 1920, 1080);
        return video;
    }

    @Test public void allSevenChoicesReachTheEngine() {
        LinkPlayer video = play();
        List<Float> options = List.of(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f);
        for (float rate : options) video.chooseSpeed(rate);
        assertEquals(options, players.get(0).speeds);
    }

    @Test public void playResumesAtTheChosenSpeedAfterBothKindsOfPause() {
        LinkPlayer video = play();
        NotingPlayer engine = players.get(0);
        video.chooseSpeed(1.5f);
        video.viewer(ViewerCommand.PAUSE);
        assertFalse(engine.running);
        video.viewer(ViewerCommand.PLAY);
        assertTrue(engine.running);
        video.rate(0);
        assertFalse(engine.running);
        video.rate(1);
        assertTrue(engine.running);
        assertEquals(List.of(1.5f), engine.speeds);
    }

    @Test public void aChoiceMadeDuringPauseTakesEffectWithoutStartingTheVideo() {
        LinkPlayer video = play();
        NotingPlayer engine = players.get(0);
        video.viewer(ViewerCommand.PAUSE);
        video.chooseSpeed(0.75f);
        assertFalse(engine.running);
        video.viewer(ViewerCommand.PLAY);
        assertTrue(engine.running);
        assertEquals(List.of(0.75f), engine.speeds);
    }

    @Test public void theNextVideoStartsAtNormalSpeed() {
        LinkPlayer first = play();
        first.chooseSpeed(1.75f);
        assertEquals(1.75f, first.overlay().speed, 0);
        first.release();
        LinkPlayer next = play();
        assertEquals(List.of(1.75f), players.get(0).speeds);
        assertTrue(players.get(1).running);
        assertTrue(players.get(1).speeds.isEmpty());
        assertEquals(1, next.state().rate, 0);
        assertEquals(1f, next.overlay().speed, 0);
    }

    @Test public void aLiveWindowWithAKnownLengthHidesAndRejectsSpeedChoices() {
        LinkPlayer video = play();
        NotingPlayer engine = players.get(0);
        assertEquals(1f, video.overlay().speed, 0);
        engine.live = true;
        assertEquals(0f, video.overlay().speed, 0);
        video.chooseSpeed(2f);
        assertTrue(engine.speeds.isEmpty());
    }

    @Test public void aRejectedChoiceRestoresTheLastAppliedSelection() {
        LinkPlayer video = play();
        NotingPlayer engine = players.get(0);
        video.chooseSpeed(1.25f);
        video.viewer(ViewerCommand.PAUSE);
        video.chooseSpeed(2f);
        assertEquals(2f, video.overlay().speed, 0);

        engine.refusesSpeed = true;
        video.viewer(ViewerCommand.PLAY);
        assertEquals(1.25f, video.overlay().speed, 0);
        assertEquals(1.25, video.state().rate, 0);
    }

    @Test public void media3ChangesTempoAndKeepsPitchAtUnity() {
        AtomicReference<PlaybackParameters> parameters =
                new AtomicReference<>(new PlaybackParameters(1, 0.8f));
        Player engine = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(),
                new Class<?>[] {Player.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "setPlaybackParameters":
                            parameters.set((PlaybackParameters) args[0]);
                            break;
                        case "setPlaybackSpeed":
                            parameters.set(parameters.get().withSpeed((float) args[0]));
                            break;
                        default:
                            throw new AssertionError(method.getName());
                    }
                    return null;
                });
        for (float speed : List.of(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)) {
            Media3Player.setSpeed(engine, speed);
            assertEquals(speed, parameters.get().speed, 0);
            assertEquals(1, parameters.get().pitch, 0);
        }
    }
}
