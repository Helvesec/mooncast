package tv.mooncast.receiver.media;

import android.view.SurfaceHolder;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.TestPhotos;
import tv.mooncast.receiver.music.SharedFocus;

/** A real presenter, its players played by hand, for the tests of the screens of a session. */
public final class SessionMediaBridge {
    private final HandRunThread thread = new HandRunThread();
    private final Semaphore decoded = new Semaphore(0);
    /** A photo is decoded on a thread of its own, which posts here. */
    public final MainThread main = new MainThread() {
        @Override public void post(Runnable task) {
            synchronized (thread) { thread.post(task); }
            decoded.release();
        }
        @Override public void postDelayed(Runnable task, long delayMs) {
            synchronized (thread) { thread.postDelayed(task, delayMs); }
        }
        @Override public void removeCallbacks(Runnable task) {
            synchronized (thread) { thread.removeCallbacks(task); }
        }
        @Override public long nowMs() { return thread.nowMs(); }
    };
    public final MediaPresenter presenter;
    private final List<NotingPlayer> players = new ArrayList<>();
    private final SurfaceHolder surface = (SurfaceHolder) Proxy.newProxyInstance(
            SurfaceHolder.class.getClassLoader(), new Class<?>[] {SurfaceHolder.class},
            (proxy, method, arguments) -> null);

    public SessionMediaBridge(MediaPresenter.Host host, SharedFocus.Part focus) {
        presenter = new MediaPresenter(main, reports -> {
            NotingPlayer player = new NotingPlayer(reports);
            players.add(player);
            return player;
        }, SenderRelay.relays(main, ReceiverLog.NONE), host, ReceiverLog.NONE, 1920, 1080,
                data -> new DecodedPhoto(null, 1920, 1080));
        presenter.trial().holdStarts(0);
        focus.tell(presenter.presentOn(new Presence.Session() {
            @Override public void open(SessionFacts initial) {}
            @Override public void say(SessionFacts facts) {}
            @Override public void close() {}
        }, focus));
    }

    public void pass(long millis) { thread.pass(millis); }

    /** The device of the sender of the session, and another one, as their requests say. */
    public static final String DEVICE = "0x02005e10abc1";
    public static final String OTHER_DEVICE = "0x02005e10abc2";

    /** A sender hands over a video; a music app its clip when {@code musicClip}. */
    public void play(boolean musicClip) {
        play(musicClip ? "com.google.ios.youtubemusic" : null, DEVICE);
    }

    /** The app {@code named} of {@code device} hands over a video. */
    public void play(String named, String device) {
        Map<String, Object> client = named == null ? Map.of() : Map.of("clientBundleID", named);
        presenter.onPlay(new PlaybackRequest("https://cdn.example/clip-" + players.size()
                + ".mp4", 0, 0, 1, client).withSenderSession("play-" + players.size())
                .withSenderDevice(device), status -> {});
        pass(0);
    }

    /** Loaded and drawn on the surface of the screen that came. */
    public void drawn() {
        presenter.setDisplay(surface);
        loaded();
        pictureDrawn();
    }

    /** The player drew its first picture, wherever it draws. */
    public void pictureDrawn() {
        last().reports.onNews(PlayerNews.FIRST_PICTURE, "");
        pass(250);
    }

    public void loaded() { last().reports.onLoaded(45_000, 1280, 720); }

    public void loadedSound() {
        last().reports.onLoaded(45_000, 0, 0);
        pass(0);
    }

    /** The last player fails as the platform would report it. */
    public void fail() {
        last().reports.onError(FailureCause.REFUSED, "its link has expired");
        pass(0);
    }

    public void takenBack() {
        presenter.onTakenBack();
        pass(0);
    }

    /** The video came to its end by itself. */
    public void ended() {
        last().reports.onEnd();
        pass(0);
    }

    public void photo() throws InterruptedException { photo(null); }

    public void photo(String device) throws InterruptedException {
        decoded.drainPermits();
        presenter.onPhoto(TestPhotos.of(new byte[1], "photo", device));
        if (!decoded.tryAcquire(10, TimeUnit.SECONDS)) throw new AssertionError("no photo");
        pass(0);
    }

    /** No HUD is up any more, its time run out. */
    public void hudGone() { pass(20_000); }

    public boolean playing() { return !last().released && last().running; }
    public boolean released() { return last().released; }
    public int players() { return players.size(); }

    private NotingPlayer last() { return players.get(players.size() - 1); }
}
