package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;

import java.util.List;
import org.junit.Test;

public class HeldOverlapTest {
    private static final int RATE = 44_100;

    @Test public void aSharedPrefixDoesNotProveTheRestOfTheMusicIsRepeated() {
        short[] held = music(0, RATE);
        short[] prefix = music(0, RATE / 25);
        HeldOverlap.Match pending = HeldOverlap.compare(pieces(held), pieces(prefix), RATE, 2);
        assertEquals(RATE, pending.frames());
        org.junit.Assert.assertFalse(pending.complete());
        short[] different = music(0, RATE / 10);
        for (int i = prefix.length; i < different.length; i++) different[i] = -12_000;
        assertEquals(new HeldOverlap.Match(0, true),
                HeldOverlap.compare(pieces(held), pieces(different), RATE, 2));
    }

    @Test public void onlyTheEntireVerifiedOverlapMayBeRemoved() {
        short[] held = music(0, RATE);
        int overlap = RATE * 60 / 1000;
        assertEquals(new HeldOverlap.Match(overlap, false), HeldOverlap.compare(pieces(held),
                pieces(music(RATE - overlap, RATE / 25)), RATE, 2));
        assertEquals(new HeldOverlap.Match(overlap, true), HeldOverlap.compare(pieces(held),
                pieces(music(RATE - overlap, RATE / 10)), RATE, 2));
    }

    @Test public void aPeriodicSoundUsesTheShortestProvenOverlap() {
        short[] held = new short[RATE * 2];
        java.util.Arrays.fill(held, (short) 100);
        assertEquals(new HeldOverlap.Match(RATE / 100, true),
                HeldOverlap.compare(pieces(held), pieces(held), RATE, 2));
    }

    private static List<SoundPiece> pieces(short[] samples) {
        return List.of(new SoundPiece(0, samples.length / 2, samples, 0, 0));
    }

    private static short[] music(int from, int count) {
        short[] samples = new short[count * 2];
        for (int i = 0; i < count; i++) {
            samples[2 * i] = SimulatedOutput.left(from + i);
            samples[2 * i + 1] = SimulatedOutput.right(from + i);
        }
        return samples;
    }
}
