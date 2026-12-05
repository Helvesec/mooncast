package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.AudioFormat;

public class MusicJoinRefusalLogTest {
    private static final int RATE = 44100, FRAME = 352;
    private static final AudioFormat FORMAT =
            new AudioFormat(AudioFormat.Codec.PCM, RATE, 2, FRAME);

    @Test public void aShallowHeldFallReportsItsMeasuredReferencesAndDepths() throws Exception {
        double[] envelope = MusicJoinGainTest.analytical(180, 2);
        Arrays.fill(envelope, 0, 50, -20);
        short[] pcm = MusicJoinGainFixtures.pcm(envelope, 1, false);
        MusicJoinPreparation plan = prepare(pcm, false);
        plan.awaitForTest();
        String line = report(pcm, plan);
        assertTrue(line, line.contains("held fall below 12 dB"));
        assertTrue(line, line.contains("tail P + A 280.0 ms"));
        assertTrue(line, line.contains("prefix ready 400.0 ms"));
        assertTrue(line, line.contains("references held -20.0 dBFS"));
        assertTrue(line, line.contains("depths held 0.0 dB"));
        assertTrue(line, line.contains("estimate ready "));
    }

    @Test public void anIncompletePrefixReportsItsActualReadyDurationAtTheDeadline() throws Exception {
        short[] pcm = MusicJoinGainFixtures.pcm(MusicJoinGainTest.analytical(180, 2), 1, false);
        MusicJoinPreparation plan = prepare(pcm, true);
        Field ready = MusicJoinPreparation.class.getDeclaredField("preparedFrames");
        ready.setAccessible(true);
        long deadline = System.nanoTime() + 1_000_000_000L;
        while (ready.getInt(plan) < FRAME && System.nanoTime() < deadline) Thread.sleep(1);
        assertEquals(FRAME, ready.getInt(plan));
        String line = report(pcm, plan);
        assertTrue(line, line.contains("new prefix incomplete"));
        assertTrue(line, line.contains("tail P + A 280.0 ms"));
        assertTrue(line, line.contains("prefix ready 8.0 ms"));
        assertTrue(line, line.contains("estimate not ready; at least +"));
    }

    @Test public void aMeasuredNegativeTailIsDistinctFromAnUnavailableAdvance() throws Exception {
        short[] pcm = MusicJoinGainFixtures.pcm(MusicJoinGainTest.analytical(180, 2), 1, false);
        for (String cause : new String[] {null, "clock unknown", "advance outside bounds", "no packet"}) {
            MusicJoinPreparation plan = new MusicJoinPreparation(FORMAT, new AudioPlayer.Devices() {
                @Override public AudioDecoder decoder(AudioFormat format) { return new PcmDecoder(); }
            });
            List<SoundPiece> pieces = List.of(
                    new SoundPiece(0, RATE, Arrays.copyOf(pcm, RATE * 2), 0, 0).heldAt(0, 0),
                    new SoundPiece(RATE, pcm.length / 2 - RATE,
                            Arrays.copyOfRange(pcm, RATE * 2, pcm.length), 0, 0));
            plan.begin(pieces, cause == null ? -RATE / 10 : -1, true, false, cause);
            String line = report(pcm, plan);
            if (cause == null) {
                assertTrue(line, line.contains("ordered tail outside 150..400 ms"));
                assertTrue(line, line.contains("tail P + A -100.0 ms"));
                assertFalse(line, line.contains("advance unavailable"));
            } else {
                assertTrue(line, line.contains("advance unavailable: " + cause));
                assertTrue(line, line.contains("tail P + A unavailable"));
                assertFalse(line, line.contains("ordered tail outside"));
            }
        }
    }

    @Test public void aWithdrawnPlanKeepsAlreadyMeasuredValuesWithoutClaimingApplication() throws Exception {
        short[] pcm = MusicJoinGainFixtures.pcm(MusicJoinGainTest.analytical(180, 2), 1, false);
        MusicJoinPreparation plan = prepare(pcm, false);
        plan.awaitForTest();
        plan.withdraw();
        String line = report(pcm, plan);
        assertTrue(line, line.contains("held music withdrawn"));
        assertTrue(line, line.contains("references held -20.0 dBFS"));
        assertTrue(line, line.contains("depths held 28.3 dB"));
        assertFalse(line, line.contains("gain correction applied"));
    }

    private static MusicJoinPreparation prepare(short[] pcm, boolean partial) {
        int newFrames = partial ? FRAME : pcm.length / 2 - RATE;
        return new MusicJoinPreparation(FORMAT, new AudioPlayer.Devices() {
            @Override public AudioDecoder decoder(AudioFormat format) { return new PcmDecoder(); }
        }, List.of(new SoundPiece(0, RATE, Arrays.copyOf(pcm, RATE * 2), 0, 0).heldAt(0, 0),
                new SoundPiece(RATE, newFrames,
                        Arrays.copyOfRange(pcm, RATE * 2, (RATE + newFrames) * 2), 0, 0)),
                RATE * 280 / 1000, true);
    }

    private static String report(short[] pcm, MusicJoinPreparation plan) throws Exception {
        MusicJoinDecisionLogTest.Fixture f = new MusicJoinDecisionLogTest.Fixture();
        f.playback.prepareJoin(plan);
        f.play(pcm, 0, pcm.length / 2, RATE);
        f.time.pass(300_000_000L);
        f.playback.idle();
        MusicJoinLog.awaitAllForTest(f);
        assertEquals(1, f.lines.size());
        return f.lines.get(0);
    }
}
