package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.function.Consumer;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.music.BarAim;
import tv.mooncast.receiver.music.MusicHost;
import tv.mooncast.receiver.music.NowPlaying;

/** The position-confirmation hook reaches the real held-sound gate through MusicHost. */
public final class BarAimResumeTest {
    @Test public void a200WithoutAMoveKeepsTheSoundHeldAtANearbyPause() {
        Rig rig = new Rig();
        rig.playing();
        rig.tap();
        rig.reply(MusicCommand.Result.ACKNOWLEDGED);
        assertTrue("an acknowledgment alone must not mark the audio as moved",
                rig.confirmed.isEmpty());
        rig.advance(1_000);
        rig.hold();
        assertEquals("a pause within 2.5 seconds retains all of its queued audio",
                Long.MIN_VALUE, rig.gate.holdFrom());
        rig.advance(1_000);
        rig.music.onViewerCommand(MusicCommand.PLAY);
        rig.reply(MusicCommand.Result.ACCEPTED);
        assertEquals("the held audio can answer PLAY before the sender's next report",
                ResumeGate.Answer.PLAY, rig.ask());
    }

    @Test public void aMoveMadeInPauseIsConfirmedAtResume() {
        Rig rig = new Rig();
        rig.playing();
        rig.hold();
        rig.tap();
        long target = rig.lastCommand().positionMs();
        rig.reply(MusicCommand.Result.ACKNOWLEDGED);
        rig.advance(8_000);
        assertEquals(target, rig.music.barAim().shownPositionMs());
        assertEquals(BarAim.AppState.UNKNOWN, rig.music.barAim().appState());
        assertTrue(rig.confirmed.isEmpty());
        rig.state(false);
        rig.advance(130);
        // The app must call the hook; ResumeGate's independent progress inference would
        // otherwise conceal a missing SaidTrack -> MusicHost confirmation path.
        rig.music.onProgress(rig.place(target + 15), rig.nanoTime());
        assertEquals(List.of(MusicCommand.position(target)), rig.confirmed);
        assertEquals("the viewer moved the track", rig.gate.refusal());
        assertEquals(ResumeGate.Answer.REFUSE, rig.ask());
        assertEquals(BarAim.AppState.MOVING, rig.music.barAim().appState());
    }

    @Test public void aBackwardMoveInPauseRequiresMovementBeforeRefusingHeldSound() {
        Rig rig = new Rig();
        rig.playing();
        rig.hold();
        long before = rig.music.positionMs();
        rig.music.barAim().side(false, 0, rig.nowMs);
        rig.music.barAim().up(false, 0, rig.nowMs);
        long target = rig.lastCommand().positionMs();
        rig.reply(MusicCommand.Result.ACKNOWLEDGED);
        rig.advance(10_000);
        rig.state(false);
        rig.advance(130);
        rig.music.onProgress(rig.place(before + 130), rig.nanoTime());
        assertTrue(rig.confirmed.isEmpty());
        assertNotEquals(ResumeGate.Answer.REFUSE, rig.ask());
        rig.music.onProgress(rig.place(target + 15), rig.nanoTime());
        assertEquals(List.of(MusicCommand.position(target)), rig.confirmed);
        assertEquals(ResumeGate.Answer.REFUSE, rig.ask());
    }

    @Test public void anAcknowledgmentCanProtectHeldSoundAfterMovementWasProved() {
        Rig rig = new Rig();
        rig.playing();
        rig.tap();
        long first = rig.lastCommand().positionMs();
        rig.reply(MusicCommand.Result.ACKNOWLEDGED);
        rig.advance(130);
        rig.report(first + 15);
        assertEquals(1, rig.confirmed.size());
        rig.advance(4_000);
        rig.hold();
        rig.tap();
        long second = rig.lastCommand().positionMs();
        rig.reply(MusicCommand.Result.ACKNOWLEDGED);
        assertEquals(List.of(MusicCommand.position(first), MusicCommand.position(second)),
                rig.confirmed);
        assertEquals(ResumeGate.Answer.REFUSE, rig.ask());
    }

