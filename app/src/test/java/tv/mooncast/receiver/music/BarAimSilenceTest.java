package tv.mooncast.receiver.music;

import static org.junit.Assert.*;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.function.Consumer;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.playback.SeekOutputGain;

public final class BarAimSilenceTest {
    @Test public void isolatedAndThreeDistinctPressesNeverMute() {
        Rig r = new Rig();
        r.tap(0); r.tap(120); r.tap(240); r.at(1000);
        assertEquals(0, r.beginnings());
        assertEquals(0, r.endings());
    }

    @Test public void theFirstRepeatMutesEvenWhenTheCadenceRejectsItsStep() {
        Rig r = new Rig();
        r.aim.side(true, 0, 0);
        r.at(50);
        r.aim.side(true, 1, 50);
        assertEquals(1, r.beginnings());
        r.aim.side(true, 2, 100);
        assertEquals(1, r.beginnings());
    }

    @Test public void onlyTheFinalOrdersConfirmationArmsTheGain() {
        Rig r = new Rig();
        r.hold();
        r.confirm(0, 10_000);
        r.at(800);
        r.aim.up(true, 1, 800);
        r.at(1100);
        assertEquals(2, r.sent.size());
        assertFalse(r.requestHasAnchor());
        r.confirm(0, 20_000);
        assertFalse(r.requestHasAnchor());
        r.confirm(1, 30_000);
        assertTrue(r.requestHasAnchor());
        assertEquals(0, r.endings());
    }

    @Test public void aHoldWithoutEnoughFinalGainUsesItsConfirmedStart() {
        Rig r = new Rig();
        r.aim.side(true, 0, 0);
        r.at(50);
        r.aim.side(true, 1, 50); // A repeat, but before the next 200 ms step.
        r.confirm(0, 10_000);
        r.aim.up(true, 1, 50);
        r.at(350);
        assertEquals(1, r.sent.size());
        assertTrue(r.requestHasAnchor());
    }

    @Test public void releaseHasAHardFourSecondLimitEvenWhenFinalOrderWaits() {
        Rig r = new Rig();
        r.answer = false;
        r.hold();
        r.aim.up(true, 1, 400);
        r.at(4399);
        assertEquals(0, r.endings());
        r.at(4400);
        assertEquals(1, r.endings());
        assertTrue(r.log.stream().anyMatch(s -> s.contains("reason=release_timeout")));
    }

    @Test public void anInheritedCutUsesTheNewReleaseDeadline() {
        Rig r = new Rig();
        r.hold(); r.aim.up(true, 1, 400);
        r.at(750); r.confirm(1, 20_000);
        r.at(900); r.aim.side(true, 0, 900);
        r.at(950); r.aim.up(true, 0, 950);
        r.at(1450); r.confirm(2, 40_000);
        r.at(4949);
        assertEquals("the previous release deadline must not restore the sound", 0, r.endings());
        r.at(4950);
        assertEquals(1, r.endings());
        assertTrue(r.log.stream().anyMatch(s -> s.contains("reason=release_timeout")));
    }

    @Test public void aSecondReleaseInsideTheSettleWindowRestartsTheDeadline() {
        Rig r = new Rig();
        r.hold(); r.aim.up(true, 1, 400);
        r.at(600); r.aim.side(true, 0, 600);
        r.at(650); r.aim.up(true, 0, 650);
        r.at(1000); r.confirm(1, 20_000);
        r.at(4649);
        assertEquals(0, r.endings());
        r.at(4650);
        assertEquals(1, r.endings());
        assertTrue(r.log.stream().anyMatch(s -> s.contains("reason=release_timeout")));
    }

    @Test public void expiryOfTheLatestOrderReleasesTheGain() {
        Rig r = new Rig();
        r.hold();
        r.aim.up(true, 1, 400);
        r.at(700);
        r.at(2700);
        assertEquals(1, r.endings());
        assertTrue(r.log.stream().anyMatch(s -> s.contains("silence end reason=expired")));
    }

    @Test public void aFiveSecondHoldOutlivesTheUnconfirmedStart() {
        Rig r = new Rig();
        r.hold();
        for (long at = 600; at <= 5000; at += 200) {
            r.at(at); r.aim.side(true, (int) (at / 200), at);
        }
        assertEquals(1, r.beginnings());
        assertEquals(0, r.endings());
        r.aim.up(true, 30, 5000);
        r.at(5300);
        assertEquals(2, r.sent.size());
        r.at(7299);
        assertEquals(0, r.endings());
        r.at(7300);
        assertEquals(1, r.endings());
    }

