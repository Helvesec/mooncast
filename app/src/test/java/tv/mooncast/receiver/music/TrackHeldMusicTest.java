package tv.mooncast.receiver.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.playback.AudioPosition;

/**
 * The bar of a track whose music held at a pause plays again at the resume: the held music
 * is written at the places its sender's timeline gives it after the pause, so the bar goes on
 * from where the sound stopped as soon as it is heard, whether "playing" and the place came
 * before the sound or after it.
 */
public final class TrackHeldMusicTest {
    private static final long MS = 1_000_000L;
    private static final int RATE = 44_100;
    /** The sample due at the start; the track is 60 s in there. */
    private static final long R0 = 1_000_000;
    /** How long a sample takes from the output to be heard. */
    private static final double LATENCY = 0.08;

    private AudioPosition.Snapshot heard;
    private final TrackClock clock = new TrackClock(() -> heard);
    private Object generation = new Object();

    private static long sample(double seconds) { return R0 + Math.round(seconds * RATE); }

    private static long ns(double seconds) { return Math.round(seconds * 1e9); }

    /** The place the sender tells at {@code seconds}: the sample due 0.2 s before. */
    private static TrackProgress told(double seconds, double track) {
        return new TrackProgress(Math.round((track - 0.2) * 1000), 300_000, ns(seconds),
                sample(seconds - 0.2) & 0xffffffffL, RATE);
    }

    private void hear(long position, double at) {
        heard = new AudioPosition.Snapshot(position, RATE, ns(at), generation);
        clock.tick(ns(at), true);
    }

    /**
     * Plays to 5 s and pauses until {@code resumed}. "playing" and the place come
     * {@code saidAfter} seconds after the resume.
     */
    private void pauseAndResume(double resumed, double saidAfter) {
        clock.told(told(0, 60), 0);
        for (double t = 0.1; t <= 5.0001; t += 0.1) hear(sample(t - LATENCY), t);
        clock.state(TrackPlaybackState.PAUSED, ns(5), true);
        double cut = 5 - LATENCY;
        assertEquals(60_000 + Math.round(cut * 1000), clock.positionMs(), 1);
        // The output is emptied: what it plays next is of another generation.
        generation = new Object();
        // The first held sample is heard as soon as the output takes it, when the sender's
        // timeline has it due: each sample of the music is now that much later.
        double first = resumed + 0.25;
        double shift = first - cut;
        for (double t = resumed; t <= resumed + 3; t += 0.01) {
            if (Math.abs(t - (resumed + saidAfter)) < 0.005) {
                clock.state(TrackPlaybackState.PLAYING, ns(t), true);
                clock.told(told(t, 60 + t - shift), ns(t));
            }
            if (t >= first) hear(sample(t), t);
            else clock.tick(ns(t), true);
            if (t >= first + 0.02 && t >= resumed + saidAfter + 0.02) {
                long expected = 60_000 + Math.round((cut + t - first) * 1000);
                assertEquals("at " + t, expected, clock.positionMs(), 25);
            }
        }
    }

    @Test public void theBarGoesOnFromWhereTheSoundStoppedAsSoonAsItIsHeard() {
        pauseAndResume(8, 0.03);
    }

    @Test public void theBarWaitsForPlayingWhenTheMusicCameBeforeIt() {
        pauseAndResume(8, 0.55);
        assertTrue(clock.positionMs() > 65_000);
    }
}
