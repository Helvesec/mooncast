package tv.mooncast.receiver.music;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.function.Consumer;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.playback.AudioPosition;

/** Real presentation and sender clocks with a deterministic main-thread queue. */
final class BarAimMusicRig implements MusicHost {
    static final long MS = 1_000_000L;
    static final int RATE = 44_100;
    static final long LENGTH = 240_000;
    private record Task(long due, long sequence, Runnable run) {}
    final List<MusicCommand> commands = new ArrayList<>();
    final List<Consumer<MusicCommand.Result>> replies = new ArrayList<>();
    final List<MusicCommand> confirmed = new ArrayList<>();
    final List<MusicCommand.Result> unavailable = new ArrayList<>();
    final List<String> journal = new ArrayList<>();
    private final PriorityQueue<Task> tasks = new PriorityQueue<>(
            Comparator.comparingLong(Task::due).thenComparingLong(Task::sequence));
    private Object generation = new Object();
    final NowPlaying<String> music = new NowPlaying<>(this, () -> false);
    int changes;
    int hundredMsTasks;
    final NowPlaying.Screen screen = new NowPlaying.Screen() {
        @Override public void onTrackChanged() { changes++; }
        @Override public void onMusicEnded() { }
    };
    long nowMs = 1_000_000;
    long heard = 1_000_000;
    long sequence;
    boolean playing = true;
    boolean awake = true;
    boolean outputAvailable = true;
    boolean streamOpen = true;

    void open(long positionMs) {
        music.onSessionOpened("");
        music.onSoundOpened();
        music.onTrackInfo(new TrackInfo("\u25a1", "", ""), nanoTime());
        music.onPlaybackState(TrackPlaybackState.PLAYING, nanoTime());
        report(positionMs, LENGTH, 0);
        advance(NowPlaying.OPEN_DELAY_MS);
        assertTrue(music.attach(screen));
        assertTrue(music.timesShown());
    }

    void advance(long ms) {
        long end = nowMs + ms;
        int guard = 0;
        while (!tasks.isEmpty() && tasks.peek().due <= end) {
            if (++guard > 20_000) fail("main-thread timer did not settle");
            Task next = tasks.remove();
            moveTo(Math.max(nowMs, next.due));
            next.run.run();
        }
        moveTo(end);
    }

    private void moveTo(long to) {
        if (playing && streamOpen && to > nowMs) {
            heard += (to - nowMs) * RATE / 1000;
            outputAvailable = true;
        }
        nowMs = to;
        music.tick(nanoTime(), playing);
    }

    void down(boolean forward, int repeats) {
        music.barAim().side(forward, repeats, nowMs);
    }

    void up(boolean forward, int repeats) {
        music.barAim().up(forward, repeats, nowMs);
    }

    void tap(boolean forward) { down(forward, 0); up(forward, 0); }

    void reply(int index, MusicCommand.Result result) { replies.get(index).accept(result); }

    void replyLast(MusicCommand.Result result) { reply(replies.size() - 1, result); }

    void state(boolean paused) {
        music.onPlaybackState(paused ? TrackPlaybackState.PAUSED : TrackPlaybackState.PLAYING,
                nanoTime());
        playing = !paused;
    }

    void report(long position, long length, long anchorOffsetMs) {
        music.onProgress(new TrackProgress(position, length, nanoTime(),
                heard + anchorOffsetMs * RATE / 1000, RATE), nanoTime());
        music.tick(nanoTime(), playing);
    }

    List<Long> targets() {
        return commands.stream().filter(MusicCommand::movesPosition)
                .map(MusicCommand::positionMs).toList();
    }

    void closeStream() {
        streamOpen = outputAvailable = false;
        music.onSoundClosed();
    }

    void reopenStream() {
        generation = new Object();
        streamOpen = true;
        outputAvailable = false;
        music.onSoundOpened();
    }

    @Override public AudioPosition.Snapshot audioPosition() {
        if (!outputAvailable) return null;
        return new AudioPosition.Snapshot(heard, RATE, nanoTime(), generation);
    }
    @Override public long nanoTime() { return nowMs * MS; }
    @Override public void openMusicScreen() { }
    @Override public void later(Runnable run, long delayMs) {
        if (delayMs == 100) hundredMsTasks++;
        tasks.add(new Task(nowMs + delayMs, sequence++, run));
    }
    @Override public boolean musicDeviceAwake() { return awake; }
    @Override public void musicCommand(MusicCommand command,
            Consumer<MusicCommand.Result> completed) {
        commands.add(command);
        replies.add(completed);
    }
    @Override public void musicMoveConfirmed(MusicCommand command) { confirmed.add(command); }
    @Override public void musicAimLog(String line) { journal.add(line); }
    @Override public void onMusicCommandUnavailable(MusicCommand.Result reason, boolean mute) {
        unavailable.add(reason);
    }
    @Override public void onViewerSilenced(boolean silenced) { fail("unexpected local mute"); }
}
