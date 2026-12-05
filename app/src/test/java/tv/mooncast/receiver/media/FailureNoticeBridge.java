package tv.mooncast.receiver.media;

import java.util.Collections;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.music.SharedFocus;

/** Runs a real presenter from tests of the receiver's package-private card coordinators. */
public final class FailureNoticeBridge implements AutoCloseable {
    public final MediaPresenter presenter;
    private final HandRunThread main;
    private NotingPlayer player;

    public FailureNoticeBridge(HandRunThread main, MediaPresenter.Host host) {
        this.main = main;
        presenter = new MediaPresenter(main, reports -> {
            player = new NotingPlayer(reports);
            return player;
        }, host, ReceiverLog.NONE, 1920, 1080);
        presenter.trial().holdStarts(0);
    }

    public FailureNoticeBridge(HandRunThread main, MediaPresenter.Host host,
            SharedFocus.Part focus) {
        this(main, host);
        Presence presence = presenter.presentOn(new Presence.Session() {
            @Override public void open(SessionFacts initial) {}
            @Override public void say(SessionFacts facts) {}
            @Override public void close() {}
        }, focus);
        focus.tell(presence);
    }

    /** The platform refuses an address before its screen arrives. */
    public void failAddress() { failAddress(4003); }

    /** Reports the platform error through the same mapping as the Android player. */
    public void failAddress(int code) {
        play();
        error(code);
    }

    public void play() {
        presenter.onPlay(new PlaybackRequest("https://cdn.example/clip.mp4", 0, 0, 1,
                Collections.emptyMap()), status -> {});
        main.pass(0);
    }

    public void error(int code) {
        player.reports.onError(Failures.ofMedia3(code, false, 0, null,
                ClockDoubt.WRITTEN_MS), "media3 error " + code);
    }

    public boolean released() { return player.released; }

    @Override public void close() { presenter.shutdown(); }
}
