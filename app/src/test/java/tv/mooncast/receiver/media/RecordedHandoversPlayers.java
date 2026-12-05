package tv.mooncast.receiver.media;

import android.view.SurfaceHolder;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.MediaSelection;
import tv.mooncast.receiver.music.SharedFocus;

/** Players with the measured release costs, driven by the recorded handover timeline. */
public final class RecordedHandoversPlayers {
    private RecordedHandoversPlayers() {}

    public static final long RELEASE_LOADED_MS = 140;
    public static final long RELEASE_UNLOADED_MS = 20;

    /** The players made so far, in order. */
    public static final class Players implements PlatformPlayer.Factory {
        final List<Player> made = new ArrayList<>();
        final MainThread main;
        final LongConsumer busy;
        final Consumer<String> note;
        public volatile boolean releaseCosts = true;
        SenderTracks chosen;

        Players(MainThread main, LongConsumer busy, Consumer<String> note) {
            this.main = main;
            this.busy = busy;
            this.note = note;
        }

        @Override public PlatformPlayer create(PlatformPlayer.Reports reports) {
            Player made = new Player(this, reports, this.made.size());
            this.made.add(made);
            return made;
        }

        /** The last player made for {@code location}, or null. */
        Player of(String location) {
            for (int i = made.size() - 1; i >= 0; i--) {
                if (location.equals(made.get(i).location)) return made.get(i);
            }
            return null;
        }

        /** Reports what the player of {@code location} would: loaded, first, end, error. */
        public boolean report(String location, String what) {
            Player player = of(location);
            if (player == null || player.released) {
                note.accept("player of " + location + " cannot report " + what
                        + (player == null ? ": none made" : ": released"));
                return false;
            }
            switch (what) {
                case "loaded":
                    player.loaded = true;
                    player.reports.onLoaded(300_000, 1920, 1080);
                    break;
                case "first":
                    player.reports.onNews(PlayerNews.FIRST_PICTURE, "");
                    break;
                case "end":
                    player.reports.onEnd();
                    break;
                default:
                    throw new IllegalArgumentException(what);
            }
            note.accept("player " + player.number + " of " + location + " reports " + what);
            return true;
        }

        public int count() { return made.size(); }
        public MediaSelection choice(int index) { return made.get(index).selection; }
        public List<Long> moves(int index) { return made.get(index).moves; }
        public boolean released(int index) { return made.get(index).released; }

        public String describe(int index) {
            Player player = made.get(index);
            return "player " + index + " " + player.location + " loads=" + player.loads
                    + " starts=" + player.starts + " released=" + player.released
                    + " onScreen=" + player.onScreen + " moves=" + player.moves;
        }
    }

    static final class Player implements PlatformPlayer, SenderTracks.Reader {
        final Players all;
        final Reports reports;
        MediaSelection selection = MediaSelection.NONE;
        final int number;
        String location;
        boolean loaded;
        boolean onScreen;
        boolean running;
        boolean released;
        int loads;
        int starts;
        long positionMs;
        final List<Long> moves = new ArrayList<>();

        Player(Players all, Reports reports, int number) {
            this.all = all;
            this.reports = reports;
            this.number = number;
            if (all.chosen != null) selection = all.chosen.read(this);
        }

        @Override public void onChosen(MediaSelection selected) { selection = selected; }

        @Override public void setVolume(float gain) {}

        @Override public void load(String address) {
            location = address;
            loads++;
            all.note.accept("player " + number + " loads " + address);
        }

        @Override public boolean loadAgain() { return true; }

        @Override public void setDisplay(SurfaceHolder holder) { onScreen = holder != null; }

        @Override public void seekTo(long moveToMs) {
            positionMs = moveToMs;
            moves.add(moveToMs);
        }

        @Override public void start() {
            running = true;
            starts++;
        }

        @Override public void pause() { running = false; }

        @Override public void setSpeed(float speed) {}

        @Override public long positionMs() { return positionMs; }

        @Override public long earliestMs() { return 0; }

        @Override public long latestMs() { return 300_000; }

        @Override public int droppedUnsaid() { return 0; }

        @Override public void release() {
            if (released) return;
            running = false;
            released = true;
            if (all.chosen != null) all.chosen.leave(this);
            long cost = all.releaseCosts ? (loaded ? RELEASE_LOADED_MS : RELEASE_UNLOADED_MS) : 0;
            all.note.accept("player " + number + " of " + location + " released, main busy "
                    + cost + " ms");
            all.busy.accept(cost);
        }
    }

    public static Players players(MainThread main, LongConsumer busy, Consumer<String> note) {
        return new Players(main, busy, note);
    }

    public static void focus(MediaPresenter presenter, SharedFocus.Part part) {
        part.tell(presenter.presentOn(new Presence.Session() {
            @Override public void open(SessionFacts initial) {}
            @Override public void say(SessionFacts facts) {}
            @Override public void close() {}
        }, part));
    }

    /** The presenter of the app, with the production track and focus boundaries. */
    public static MediaPresenter presenter(MainThread main, Players players,
            MediaPresenter.Host host, ReceiverLog log) {
        MediaPresenter presenter = new MediaPresenter(main, host, log, 1920, 1080,
                SenderRelay.relays(main, log), (trial, captions, chosen) -> {
                    players.chosen = chosen;
                    return players;
                });
        presenter.trial().holdStarts(0);
        return presenter;
    }
}
