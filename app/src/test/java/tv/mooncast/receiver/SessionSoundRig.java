package tv.mooncast.receiver;

import static tv.mooncast.receiver.AndroidBoundaries.allocate;
import static tv.mooncast.receiver.AndroidBoundaries.field;

import android.graphics.Bitmap;
import java.lang.reflect.Method;
import java.lang.reflect.Constructor;
import tv.mooncast.receiver.media.MainThread;
import java.lang.reflect.Proxy;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SessionInfo;
import tv.mooncast.receiver.airplay.TestSessions;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.media.HandRunThread;
import tv.mooncast.receiver.media.MediaPresenter;
import tv.mooncast.receiver.media.PlayerProgress;
import tv.mooncast.receiver.music.MusicFace;
import tv.mooncast.receiver.music.NowPlaying;
import tv.mooncast.receiver.music.SharedFocus;
import tv.mooncast.receiver.music.SoundFocus;
import tv.mooncast.receiver.playback.AudioRenderer;
import tv.mooncast.receiver.playback.PlaybackDelay;
import tv.mooncast.receiver.playback.PlaybackSink;
import tv.mooncast.receiver.playback.PlaybackStats;

/** Real service playback decisions, with only Android construction and sound output omitted. */
public final class SessionSoundRig implements AutoCloseable {
    public final HandRunThread thread = new HandRunThread();
    public final ReceiverService service = allocate(ReceiverService.class);
    public final PlaybackSink sink;
    final SessionDesk desk;
    private final Object video = allocate(Class.forName("tv.mooncast.receiver.media.VideoShow"));
    private final SessionInfo session = TestSessions.of("Sender");
    private boolean screenLent;
    private long cover;

    public SessionSoundRig() throws Exception {
        ReceiverLog log = new ReceiverLog() {
            @Override public void info(String message) {}
            @Override public void warn(String message, Throwable cause) {}
        };
        VolumeBoard volumes = new VolumeBoard(new WhileInFront.Timer() {
            @Override public void after(long delayMs, Runnable task) {
                thread.postDelayed(task, delayMs);
            }
            @Override public void cancel(Runnable task) { thread.removeCallbacks(task); }
        }, thread::nowMs, log);
        SharedFocus focus = new SharedFocus(new SoundFocus.Platform() {
            @Override public boolean request() { return true; }
            @Override public void abandon() {}
        }, thread);
        SessionDesk.Cards cards = new SessionDesk.Cards() {
            @Override public void openMirror() {}
            @Override public void openMusic() {}
            @Override public NowPlaying.Screen layMusicCard() { return null; }
        };
        desk = new SessionDesk(thread, log, () -> "", () -> screenLent, () -> 0,
                volumes, focus.part(), image -> null, () -> cards, new SessionDesk.Host() {
                    @Override public void onSession(boolean open) {}
                    @Override public void lookAtLifetime() {}
                    @Override public void picturesHidden(boolean hidden) {}
                    @Override public void soundSilenced(boolean silent) {}
                    @Override public void endSession(SessionInfo target) {}
                });
        PlaybackDelay delay = new PlaybackDelay();
        PlaybackStats stats = new PlaybackStats(false);
        PlaybackSink.Pictures pictures = (PlaybackSink.Pictures) Proxy.newProxyInstance(
                PlaybackSink.Pictures.class.getClassLoader(),
                new Class<?>[] {PlaybackSink.Pictures.class}, (proxy, method, args) -> null);
        sink = new PlaybackSink(pictures, new AudioRenderer(delay, stats, log), delay, stats, desk);
        MediaPresenter presenter = allocate(MediaPresenter.class);
        Constructor<?> kept = Class.forName("tv.mooncast.receiver.media.KeptClip")
                .getDeclaredConstructor(MainThread.class, Runnable.class);
        kept.setAccessible(true);
        field(video, "keptClip", kept.newInstance(thread, (Runnable) () -> {}));
        field(presenter, "videoShow", video);
        field(service, "media", presenter);
        field(service, "sink", sink);
        field(service, "desk", desk);
        sink.onSessionOpened(session);
        openSound();
        track(new TrackInfo("Track", "Artist", "Album"));
    }

    public NowPlaying<Bitmap> music() { return desk.music(); }

    public void track(TrackInfo track) {
        sink.onTrackInfo(track);
        thread.pass(0);
    }

    public void caps(int value) throws Exception {
        Method decode = TrackPlaybackState.class.getDeclaredMethod("fromCaps", int.class);
        decode.setAccessible(true);
        sink.onTrackPlaybackState((TrackPlaybackState) decode.invoke(null, value));
        thread.pass(0);
    }

    /** Exercise the real session opening callback without constructing an Android AudioTrack. */
    public void openSound() {
        desk.onSoundOpened();
        thread.pass(0);
    }

    public void closeSound() {
        sink.onAudioClosed();
        thread.pass(0);
    }

    public void lendScreen(boolean withSound) {
        screenLent = true;
        sink.onSessionCovered(session, withSound, ++cover);
        thread.pass(0);
        desk.onMediaShowing(true);
    }

    public void returnScreen() {
        sink.onSessionUncovered(session, cover);
        thread.pass(0);
        screenLent = false;
        desk.onMediaShowing(false);
    }

    public PlayerProgress hearClip() throws Exception {
        Object player = allocate(Class.forName("tv.mooncast.receiver.media.LinkPlayer"));
        PlayerProgress progress = new PlayerProgress(1);
        field(player, "progress", progress);
        field(video, "player", player);
        field(video, "unseen", true);
        desk.onClipUnseen(true);
        return progress;
    }

    public MusicFace face() {
        NowPlaying<?> music = music();
        return MusicFace.of(music.track(), music.senderName(), service.soundPlaying(),
                music.silenced(), music.restored(), music.positionMs(), music.durationMs());
    }

    @Override public void close() {
        sink.onSessionClosed(session);
        thread.pass(0);
    }
}
