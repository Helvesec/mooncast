package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.SenderClock;

public class MusicJoinPhoneDiagnosticTest {
    @Test public void aPhonePauseWithFiftyDatedPacketsDoesNotClaimAnUnavailableAdvance()
            throws Exception {
        MusicJoinTestInput input = new MusicJoinTestInput();
        SenderClock clock = new SenderClock();
        clock.onExchange(0, 0, 0, 0);
        List<SoundPiece> dated = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            dated.add(new SoundPiece(i * 352, 352, new short[704],
                    1_750_000_000L + i * 8_000_000L, i * 8_000_000L));
        }
        OrderedPauseTail tail = new OrderedPauseTail(MusicJoinTestInput.RATE);
        tail.capture(Long.MIN_VALUE, clock, dated);
        assertFalse(tail.accepted());
        MusicJoinPreparation plan = new MusicJoinPreparation(MusicJoinTestInput.FORMAT,
                MusicJoinTestInput.DEVICES);
        plan.begin(input.pieces(MusicJoinTestInput.RATE * 400 / 1000), -1,
                tail.accepted(), false, tail.unavailable());
        MusicJoinDecisionLogTest.Fixture output = new MusicJoinDecisionLogTest.Fixture();
        output.playback.prepareJoin(plan);
        output.play(input.pcm, 0, input.pcm.length / 2, MusicJoinTestInput.RATE);
        output.time.pass(300_000_000L);
        output.playback.idle();
        MusicJoinLog.awaitAllForTest(output);
        assertEquals(1, output.lines.size());
        String line = output.lines.get(0);
        assertTrue(line, line.contains("no accepted television PAUSE"));
        assertFalse(line, line.contains("advance unavailable"));
        assertNull(tail.unavailable());
    }
}
