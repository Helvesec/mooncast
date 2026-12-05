package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.music.BarAim;

public final class HeldSeekRepressTest {
    @Test public void aTapInsideTheSettleWindowKeepsOnlyTheNewestPlaceAudible() throws Exception {
        repress(200, false, 2);
    }

    @Test public void aTapBeforeThePreviousOrderIsConfirmedKeepsOnlyTheNewestPlaceAudible()
            throws Exception {
        repress(350, false, 3);
    }

    @Test public void aTapWithThePreviousAnchorArmedKeepsOnlyTheNewestPlaceAudible() throws Exception {
        repress(500, false, 3);
    }

    @Test public void aLaterTapBeforeThePreviousAnchorKeepsOnlyTheNewestPlaceAudible() throws Exception {
        repress(1200, false, 3);
    }

    @Test public void aSecondHoldInheritsTheSilenceBeforeItsFirstRepeat() throws Exception {
        repress(500, true, 4);
    }

    private static void repress(int delayMs, boolean holdAgain, int orders) throws Exception {
        Rig r = new Rig();
        r.audio.playFor(2000, false);
        r.press();
        r.hold(1);
        long firstRelease = r.audio.time.now;
        r.audio.run(delayMs);
        r.press();
        if (holdAgain) r.hold(2);
        else r.aim.up(true, 0, r.nowMs());
        r.audio.run(3300);

        assertEquals(orders, r.sent.size());
        var heard = r.audio.heard(firstRelease, Long.MAX_VALUE);
        String scenario = "repress_ms=" + delayMs + " held_again=" + holdAgain;
        assertFalse(scenario, heard.isEmpty());
        assertTrue(scenario + " first audible sample precedes the newest target by "
                        + (r.targetDue - heard.get(0).atNs) / PausedMusicRig.MS + " ms",
                heard.get(0).atNs >= r.targetDue - 10 * PausedMusicRig.MS);
        assertTrue(scenario, heard.get(0).atNs <= r.targetDue + 50 * PausedMusicRig.MS);
        int ramp = PausedMusicRig.RATE / 100;
        assertTrue(scenario, heard.get(ramp).place() - ramp >= r.target);
        assertTrue(scenario, heard.stream().skip(ramp).allMatch(sample -> sample.place() >= r.target));
        assertEquals(scenario, 1, r.log.stream().filter(line -> line.contains("silence begin")).count());
        assertEquals(scenario, 1, r.log.stream().filter(line -> line.contains("silence end")).count());
        assertTrue(scenario, r.log.stream().anyMatch(line -> line.contains("silence end reason=anchor")));
    }

    private static final class Rig implements BarAim.Host {
        final PausedMusicRig audio = new PausedMusicRig();
        final List<String> log = new ArrayList<>();
        final List<MusicCommand> sent = new ArrayList<>();
        final BarAim aim = new BarAim(this);
        TrackProgress progress;
        long target;
        long targetDue;

        void press() { aim.side(true, 0, nowMs()); }

        void hold(int repeats) throws Exception {
            for (int repeat = 1; repeat <= repeats; repeat++) {
                audio.run(400);
                aim.side(true, repeat, nowMs());
            }
            audio.run(600);
            aim.up(true, repeats, nowMs());
        }

        public SeekOutputGain seekOutputGain() { return audio.renderer.seekGain(); }
        public Object progressToken() { return progress; }
        public long nowMs() { return audio.time.now / PausedMusicRig.MS; }
        public long positionMs() { return 60_000; }
        public long durationMs() { return PausedMusicRig.TRACK_MS; }
        public boolean timesShown() { return true; }
        public boolean paused() { return false; }
        public void later(Runnable task, long delayMs) { audio.in(delayMs, task); }
        public void changed() {}
        public void accepted(MusicCommand command) {}
        public void log(String line) { log.add(line); }

        public void send(MusicCommand command, Consumer<MusicCommand.Result> completed) {
            sent.add(command);
            completed.accept(MusicCommand.Result.ACKNOWLEDGED);
            audio.in(133, () -> {
                target = command.positionMs() * PausedMusicRig.RATE / 1000;
                targetDue = audio.dueNs(audio.head());
                audio.appMoves(target);
            });
            audio.in(148, () -> {
                long timestamp = audio.due() - 230L * PausedMusicRig.RATE / 1000;
                progress = new TrackProgress(command.positionMs() + 15, durationMs(), audio.time.now,
                        timestamp & 0xffffffffL, PausedMusicRig.RATE);
                aim.progress(progress.positionMs);
            });
        }
    }
}
