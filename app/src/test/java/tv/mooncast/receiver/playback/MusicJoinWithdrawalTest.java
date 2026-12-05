package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderClock;

public class MusicJoinWithdrawalTest {
    @Test public void abandoningBeforeTheHeldTailKeepsBothSidesOriginal() throws Exception {
        MusicJoinTestInput input = new MusicJoinTestInput();
        MusicJoinPreparation plan = input.complete();
        plan.cancel();
        assertOriginal(plan, input);
    }

    @Test public void selectingACorrectionWithoutWritingItsTailDoesNotCommitItsPlayback() throws Exception {
        MusicJoinTestInput input = new MusicJoinTestInput();
        MusicJoinPreparation plan = input.complete();
        assertNotNull(plan.copy(input.pcm, (MusicJoinTestInput.JOIN - 352) * 2,
                704, MusicJoinTestInput.JOIN - 352, new short[704]));
        plan.cancel();
        assertOriginal(plan, input);
    }

    @Test public void aContraryPlaceWithdrawsEvenAPublishedOrCommittedCorrection() throws Exception {
        for (boolean decided : new boolean[] {false, true}) {
            MusicJoinTestInput input = new MusicJoinTestInput();
            MusicJoinPreparation plan = input.complete();
            if (decided) assertNotNull(plan.copy(input.pcm, (MusicJoinTestInput.JOIN - 352) * 2,
                    704, MusicJoinTestInput.JOIN - 352, new short[704]));
            SimulatedOutput.Clock time = new SimulatedOutput.Clock();
            SenderClock clock = new SenderClock();
            clock.onExchange(time.now, time.now, time.now, time.now);
            ResumeGate gate = new ResumeGate(() -> time.now);
            MusicJoinTestInput.field(gate, "contrary", true);
            MusicJoinTestInput.field(gate, "refusal", "the track moved");
            SoundResume resume = new SoundResume(MusicJoinTestInput.FORMAT, clock,
                    new PlaybackDelay(), gate, ReceiverLog.NONE, MusicJoinTestInput.DEVICES);
            MusicJoinTestInput.field(resume, "preparation", plan);
            MusicJoinTestInput.field(resume, "replayed", true);
            MusicJoinTestInput.field(resume, "heldPieces", 1);
            @SuppressWarnings("unchecked")
            ArrayDeque<SoundPiece> ready = (ArrayDeque<SoundPiece>) MusicJoinTestInput.field(resume, "ready");
            for (SoundPiece piece : input.pieces(352)) ready.add(piece.prepared(plan, piece.position));
            AudioPlayback playback = new AudioPlayback(MusicJoinTestInput.FORMAT, clock,
                    new PlaybackDelay(), new PlaybackStats(false), ReceiverLog.NONE,
                    new PcmDecoder(), new SimulatedOutput(time), () -> time.now, () -> false);
            playback.reserveHeldDiagnostic(List.of());
            playback.prepareJoin(plan);
            assertFalse(resume.watch(playback, false));
            SoundPiece fresh = resume.next();
            assertNotNull(fresh);
            assertFalse(fresh.held);
            assertNull("remaining new music must release the old plan", fresh.preparation);
            assertArrayEquals(Arrays.copyOfRange(input.pcm, MusicJoinTestInput.JOIN * 2,
                    MusicJoinTestInput.JOIN * 2 + 704), fresh.samples);
            assertOriginal(plan, input);
            playback.closeDiagnostic();
        }
    }

    private static void assertOriginal(MusicJoinPreparation plan, MusicJoinTestInput input) {
        assertNull(plan.copy(input.pcm, (MusicJoinTestInput.JOIN - 352) * 2,
                704, MusicJoinTestInput.JOIN - 352, new short[704]));
        assertNull(plan.copy(input.pcm, MusicJoinTestInput.JOIN * 2,
                704, MusicJoinTestInput.JOIN, new short[704]));
        assertTrue(plan.summary(), plan.summary().contains("held music withdrawn"));
        assertFalse(plan.summary(), plan.summary().contains("applied"));
    }
}
