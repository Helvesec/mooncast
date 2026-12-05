package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.AudioFormat;

public class MusicJoinAppliedLogTest {
    private static final int RATE = MusicJoinMeasuredFixtures.RATE;
    private static final int JOIN = MusicJoinMeasuredFixtures.JOIN;
    private static final AudioFormat FORMAT = new AudioFormat(AudioFormat.Codec.PCM, RATE, 2, 352);

    @Test public void appliedMeasuredJoinReportsTheCapturedFineEnvelopeAndTheOriginalNewLevels()
            throws Exception {
        short[] pcm = MusicJoinMeasuredFixtures.pcm(MusicJoinMeasuredFixtures.ORDERED[1], 1);
        MusicJoinGain.Result fit = MusicJoinMeasuredFixtures.estimate(pcm, 269);
        assertTrue(fit.reason, fit.applied);
        MusicJoinPreparation plan = new MusicJoinPreparation(FORMAT, new AudioPlayer.Devices() {
            @Override public AudioDecoder decoder(AudioFormat format) { return new PcmDecoder(); }
        }, List.of(new SoundPiece(0, JOIN, Arrays.copyOf(pcm, JOIN * 2), 0, 0).heldAt(0, 0),
                new SoundPiece(JOIN, pcm.length / 2 - JOIN,
                        Arrays.copyOfRange(pcm, JOIN * 2, pcm.length), 0, 0)),
                RATE * 269 / 1000, true);
        plan.awaitForTest();
        MusicJoinDecisionLogTest.Fixture output = new MusicJoinDecisionLogTest.Fixture();
        output.playback.prepareJoin(plan);
        output.play(pcm, 0, pcm.length / 2, JOIN);
        output.time.pass(300_000_000L);
        output.playback.idle();
        MusicJoinLog.awaitAllForTest(output);
        assertEquals(1, output.lines.size());
        String line = output.lines.get(0);
        short[] corrected = MusicJoinMeasuredFixtures.corrected(fit, pcm);
        double reference = MusicJoinMeasuredFixtures.reference(corrected, 269);
        assertTrue(line, line.contains("gain correction applied"));
        assertTrue(line, line.contains("references held -23.3 dBFS new -25.9 dBFS"));
        assertTrue(line, line.contains("new plateau start 140.000 ms"));
        assertEquals(reference, number(line, "captured heldRef "), .00051);
        assertEquals(MusicJoinMeasuredFixtures.bounds(corrected, 20)[0] - reference,
                number(line, "minimum 20 ms "), .00051);
        assertEquals(MusicJoinMeasuredFixtures.bounds(corrected, 2)[0] - reference,
                number(line, "minimum 2 ms "), .00051);
        assertEquals(MusicJoinMeasuredFixtures.notch(corrected, reference),
                number(line, "notch 2 ms "), .00051);
        int oneMs = RATE / 1000;
        assertEquals(MusicJoinMeasuredFixtures.level(corrected, JOIN, oneMs)
                        - MusicJoinMeasuredFixtures.level(corrected, JOIN - oneMs, oneMs),
                number(line, "join edge 1 ms "), .00051);
        String levels = line.substring(line.indexOf("original new 20 ms [") + 20).split("\\]")[0];
        String[] values = levels.trim().split(" ");
        assertEquals(20, values.length);
        for (int i = 0; i < values.length; i++) {
            assertEquals(MusicJoinMeasuredFixtures.level(pcm,
                            JOIN + i * MusicJoinMeasuredFixtures.BIN, MusicJoinMeasuredFixtures.BIN),
                    Double.parseDouble(values[i]), .00051);
        }
        assertTrue(line, line.contains("blocks 5 ms +/-40 ms ["));
        assertTrue(line, line.contains("silence written 0.000 ms"));
        assertTrue(line, line.contains("underruns 0"));
        System.out.println("P2 J4 " + line);
    }

    private static double number(String line, String label) {
        int at = line.indexOf(label);
        assertTrue("Missing " + label + ": " + line, at >= 0);
        String value = line.substring(at + label.length()).split(" ")[0];
        return Double.parseDouble(value);
    }
}
