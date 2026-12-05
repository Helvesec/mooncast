package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public class JoinRampTest {
    /** What a write would put in the output: the bent samples, then the rest as they are. */
    private static short[] written(JoinRamp ramp, short[] samples) {
        int bent = ramp.bend(samples, 0, samples.length);
        short[] out = samples.clone();
        System.arraycopy(ramp.bent(), 0, out, 0, bent);
        return out;
    }

    private static short[] filled(int count, int value) {
        short[] samples = new short[count];
        Arrays.fill(samples, (short) value);
        return samples;
    }

    @Test public void soundThatGoesOnIsWrittenAsItIs() {
        JoinRamp ramp = new JoinRamp(2, 4);
        short[] sound = {1000, -1000, 2000, -2000, 3000, -3000};
        assertArrayEquals(sound, written(ramp, sound));
        assertArrayEquals(sound, written(ramp, sound));
    }

    @Test public void aJoinIsBentFromTheLastValueWrittenByChannel() {
        JoinRamp ramp = new JoinRamp(2, 4);
        written(ramp, new short[] {8000, -8000});
        ramp.join();
        // Four frames from (8000, -8000) to 0, a quarter of the way at each; then as it is.
        assertArrayEquals(new short[] {6000, -6000, 4000, -4000, 2000, -2000, 0, 0, 0, 0},
                written(ramp, new short[10]));
    }

    @Test public void aBendGoesOnOverWritesShorterThanIt() {
        JoinRamp ramp = new JoinRamp(1, 4);
        written(ramp, new short[] {4000});
        ramp.join();
        assertArrayEquals(new short[] {3000, 2000}, written(ramp, new short[2]));
        assertArrayEquals(new short[] {1000, 0, 0}, written(ramp, new short[3]));
    }

    @Test public void aJoinDuringABendStartsFromWhatWasWritten() {
        JoinRamp ramp = new JoinRamp(1, 4);
        written(ramp, new short[] {4000});
        ramp.join();
        written(ramp, new short[2]);
        ramp.join();
        // From 2000, the last value written, to 6000.
        assertArrayEquals(new short[] {3000, 4000, 5000, 6000, 6000},
                written(ramp, filled(5, 6000)));
    }

    @Test public void afterSilenceOfTheOutputItsOwnTheBendStartsFromZero() {
        JoinRamp ramp = new JoinRamp(1, 4);
        written(ramp, new short[] {8000});
        ramp.fromSilence();
        assertArrayEquals(new short[] {2000, 4000, 6000, 8000}, written(ramp, filled(4, 8000)));
    }

    @Test public void asManySamplesAreWrittenAndTheSoundIsNotTouchedBeyondTheBend() {
        JoinRamp ramp = new JoinRamp(1, 240);
        short[] tone = new short[4800];
        for (int i = 0; i < tone.length; i++) {
            tone[i] = (short) Math.round(8000 * Math.sin(2 * Math.PI * 440 * i / 48000.0));
        }
        written(ramp, new short[] {-8000});
        ramp.join();
        short[] out = written(ramp, tone);
        assertEquals(tone.length, out.length);
        assertArrayEquals(Arrays.copyOfRange(tone, 240, tone.length),
                Arrays.copyOfRange(out, 240, out.length));
        // The wave moves at most 461 between two samples at this rate; the join, from
        // -8000 to the tone, no more than that and what the bend adds.
        int largest = Math.abs(out[0] + 8000);
        for (int i = 1; i < out.length; i++) {
            largest = Math.max(largest, Math.abs(out[i] - out[i - 1]));
        }
        assertTrue(largest + " at most", largest <= 600);
    }

    @Test public void noBendIsMadeWhenItLastsNoFrame() {
        JoinRamp ramp = new JoinRamp(1, 0);
        written(ramp, new short[] {8000});
        ramp.join();
        assertArrayEquals(new short[] {0, 0}, written(ramp, new short[2]));
    }

    @Test public void theBendLastsFiveMilliseconds() {
        assertEquals(240, JoinRamp.framesAt(48000));
        assertEquals(220, JoinRamp.framesAt(44100));
    }
}
