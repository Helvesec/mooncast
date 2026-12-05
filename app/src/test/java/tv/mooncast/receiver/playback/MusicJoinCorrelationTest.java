package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.junit.Test;
import tv.mooncast.receiver.airplay.ReceiverLog;

public class MusicJoinCorrelationTest {
    private static final int RATE = 44100;
    private static final int PROBE = RATE * 40 / 1000;

    @Test public void findsAnArbitraryPcmLagWithGainOffsetAndOppositeStereoChannels() {
        for (int polarity : new int[] {1, -1}) {
            short[] held = noise(RATE, 42);
            int lag = 5437; // Not on a millisecond grid or a sparse-probe sampling grid.
            short[] head = Arrays.copyOfRange(held, (RATE - lag) * 2,
                    (RATE - lag + PROBE) * 2);
            for (int i = 0; i < head.length; i++) {
                head[i] = (short) (polarity * 2 * head[i] + (i % 2 == 0 ? 700 : -500));
            }
            short[] originalHeld = held.clone();
            short[] originalHead = head.clone();
            MusicJoinCorrelation correlation = new MusicJoinCorrelation(RATE, 2);
            // The held ring wraps and every caller supplies a nonzero PCM offset.
            for (int at = 0; at < held.length; at += 74) {
                correlation.held(held, at, Math.min(74, held.length - at));
            }
            correlation.joined();
            for (int at = 0; at < head.length; at += 58) {
                correlation.after(head, at, Math.min(58, head.length - at));
            }
            String result = correlation.summary();
            assertTrue(result, result.contains("best lag -5437 frames"));
            assertTrue(result, result.contains("score " + (polarity == 1 ? "1.0000" : "-1.0000")));
            assertArrayEquals(originalHeld, held);
            assertArrayEquals(originalHead, head);
        }
    }

    @Test public void silentOrConstantPcmDoesNotInventContinuity() {
        for (short value : new short[] {0, 2000}) {
            MusicJoinCorrelation correlation = new MusicJoinCorrelation(RATE, 2);
            short[] pcm = new short[RATE * 2];
            Arrays.fill(pcm, value);
            correlation.held(pcm, 0, pcm.length);
            correlation.joined();
            correlation.after(pcm, 0, pcm.length);
            assertEquals("PCM correlation unavailable (no varying PCM)", correlation.summary());
        }
    }

    @Test public void doesNotPublishAPartialProbeOrBorrowFromTheNextJoin() {
        short[] pcm = noise(RATE, 45);
        MusicJoinCorrelation correlation = new MusicJoinCorrelation(RATE, 2);
        correlation.held(pcm, 0, pcm.length);
        correlation.joined();
        correlation.after(pcm, 0, (PROBE - 1) * 2);
        assertTrue(correlation.summary(), correlation.summary().contains("requires 40 ms"));
        MusicJoinCorrelation shortTail = new MusicJoinCorrelation(RATE, 2);
        shortTail.held(pcm, 0, (PROBE - 1) * 2);
        shortTail.joined();
        shortTail.after(pcm, 0, pcm.length);
        assertTrue(shortTail.summary(), shortTail.summary().contains("requires 40 ms"));
    }

    @Test public void anInnerJoinKeepsItsOwnTailAfterTheOuterTailChanges() {
        short[] pcm = noise(RATE, 46);
        MusicJoinCorrelation outer = new MusicJoinCorrelation(RATE, 2);
        outer.held(pcm, 0, pcm.length);
        MusicJoinCorrelation inner = outer.snapshot();
        outer.held(noise(RATE, 47), 0, pcm.length);
        inner.after(pcm, (RATE - 5000) * 2, PROBE * 2);
        String result = inner.summary();
        assertTrue(result, result.contains("best lag -5000 frames"));
        assertTrue(result, result.contains("score 1.0000"));
    }

    @Test public void nestedAndPartialWrittenJoinsReportDistinctPcmEvidence() {
        List<String> lines = new ArrayList<>();
        ReceiverLog receiverLog = new ReceiverLog() {
            @Override public void info(String line) { lines.add(line); }
            @Override public void warn(String line, Throwable cause) { fail(line); }
        };
        MusicJoinLog log = new MusicJoinLog(receiverLog, 2, RATE, () -> 0);
        short[] held = noise(RATE, 51);
        short[] middle = noise(RATE / 5, 52);
        short[] after = noise(RATE * 2 / 5, 53);
        System.arraycopy(held, (RATE - 7000) * 2, middle, 0, PROBE * 2);
        System.arraycopy(middle, middle.length - 6000, after, 0, PROBE * 2);
        written(log, held, true, false, 0);
        written(log, middle, true, true, 1_000_000_000L);
        written(log, after, false, true, 1_200_000_000L);
        log.poll(1_700_000_000L);
        log.awaitIdleForTest();
        assertEquals(lines.toString(), 2, lines.size());
        assertTrue(lines.get(0), lines.get(0).contains("best lag -7000 frames"));
        assertTrue(lines.get(1), lines.get(1).contains("best lag -3000 frames"));
        for (String line : lines) {
            assertTrue(line, line.contains("score 1.0000"));
            assertTrue(line, line.contains("silence written 0.000 ms"));
            assertTrue(line, line.endsWith("complete"));
        }
    }

    private static void written(MusicJoinLog log, short[] pcm, boolean held,
            boolean join, long atNs) {
        for (int at = 0; at < pcm.length; at += 74) {
            log.written(pcm, at, Math.min(74, pcm.length - at), held, false,
                    atNs + at / 2 * 1_000_000_000L / RATE, join && at == 0);
        }
    }

    private static short[] noise(int frames, int seed) {
        Random random = new Random(seed);
        short[] pcm = new short[frames * 2];
        for (int i = 0; i < frames; i++) {
            pcm[2 * i] = (short) (random.nextInt(8001) - 4000);
            pcm[2 * i + 1] = (short) -pcm[2 * i];
        }
        return pcm;
    }
}