    @Test public void aNewStreamNeedsItsOwnMovementProofBeforeAnAckCanDiscardSound() {
        Rig rig = new Rig();
        rig.playing();
        rig.tap();
        long first = rig.lastCommand().positionMs();
        rig.reply(MusicCommand.Result.ACKNOWLEDGED);
        rig.advance(130);
        rig.report(first + 15);
        rig.advance(4_000);
        rig.music.onSoundClosed();
        rig.music.onSoundOpened();
        rig.report(first + 4_000);
        rig.tap();
        rig.reply(MusicCommand.Result.ACKNOWLEDGED);
        assertEquals("a previous stream's success does not authorize this acknowledgment",
                1, rig.confirmed.size());
    }

    private static final class Rig implements MusicHost {
        private static final int RATE = 44_100;
        private static final long LENGTH = 240_000;
        private record Task(long due, long sequence, Runnable run) {}
        private final PriorityQueue<Task> tasks = new PriorityQueue<>(
                Comparator.comparingLong(Task::due).thenComparingLong(Task::sequence));
        private final List<MusicCommand> commands = new ArrayList<>();
        private final List<Consumer<MusicCommand.Result>> replies = new ArrayList<>();
        final List<MusicCommand> confirmed = new ArrayList<>();
        final ResumeGate gate = new ResumeGate(this::nanoTime);
        final NowPlaying<String> music = new NowPlaying<>(this, () -> false);
        private final Object generation = new Object();
        private long nowMs = 1_000_000;
        private long stream = 1_000_000;
        private long sequence;
        private boolean paused;
        private long heldEnd;

        void playing() {
            music.onSessionOpened("");
            music.onSoundOpened();
            music.onTrackInfo(new TrackInfo("\u25a1", "", ""), nanoTime());
            gate.streamOpened(false, false);
            gate.title("\u25a1");
            state(false);
            advance(3_000);
            report(60_000);
            assertTrue(music.attach(new NowPlaying.Screen() {
                @Override public void onTrackChanged() { }
                @Override public void onMusicEnded() { }
            }));
            state(true);
            advance(1_000);
            state(false);
            report(60_000);
            advance(5_000);
            assertTrue(music.timesShown());
        }

        void hold() {
            state(true);
            gate.holds(stream);
            heldEnd = stream + samples(1_750);
        }

        ResumeGate.Answer ask() { return gate.ask(heldEnd, heldEnd + samples(1_000)); }

        void tap() {
            music.barAim().side(true, 0, nowMs);
            music.barAim().up(true, 0, nowMs);
        }

        void state(boolean value) {
            paused = value;
            gate.state(value);
            music.onPlaybackState(value ? TrackPlaybackState.PAUSED : TrackPlaybackState.PLAYING,
                    nanoTime());
        }

        TrackProgress place(long position) {
            return new TrackProgress(position, LENGTH, nanoTime(), stream, RATE);
        }

        void report(long position) {
            TrackProgress report = place(position);
            gate.progress(report);
            music.onProgress(report, nanoTime());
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
            if (!paused) stream += samples(to - nowMs);
            nowMs = to;
            gate.received(stream + samples(1_750));
            music.tick(nanoTime(), !paused);
        }

        private static long samples(long ms) { return ms * RATE / 1_000; }
        MusicCommand lastCommand() { return commands.get(commands.size() - 1); }
        void reply(MusicCommand.Result result) {
            replies.get(replies.size() - 1).accept(result);
        }
        @Override public AudioPosition.Snapshot audioPosition() {
            return new AudioPosition.Snapshot(stream, RATE, nanoTime(), generation);
        }
        @Override public long nanoTime() { return nowMs * 1_000_000L; }
        @Override public void later(Runnable run, long delayMs) {
            tasks.add(new Task(nowMs + delayMs, sequence++, run));
        }
        @Override public void musicCommand(MusicCommand command,
                Consumer<MusicCommand.Result> completed) {
            commands.add(command);
            replies.add(result -> {
                if (result == MusicCommand.Result.ACCEPTED && !command.movesPosition())
                    gate.ordered(command);
                completed.accept(result);
            });
        }
        @Override public void musicMoveConfirmed(MusicCommand command) {
            confirmed.add(command);
            gate.ordered(command);
        }
        @Override public void openMusicScreen() { }
        @Override public void onViewerSilenced(boolean value) { fail("unexpected mute"); }
    }
}
