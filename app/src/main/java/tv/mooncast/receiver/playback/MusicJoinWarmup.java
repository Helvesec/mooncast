package tv.mooncast.receiver.playback;

/** Exercises the complete fit once on its worker before accepting real preparations. */
final class MusicJoinWarmup {
    private MusicJoinWarmup() {}

    static void run() {
        int rate = 44100, join = rate * 4 / 5;
        short[] held = new short[join], fresh = new short[rate * 2 / 5];
        for (int f = 0; f < held.length + fresh.length; f++) {
            double ms = (f - join) * 1000.0 / rate;
            double fade = Math.min(1, ms < 0 ? -ms / 270 : ms / 200);
            short sample = (short) Math.round(4000 * Math.sin(2 * Math.PI * 220 * f / rate) * fade);
            if (f < join) held[f] = sample; else fresh[f - join] = sample;
        }
        MusicJoinGain.estimate(held, held.length, fresh, fresh.length, 1, rate, rate * 280 / 1000, true);
    }
}