    @Test public void aRepeatWithoutAnyPossibleJumpDoesNotMute() {
        Rig r = new Rig();
        r.position = 239_000;
        r.hold();
        assertTrue(r.sent.isEmpty());
        assertEquals(0, r.beginnings());
    }

    @Test public void anEarlyNextTrackSheetKeepsTheConfirmedTargetSilentUntilItsAnchor() {
        Rig r = new Rig();
        r.aim.track("", 240_000);
        r.hold(); r.aim.up(true, 1, 400); r.at(700);
        r.confirm(1, 150_000);
        assertTrue(r.requestHasAnchor());
        r.at(1700);
        r.aim.track("", 360_000);
        assertEquals("metadata may precede the chosen sound", 0, r.endings());
        assertTrue(r.requestHasAnchor());
        r.at(4400);
        assertEquals("the release deadline still bounds the cut", 1, r.endings());
    }

    @Test public void abandonedTrackSessionAndOkEachReleaseExactlyOnce() {
        for (int cause = 0; cause < 4; cause++) {
            Rig r = new Rig();
            r.aim.track("", 240_000);
            r.hold();
            switch (cause) {
                case 0 -> r.aim.abandon();
                case 1 -> r.aim.track("", 360_000);
                case 2 -> r.aim.forget();
                default -> r.cancelSilence();
            }
            r.at(500);
            if (cause == 3) r.aim.side(true, 2, 500);
            r.at(10_000);
            assertEquals(1, r.beginnings());
            assertEquals(1, r.endings());
        }
    }

    @Test public void immobileAndAStoppedLaneNeverMute() {
        Rig immobile = new Rig();
        immobile.tap(0); immobile.at(2100);
        immobile.tap(2200); immobile.at(4300);
        assertEquals(BarAim.AppState.IMMOBILE, immobile.aim.appState());
        immobile.aim.side(true, 0, 4300);
        immobile.at(4700); immobile.aim.side(true, 1, 4700);
        assertEquals(0, immobile.beginnings());
        for (MusicCommand.Result stoppedBy : new MusicCommand.Result[] {
                MusicCommand.Result.CLOSED, MusicCommand.Result.REJECTED,
                MusicCommand.Result.UNAVAILABLE}) {
            Rig stopped = new Rig();
            stopped.result = stoppedBy;
            stopped.hold();
            assertEquals(stoppedBy.name(), 0, stopped.beginnings());
        }
    }

    @Test public void losingTimesOrThePresentationCannotStartAttenuation() {
        for (boolean times : new boolean[] {true, false}) {
            Rig r = new Rig();
            r.enabled = !times;
            r.times = times;
            r.hold();
            assertEquals(0, r.beginnings());
        }
    }

    @Test public void unanchoredProgressDoesNotReleaseBeforeTheSafetyLimit() {
        Rig r = new Rig();
        r.hold(); r.aim.up(true, 1, 400); r.at(700);
        r.progress = new TrackProgress(r.sent.get(1).positionMs(), 240_000, 0, -1, 0);
        r.aim.progress(r.progress.positionMs);
        assertFalse(r.requestHasAnchor());
        r.at(4400);
        assertEquals(1, r.endings());
    }

    @Test public void aBusyEndDroppedForNoGainUsesTheConfirmedRestoredStart() {
        Rig r = busyEndDropped();
        assertTrue("the restored START is now the final order of the gesture", r.requestHasAnchor());
    }

    @Test public void aSetupBeforeABusyEndKeepsTheConfirmedRestoredStart() {
        Rig r = busyEndDropped(600);
        assertTrue("the proved START can open at the new stream's first sound", r.requestHasAnchor());
    }

    @Test public void setupBeforeABusyRestoreCannotReuseThePreviousStreamsConfirmation() {
        for (Rig r : List.of(busyEndDropped(725), busyEndDropped(600, 725), busyEndDropped(600, 775))) {
            assertFalse("SETUP invalidated even the restored START's old RTP anchor", r.requestHasAnchor());
        }
    }

    @Test public void aPreviousConfirmationDuringABusyEndBecomesItsRestoredAnchor() {
        Rig r = new Rig();
        r.tap(0); r.at(50); r.confirm(0, 1000); r.at(350);
        assertEquals(BarAim.AppState.MOVING, r.aim.appState());
        r.at(5000); r.position = 222_300;
        r.aim.side(true, 0, 5000);
        assertEquals(237_300, r.sent.get(1).positionMs());
        r.at(5400); r.aim.side(true, 1, 5400);
        r.answer = false;
        r.aim.up(true, 1, 5400);
        r.at(5700);
        assertEquals(3, r.sent.size());
        r.at(5725); r.confirm(1, 10_000);
        assertTrue(r.log.stream().anyMatch(s -> s.contains("verdict=previous")));
        assertFalse("the in-flight END is still the selected final order", r.requestHasAnchor());
        r.at(5750); r.completions.get(2).accept(MusicCommand.Result.BUSY);
        assertFalse("retry still waits", r.requestHasAnchor());
        r.at(5800);
        assertTrue(r.log.stream().anyMatch(s -> s.contains("dropped reason=no_final_gain")));
        assertEquals(3, r.sent.size());
        assertTrue("the proved predecessor became the final order", r.requestHasAnchor());
    }

