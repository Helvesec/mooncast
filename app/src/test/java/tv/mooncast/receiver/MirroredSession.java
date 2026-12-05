package tv.mooncast.receiver;

import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SessionInfo;
import tv.mooncast.receiver.airplay.TestSessions;
import tv.mooncast.receiver.media.MainThread;
import tv.mooncast.receiver.media.MediaPresenter;
import tv.mooncast.receiver.music.NowPlaying;
import tv.mooncast.receiver.music.SharedFocus;
import tv.mooncast.receiver.music.SoundFocus;

/** A real session desk connected to a presenter, with only platform windows substituted. */
public final class MirroredSession {
    private final SessionDesk desk;
    private final ReceiverService.Screen screen = new ReceiverService.Screen() {
        @Override public void onPictureSize(int width, int height) {}
        @Override public void onSessionEnded() { screenEnded = true; }
    };
    public int screenRequests;
    public boolean screenEnded;
    public boolean picturesHidden;
    public int endRequests;

    public MirroredSession(MainThread main, MediaPresenter presenter) {
        ReceiverLog log = ReceiverLog.NONE;
        VolumeBoard volumes = new VolumeBoard(new WhileInFront.Timer() {
            @Override public void after(long delayMs, Runnable work) { main.postDelayed(work, delayMs); }
            @Override public void cancel(Runnable work) { main.removeCallbacks(work); }
        }, main::nowMs, log);
        SharedFocus focus = new SharedFocus(new SoundFocus.Platform() {
            @Override public boolean request() { return true; }
            @Override public void abandon() {}
        }, main);
        desk = new SessionDesk(main, log, () -> "", presenter, presenter::playing, volumes,
                focus.part(), image -> null, () -> new SessionDesk.Cards() {
                    @Override public void openMirror() { screenRequests++; }
                    @Override public void openMusic() {}
                    @Override public NowPlaying.Screen layMusicCard() { return null; }
                }, new SessionDesk.Host() {
                    @Override public void onSession(boolean open) {}
                    @Override public void lookAtLifetime() {}
                    @Override public void picturesHidden(boolean hidden) { picturesHidden = hidden; }
                    @Override public void soundSilenced(boolean silenced) {}
                    @Override public void endSession(SessionInfo target) { endRequests++; }
                });
    }

    public void open() {
        desk.onSessionOpened(TestSessions.of("sender"));
        desk.onPictureSize(1920, 1080);
    }
    public boolean attach() { return desk.attachScreen(screen); }
    public void cover() { desk.onSessionCovered(true, 1); }
    public void uncover() { desk.onSessionUncovered(1); }
    public void mediaShowing(boolean showing) { desk.onMediaShowing(showing); }
    public boolean staysUnder() { return desk.keepsScreenUnder(screen); }
    public void close() { desk.onSessionClosed(); }
}
