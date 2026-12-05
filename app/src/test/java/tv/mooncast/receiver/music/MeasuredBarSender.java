package tv.mooncast.receiver.music;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.function.Consumer;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.playback.AudioPosition;

/** Deterministic sender: execution at 130 ms, target + 15 ms reports at most twice a second. */
final class MeasuredBarSender implements BarAim.Host {
    static final long MEASURED_ANCHOR_MS = -230;
    static final long FUTURE_ANCHOR_MS = 2_000;
    static final int RATE = 44_100;
    static final long NS_PER_MS = 1_000_000;
    static final long EXECUTION_MS = 130;
    static final long REPORT_INTERVAL_MS = 500;
    static final long REPORT_POSITION_MS = 15;

    record Order(long atMs, long targetMs, Consumer<MusicCommand.Result> completion) { }
    private record Task(long atMs, long sequence, Runnable run) { }

    final List<Order> orders = new ArrayList<>();
    final List<Long> attempts = new ArrayList<>();
    final List<Long> reportTimes = new ArrayList<>();
    final List<String> journal = new ArrayList<>();
    final List<MusicCommand> accepted = new ArrayList<>();
    final PriorityQueue<Task> tasks = new PriorityQueue<>(Comparator
            .comparingLong(Task::atMs).thenComparingLong(Task::sequence));
    final TrackClock clock = new TrackClock(this::snapshot);
    final BarAim aim = new BarAim(this);
    final long anchorMs;
    long now;
    long duration = 4_590_533;
    long sampleMs;
    long sequence;
    long ackDelayMs = 10;
    long reportDelayMs = EXECUTION_MS;
    long quietUntil;
    long lastReportAt = -REPORT_INTERVAL_MS;
    long lastExecuted = -1;
    long busyUntil;
    long refusedAfterMs;
    MusicCommand.Result delayedRefusal;
    int changes;
    Runnable onChanged = () -> {};
    int supersedeCount;
    boolean reports = true;
    boolean acknowledges = true;
    boolean executes = true;
    boolean paused;
    boolean open = true;
    boolean outputAvailable = true;
    boolean times = true;
    Object stream = new Object();
    TrackProgress latestReport;

    MeasuredBarSender() { this(MEASURED_ANCHOR_MS, 60_000); }

    MeasuredBarSender(long anchorMs, long positionMs) {
        this.anchorMs = anchorMs;
        clock.soundOpened();
        clock.told(new TrackProgress(positionMs, duration, 0, snapshot().samplePosition, RATE), 0);
        aim.track("", duration);
        aim.streamOpened();
    }

    void at(long timeMs) {
        if (timeMs < now) throw new IllegalArgumentException("Clock went backwards");
        int count = 0;
        while (!tasks.isEmpty() && tasks.peek().atMs <= timeMs) {
            if (++count > 100_000) throw new AssertionError("Scheduler did not settle");
            Task task = tasks.remove();
            advance(task.atMs);
            task.run.run();
        }
        advance(timeMs);
    }

    private void advance(long timeMs) {
        if (open && !paused && timeMs > now) {
            sampleMs += timeMs - now;
            outputAvailable = true;
        }
        now = timeMs;
        clock.tick(now * NS_PER_MS, open && !paused);
    }

    void down(long atMs, boolean forward, int repeats) {
        at(atMs);
        aim.side(forward, repeats, atMs);
    }

    void up(long atMs, boolean forward) {
        at(atMs);
        aim.up(forward, 0, atMs);
    }

    void tap(long atMs, boolean forward) {
        down(atMs, forward, 0);
        up(atMs + 40, forward);
    }

    void hold(long startMs, long lengthMs, boolean forward) {
        down(startMs, forward, 0);
        int repeats = 0;
        for (long t = startMs + 400; t <= startMs + lengthMs; t += 50)
            down(t, forward, ++repeats);
        up(startMs + lengthMs, forward);
    }

    void report(long positionMs) { report(positionMs, anchorMs); }

    void report(long positionMs, long offsetMs) {
        latestReport = new TrackProgress(positionMs, duration, now * NS_PER_MS,
                (1_000_000 + sampleMs * RATE / 1000) + offsetMs * RATE / 1000, RATE);
        clock.told(latestReport, now * NS_PER_MS);
        reportTimes.add(now);
        aim.progress(positionMs);
    }

    void pause(boolean value) {
        paused = value;
        clock.state(value ? TrackPlaybackState.PAUSED : TrackPlaybackState.PLAYING,
                now * NS_PER_MS, open);
        aim.pausedChanged();
    }

    void closeStream() {
        open = false;
        outputAvailable = false;
        clock.soundClosed();
    }

    void reopenStream() {
        stream = new Object();
        open = true;
        outputAvailable = false;
        clock.soundOpened();
        aim.streamOpened();
    }

    void silent() { reports = false; executes = false; }

    List<Long> targets() { return orders.stream().map(Order::targetMs).toList(); }

    @Override public long nowMs() { return now; }
    @Override public long positionMs() { return clock.positionMs(); }
    @Override public long durationMs() { return duration; }
    public Object progressToken() { return latestReport; }
    public boolean reportApplied(Object token) {
        return token != null && clock.report() == token;
    }
    @Override public boolean timesShown() { return times; }
    @Override public boolean paused() { return paused; }
    @Override public void changed() { changes++; onChanged.run(); }
    @Override public void accepted(MusicCommand command) { accepted.add(command); }
    @Override public void log(String line) { journal.add(line); }
    @Override public void later(Runnable task, long delayMs) {
        tasks.add(new Task(now + Math.max(0, delayMs), sequence++, task));
    }

    @Override public void send(MusicCommand command, Consumer<MusicCommand.Result> completed) {
        attempts.add(now);
        if (delayedRefusal != null) {
            MusicCommand.Result result = delayedRefusal;
            delayedRefusal = null;
            later(() -> completed.accept(result), refusedAfterMs);
            return;
        }
        if (now < busyUntil) {
            completed.accept(MusicCommand.Result.BUSY);
            return;
        }
        if (supersedeCount > 0) {
            supersedeCount--;
            completed.accept(MusicCommand.Result.SUPERSEDED);
            return;
        }
        Order order = new Order(now, command.positionMs(), completed);
        orders.add(order);
        if (acknowledges) later(() -> completed.accept(MusicCommand.Result.ACKNOWLEDGED),
                ackDelayMs);
        if (executes) later(() -> lastExecuted = order.targetMs, EXECUTION_MS);
        if (reports) {
            long earliest = Math.max(now + reportDelayMs, lastReportAt + REPORT_INTERVAL_MS);
            later(this::emit, Math.max(earliest, quietUntil) - now);
        }
    }

    private void emit() {
        if (!reports || paused || !open || lastExecuted < 0) return;
        if (now < quietUntil || now - lastReportAt < REPORT_INTERVAL_MS) {
            later(this::emit, Math.max(quietUntil,
                    lastReportAt + REPORT_INTERVAL_MS) - now);
            return;
        }
        // A queued report describes the latest order actually executed when it is emitted.
        lastReportAt = now;
        report(lastExecuted + REPORT_POSITION_MS);
    }

    private AudioPosition.Snapshot snapshot() {
        if (!outputAvailable) return null;
        return new AudioPosition.Snapshot(1_000_000 + sampleMs * RATE / 1000,
                RATE, now * NS_PER_MS, stream);
    }
}