    private static Rig busyEndDropped(long... setupTimesMs) {
        Rig r = new Rig();
        r.position = 227_300;
        r.aim.side(true, 0, 0);
        r.at(50); r.confirm(0, 10_000);
        assertEquals(BarAim.AppState.MOVING, r.aim.appState());
        r.at(400); r.aim.side(true, 1, 400);
        r.answer = false;
        r.aim.up(true, 1, 400);
        for (long setupTime : setupTimesMs) r.later(r::setup, setupTime - r.now);
        r.at(700);
        assertEquals(2, r.sent.size());
        assertEquals(239_000, r.sent.get(1).positionMs());
        r.at(750); r.completions.get(1).accept(MusicCommand.Result.BUSY);
        assertFalse("a retry still waits; the earlier anchor cannot open it", r.requestHasAnchor());
        r.at(800);
        assertTrue(r.log.stream().anyMatch(s -> s.contains("dropped reason=no_final_gain")));
        assertEquals(2, r.sent.size());
        return r;
    }

    private static final class Rig implements BarAim.Host {
        private record Task(long due, long sequence, Runnable run) {}
        final SeekOutputGain gain = new SeekOutputGain();
        final List<String> log = new ArrayList<>();
        final List<MusicCommand> sent = new ArrayList<>();
        final List<Consumer<MusicCommand.Result>> completions = new ArrayList<>();
        final PriorityQueue<Task> tasks = new PriorityQueue<>(
                Comparator.comparingLong(Task::due).thenComparingLong(Task::sequence));
        final BarAim aim = new BarAim(this);
        long now, sequence;
        long position = 60_000;
        boolean answer = true, enabled = true, times = true;
        MusicCommand.Result result = MusicCommand.Result.ACKNOWLEDGED;
        TrackProgress progress;
        void at(long until) {
            while (!tasks.isEmpty() && tasks.peek().due <= until) {
                Task t = tasks.remove(); now = t.due; t.run.run();
            }
            now = until;
        }
        void tap(long at) { at(at); aim.side(true, 0, at); aim.up(true, 0, at); }
        void hold() { aim.side(true, 0, 0); at(400); aim.side(true, 1, 400); }
        void confirm(int order, long anchor) {
            progress = new TrackProgress(sent.get(order).positionMs(), 240_000,
                    now * 1_000_000, anchor, 48_000);
            aim.progress(progress.positionMs);
        }
        void setup() {
            try {
                var open = SeekOutputGain.class.getDeclaredMethod("streamOpened", long.class);
                open.setAccessible(true);
                open.invoke(gain, now * 1_000_000);
                aim.streamOpened();
            } catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
        }
        long beginnings() { return log.stream().filter(s -> s.contains("silence begin")).count(); }
        long endings() { return log.stream().filter(s -> s.contains("silence end")).count(); }
        void cancelSilence() {
            try { BarAim.class.getMethod("cancelSilence", String.class).invoke(aim, "ok"); }
            catch (NoSuchMethodException absentBeforeTheFix) { }
            catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
        }
        boolean requestHasAnchor() {
            try {
                var field = SeekOutputGain.class.getDeclaredField("request"); field.setAccessible(true);
                Object request = ((java.util.concurrent.atomic.AtomicReference<?>) field.get(gain)).get();
                var gesture = request.getClass().getDeclaredMethod("gesture"); gesture.setAccessible(true);
                return gain.anchored(gesture.invoke(request));
            } catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
        }
        public SeekOutputGain seekOutputGain() { return gain; }
        public boolean enabled() { return enabled; }
        public long nowMs() { return now; }
        public long positionMs() { return position + now; }
        public long durationMs() { return 240_000; }
        public boolean timesShown() { return times; }
        public boolean paused() { return false; }
        public Object progressToken() { return progress; }
        public void later(Runnable task, long delay) { tasks.add(new Task(now + delay, sequence++, task)); }
        public void changed() {}
        public void send(MusicCommand command, Consumer<MusicCommand.Result> completion) {
            sent.add(command);
            completions.add(completion);
            if (answer) completion.accept(result);
        }
        public void accepted(MusicCommand command) {}
        public void log(String line) { log.add(line); }
    }
}
