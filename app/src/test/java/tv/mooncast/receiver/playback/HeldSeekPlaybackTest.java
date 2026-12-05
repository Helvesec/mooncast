package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.music.BarAim;

/** A continuous sender changes the music without discarding its 1.75 seconds of lead. */
public final class HeldSeekPlaybackTest {
    @Test public void aPastProgressKeepsOldQueuedMusicSilentUntilTheChosenPlace() throws Exception {
        for (int phase : new int[] {0, 8, 16})
            for (int delay : new int[] {12, 15, 18}) measured(phase, delay);
    }

    @Test public void mainThreadDelayDoesNotAdvanceTheReceivedEdge() throws Exception {
        reported(15, 30, 0);
    }

    @Test public void lateMainThreadDeliveryStillUsesTheOriginalReceivedEdge() throws Exception {
        reported(15, 100, 0);
    }

    @Test public void aLateProgressDoesNotSkipTheBeginningOfTheChosenMusic() throws Exception {
        reported(594, 0, 0);
    }

    @Test public void delayedPacketsCannotBringBackOldMusic() throws Exception {
        reported(15, 0, 40);
    }

    @Test public void anInterruptedRtpStreamDoesNotExtrapolatePastItsReceivedSound() throws Exception {
        SeekOutputGain gain = new SeekOutputGain();
        Object gesture = new Object();
        gain.mute(gesture);
        SimulatedOutput.Clock time = new SimulatedOutput.Clock();
        var input = gain.input(PausedMusicRig.RATE, PausedMusicRig.FRAME);
        input.received(10_000, time.now);
        time.pass(300 * PausedMusicRig.MS);
        gain.at(gesture, new TrackProgress(70_000, 240_000, time.now, 9_000, PausedMusicRig.RATE));
        var output = gain.output(PausedMusicRig.RATE, 2);
        output.write(new SimulatedOutput(time), new short[4_000], 0, 4_000, 10_000, time.now, false);
        assertTrue("an RTP pause must not advance the opening by hundreds of milliseconds",
                gain.reached(gesture));
    }

    private void reported(int reportDelayMs, int mainDelayMs, int audioLagMs) throws Exception {
        Aim r = new Aim();
        r.audio.playFor(2000, false);
        r.aim.side(true, 0, r.nowMs());
        r.audio.run(400);
        r.aim.side(true, 1, r.nowMs());
        r.audio.run(600);
        r.aim.up(true, 1, r.nowMs());
        r.audio.run(370);
        r.audio.audioDeliveryLagMs = audioLagMs;
        r.audio.run(70);
        assertEquals(2, r.sent.size());
        long chosenMs = r.sent.get(1).positionMs();
        long chosen = chosenMs * PausedMusicRig.RATE / 1000;
        long moved = r.audio.time.now;
        long due = r.audio.dueNs(r.audio.head());
        r.audio.appMoves(chosen);
        r.audio.run(reportDelayMs);
        long elapsed = (r.audio.time.now - moved) / PausedMusicRig.MS;
        r.progress = new TrackProgress(chosenMs + elapsed, 400_000, r.audio.time.now,
                (r.audio.due() - 230L * PausedMusicRig.RATE / 1000) & 0xffffffffL,
                PausedMusicRig.RATE);
        SeekOutputGain.Anchor observed = r.seekOutputGain().capture(r.progress);
        r.audio.run(mainDelayMs);
        r.aim.progress(r.progress.positionMs, observed);
        r.audio.run(2250);
        var heard = r.audio.heard(due - 200 * PausedMusicRig.MS, Long.MAX_VALUE);
        assertFalse("the chosen place must be heard", heard.isEmpty());
        long gap = (heard.get(0).atNs - due) / PausedMusicRig.MS;
        assertTrue("old sound escaped: delta_ms=" + gap, heard.get(0).atNs >= due);
        assertTrue("the start of the chosen music was skipped: delta_ms=" + gap,
                heard.get(0).atNs <= due + 50 * PausedMusicRig.MS);
        int afterRamp = PausedMusicRig.RATE / 50;
        assertTrue("the opening ramp must contain only chosen music",
                heard.get(afterRamp).place() - afterRamp >= chosen);
        assertTrue(r.log.toString(), r.log.stream().anyMatch(s -> s.contains("end reason=anchor")));
    }

    private static final class Aim implements BarAim.Host {
        final PausedMusicRig audio = new PausedMusicRig();
        final BarAim aim = new BarAim(this);
        final List<MusicCommand> sent = new ArrayList<>();
        final List<String> log = new ArrayList<>();
        TrackProgress progress;

        public SeekOutputGain seekOutputGain() { return audio.renderer.seekGain(); }
        public Object progressToken() { return progress; }
        public long nowMs() { return audio.time.now / PausedMusicRig.MS; }
        public long positionMs() { return 60_000; }
        public long durationMs() { return 400_000; }
        public boolean timesShown() { return true; }
        public boolean paused() { return false; }
        public void later(Runnable task, long delay) { audio.in(delay, task); }
        public void changed() {}
        public void send(MusicCommand command, Consumer<MusicCommand.Result> complete) {
            sent.add(command);
            complete.accept(MusicCommand.Result.ACKNOWLEDGED);
        }
        public void accepted(MusicCommand command) {}
        public void log(String line) { log.add(line); }
    }

    private void measured(int phase, int confirmationDelay) throws Exception {
        PausedMusicRig r = new PausedMusicRig();
        r.playFor(2000 + phase, false);
        SeekOutputGain gain = r.renderer.seekGain();
        Object gesture = new Object();
        long muted = r.time.now;
        gain.mute(gesture);
        r.run(700);
        long target = 120L * PausedMusicRig.RATE;
        long targetDue = r.dueNs(r.head());
        r.appMoves(target);
        r.run(confirmationDelay);
        long confirmed = r.time.now;
        gain.deadline(gesture, confirmed / PausedMusicRig.MS + 4000);
        gain.at(gesture, new TrackProgress(120_000, 400_000, confirmed,
                (r.due() - 230L * PausedMusicRig.RATE / 1000) & 0xffffffffL,
                PausedMusicRig.RATE));
        r.run(2300);
        var heard = r.heard(muted + 300 * PausedMusicRig.MS, Long.MAX_VALUE);
        assertFalse("the chosen place must be heard", heard.isEmpty());
        int afterRamp = PausedMusicRig.RATE / 50;
        long firstPlace = heard.get(afterRamp).place() - afterRamp;
        assertTrue("the opening ramp must contain only chosen music: samples_before_target="
                + (target - firstPlace), firstPlace >= target);
        assertTrue("old music escaped before the target: delta_ms="
                        + (heard.get(0).atNs - targetDue) / PausedMusicRig.MS,
                heard.get(0).atNs >= targetDue - 50 * PausedMusicRig.MS);
        assertTrue("the target must return within 50 ms", heard.get(0).atNs
                <= targetDue + 50 * PausedMusicRig.MS);
        assertTrue("all PCM following the opening ramp must belong to the chosen place",
                heard.stream().skip(afterRamp)
                .allMatch(s -> s.place() >= target));
        assertEquals("anchor", gain.completed(gesture, r.time.now / PausedMusicRig.MS));
        assertEquals("seeking must not flush the output", 0, r.outputs.get(0).discards);
    }
}
