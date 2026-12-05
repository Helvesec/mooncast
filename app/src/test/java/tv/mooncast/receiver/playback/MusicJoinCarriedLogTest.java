package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class MusicJoinCarriedLogTest {
    @Test public void carriedPlansOnlyDescribeTheirInnerJoinWhenTheOuterResumeIsAbandoned()
            throws Exception {
        for (boolean close : new boolean[] {false, true}) {
            MusicJoinTestInput input = new MusicJoinTestInput();
            int rate = MusicJoinTestInput.RATE, frame = MusicJoinTestInput.FRAME;
            MusicJoinPreparation first = input.complete();
            short[] scratch = new short[frame * 2];
            assertNotNull(first.copy(input.pcm, (rate - frame) * 2, scratch.length, rate - frame, scratch));
            first.written(rate - frame, frame);
            MusicJoinPreparation second = new MusicJoinPreparation(MusicJoinTestInput.FORMAT,
                    MusicJoinTestInput.DEVICES, List.of(
                            new SoundPiece(0, rate, Arrays.copyOf(input.pcm, rate * 2), 0, 0).heldAt(0, 0),
                            new SoundPiece(rate, rate * 400 / 1000,
                                    Arrays.copyOfRange(input.pcm, rate * 2, rate * 14 / 10 * 2), 0, 0)),
                    rate * 260 / 1000, true);
            second.awaitForTest();
            MusicJoinDecisionLogTest.Fixture output = new MusicJoinDecisionLogTest.Fixture();
            output.playback.prepareJoin(second);
            int from = rate * 750 / 1000, end = rate * 1150 / 1000;
            long due = output.time.now + 100_000_000L;
            for (int at = from; at < end;) {
                int count = Math.min(frame, end - at);
                if (at < rate) count = Math.min(count, rate - at);
                int position = at - from;
                SoundPiece piece = new SoundPiece(position, count,
                        Arrays.copyOfRange(input.pcm, at * 2, (at + count) * 2),
                        due + position * 1_000_000_000L / rate, output.time.now)
                        .prepared(first, at).heldAt(position, due + position * 1_000_000_000L / rate);
                if (at == rate) piece = piece.atResumeJoin();
                output.playback.play(piece);
                at += count;
            }
            if (close) output.playback.closeDiagnostic();
            else output.playback.discard();
            MusicJoinLog.awaitAllForTest(output);
            assertEquals(output.lines.toString(), 2, output.lines.size());
            String outer = output.lines.stream().filter(line -> line.endsWith(close
                    ? "closed before join" : "discarded before join")).findFirst().orElseThrow();
            String inner = output.lines.stream().filter(line -> line.endsWith(close
                    ? "closed before +400 ms" : "discarded before +400 ms")).findFirst().orElseThrow();
            assertTrue(outer, outer.contains("held tail not reached"));
            assertFalse(outer, outer.contains("gain correction applied"));
            assertFalse(outer, outer.contains("tail P + A"));
            assertTrue(inner, inner.contains("gain correction applied"));
            second.cancel();
        }
    }
}
