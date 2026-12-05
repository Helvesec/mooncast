package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import tv.mooncast.receiver.airplay.AudioFormat;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderClock;

/** A short held attack survives the latency of an output emptied at the pause. */
@RunWith(Parameterized.class)
public class HeldStartLatenessTest {
    private static final long MS = SimulatedOutput.MS;
    private static final int RATE = SimulatedOutput.RATE;
    private static final int FRAME = 352;

    @Parameterized.Parameters(name = "held starts in {0} ms, fixed speed={1}")
    public static Object[][] cases() {
        return new Object[][] {{45, false}, {52, false}, {75, false}, {45, true}};
    }

    private final int startsInMs;
    private final boolean fixed;

    public HeldStartLatenessTest(int startsInMs, boolean fixed) {
        this.startsInMs = startsInMs;
        this.fixed = fixed;
    }

    @Test public void anUnheardAttackIsKeptAndTheSmallDelayIsCaughtUpBySpeed() throws Exception {
        SimulatedOutput.Clock time = new SimulatedOutput.Clock();
        SimulatedOutput output = new SimulatedOutput(time);
        output.latencyNs = 83_600_000L;
        output.refusesSpeed = fixed;
        SenderClock clock = new SenderClock();
        clock.onExchange(time.now, time.now, time.now, time.now);
        PlaybackStats stats = new PlaybackStats(false);
        AudioPlayback playback = new AudioPlayback(
                new AudioFormat(AudioFormat.Codec.PCM, RATE, 2, FRAME), clock,
                new PlaybackDelay(), stats, ReceiverLog.NONE, new PcmDecoder(), output,
                () -> time.now, () -> false);
        for (int i = 0; i < 20; i++) {
            playback.idle();
            time.now += 10 * MS;
            output.advance();
        }
        playback.discard();
        long first = time.now + startsInMs * MS;
        int all = RATE * 6 / FRAME;
        int held = RATE * (1769 - startsInMs) / 1000 / FRAME;
        for (int i = 0; i < all; i++) {
            long place = (long) i * FRAME;
            long due = first + place * 1_000_000_000L / RATE;
            if (i < held) {
                short[] samples = new short[FRAME * 2];
                for (int j = 0; j < FRAME; j++) {
                    samples[2 * j] = SimulatedOutput.left(place + j);
                    samples[2 * j + 1] = SimulatedOutput.right(place + j);
                }
                playback.play(new SoundPiece(place, FRAME, samples, due, Long.MIN_VALUE)
                        .heldAt(place, due));
            } else {
                playback.play(SimulatedOutput.music(place, FRAME), place, due,
                        due - 1750 * MS, true);
            }
        }
        time.now += 500 * MS;
        output.advance();
        assertEquals("no sample of the attack is lost", (long) all * FRAME, output.heard.size());
        int ramp = JoinRamp.framesAt(RATE);
        assertEquals("the source starts at its first frame", ramp, output.heard.get(ramp).place());
        long firstError = output.heard.get(0).atNs - first;
        assertEquals("the only initial delay is the output's latency", 83_600_000L
                - startsInMs * MS, firstError, 100_000L);
        for (int i = ramp + 1; i < output.heard.size(); i++) {
            assertEquals(output.heard.get(i - 1).place() + 1, output.heard.get(i).place());
            assertTrue("no gap while catching up", output.heard.get(i).atNs
                    - output.heard.get(i - 1).atNs < 40_000L);
        }
        SimulatedOutput.Heard last = output.heard.get(output.heard.size() - 1);
        long lastError = last.atNs - (first + last.place() * 1_000_000_000L / RATE);
        if (fixed) {
            assertEquals(1, output.refusedSpeeds);
            assertEquals("a fixed output keeps the usual 60 ms tolerance", firstError,
                    lastError, 100_000L);
        } else {
            assertTrue("speed makes up the delay: " + lastError, lastError < firstError - 5 * MS);
        }
        for (String field : new String[] {"cut_ms", "added_ms", "realigned"}) {
            assertTrue(stats.report(0), stats.report(0).contains(" " + field + "=0 "));
        }
    }

    @Test public void theExceptionStopsAtOneHundredMsAndRequiresHeldMusicAlone() {
        AudioSteering kept = new AudioSteering(RATE);
        kept.onMeasure(100 * MS, 0, false, 400 * MS, true);
        assertEquals(0, kept.skip(0, RATE));
        assertEquals(AudioSyncPolicy.FAST_SPEED, kept.speed(), 0);
        assertTrue("beyond 60 ms a fixed output must be placed", kept.speedUnavailable());
        kept.onMeasure(100 * MS, MS, false, 60 * MS, false);
        assertTrue(kept.placedAgain());
        assertEquals(RATE / 10, kept.skip(0, RATE));
        AudioSteering beyond = new AudioSteering(RATE);
        beyond.onMeasure(101 * MS, 0, false, 400 * MS, true);
        assertEquals(Math.round(RATE * .101), beyond.skip(0, RATE));
        for (boolean withPictures : new boolean[] {false, true}) {
            AudioSteering ordinary = new AudioSteering(RATE);
            ordinary.onMeasure(39 * MS, 0, false, withPictures ? 60 * MS : 400 * MS,
                    withPictures);
            assertEquals(Math.round(RATE * .039), ordinary.skip(0, RATE));
            assertFalse(ordinary.speedUnavailable());
        }
    }
}
