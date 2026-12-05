package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderClock;

public class MusicJoinRepauseTest {
    @Test public void anotherTelevisionPauseBeforeAnyNewSoundKeepsTheOriginalBoundary() throws Exception {
        check(true);
    }

    @Test public void aPhonePauseBeforeAnyNewSoundKeepsTheOriginalAcceptedPause() throws Exception {
        check(false);
    }

    private static void check(boolean television) throws Exception {
        MusicJoinTestInput input = new MusicJoinTestInput();
        int rate = MusicJoinTestInput.RATE, frame = MusicJoinTestInput.FRAME;
        long lead = 1_750_000_000L, pause = nanos(rate) - lead - 260_000_000L;
        SenderClock clock = new SenderClock();
        clock.onExchange(0, 0, 0, 0);
        HeldSound held = new HeldSound(MusicJoinTestInput.FORMAT, new PcmDecoder());
        List<SoundPiece> unheard = new ArrayList<>();
        for (int at = 0; at < rate; at += frame) {
            int count = Math.min(frame, rate - at);
            unheard.add(new SoundPiece(at, count, Arrays.copyOfRange(input.pcm, at * 2,
                    (at + count) * 2), nanos(at), nanos(at) - lead));
        }
        held.orderedPause(pause, clock, unheard);
        held.prepareWith(MusicJoinTestInput.DEVICES);
        MusicJoinPreparation originalPlan = held.preparation();
        held.begin(unheard, 0);
        for (int at = rate; at < rate * 3 / 2; at += frame) {
            int count = Math.min(frame, rate * 3 / 2 - at);
            held.take(SentFrames.frame(new byte[count * 4], at, nanos(at)),
                    nanos(at) - lead, true, false);
        }
        assertFalse(held.aheadCame());
        assertEquals(rate * 260 / 1000, held.orderedTailFrames());
        long[] now = {pause};
        ResumeGate gate = new ResumeGate(() -> now[0]);
        gate.streamOpened(false, false);
        gate.ordered(MusicCommand.PAUSE);
        now[0] += 335_000_000L;
        gate.state(true);
        now[0] += 100_000_000L;
        gate.ordered(MusicCommand.PLAY);
        now[0] += 50_000_000L;
        gate.state(false);
        now[0] += 200_000_000L;
        if (television) gate.ordered(MusicCommand.PAUSE);
        gate.state(true);
        SoundResume resume = new SoundResume(MusicJoinTestInput.FORMAT, clock,
                new PlaybackDelay(), gate, ReceiverLog.NONE, MusicJoinTestInput.DEVICES);
        MusicJoinTestInput.field(resume, "held", held);
        MusicJoinTestInput.field(resume, "holding", true);
        SimulatedOutput.Clock time = new SimulatedOutput.Clock();
        AudioPlayback playback = new AudioPlayback(MusicJoinTestInput.FORMAT, clock,
                new PlaybackDelay(), new PlaybackStats(false), ReceiverLog.NONE,
                new PcmDecoder(), new SimulatedOutput(time), () -> time.now, () -> false);
        resume.paused(playback, List.of(), false, false);
        assertSame("without new sound the original preparation is still the same pause",
                originalPlan, held.preparation());
        assertTrue(held.acceptedPause());
        assertEquals("P + A of the first pause", rate * 260 / 1000, held.orderedTailFrames());
        int newFrom = rate * 3 / 2;
        for (int at = 0; at < rate * 450 / 1000; at += frame) {
            AudioPlayer.Arrival packet = input.packet(newFrom + at, rate + at, frame);
            held.take(SentFrames.frame(packet.frame.payload, newFrom + at, nanos(newFrom + at)),
                    nanos(newFrom + at) - lead, true, true);
        }
        List<SoundPiece> released = held.release();
        originalPlan.awaitForTest();
        SoundPiece tail = released.stream().filter(piece -> piece.held && piece.end() > newFrom - frame)
                .findFirst().orElseThrow();
        assertNotNull(originalPlan.copy(tail.samples, 0, tail.samples.length,
                tail.position, new short[tail.samples.length]));
        assertTrue(originalPlan.summary(), originalPlan.summary().contains("applied"));
        playback.closeDiagnostic();
    }

    private static long nanos(long frames) { return frames * 1_000_000_000L / MusicJoinTestInput.RATE; }
}
