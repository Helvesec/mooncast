package tv.mooncast.receiver.playback;

import java.lang.ref.WeakReference;
import java.util.Locale;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import tv.mooncast.receiver.airplay.ReceiverLog;

/** Single background consumer; the audio producer publishes preallocated observations. */
final class MusicJoinReport {
    private static final ConcurrentLinkedQueue<Registration> LOGS =
            new ConcurrentLinkedQueue<>();
    private static final AtomicBoolean PENDING = new AtomicBoolean();
    private static final Thread WORKER = start();

    private MusicJoinReport() {}

    private static Thread start() {
        Thread worker = new Thread(MusicJoinReport::run, "music-join-diagnostic");
        worker.setDaemon(true);
        worker.start();
        return worker;
    }

    static void register(Registration registration) { LOGS.add(registration); }
    static void wake() {
        PENDING.set(true);
        LockSupport.unpark(WORKER);
    }

    private static void run() {
        while (true) {
            if (!PENDING.getAndSet(false)) {
                LockSupport.park();
                continue;
            }
            for (Registration reference : LOGS) {
                MusicJoinLog.Observation pending = reference.pending.get();
                MusicJoinLog log = pending == null ? reference.get() : pending.owner;
                if (log == null) LOGS.remove(reference);
                else log.reportReady();
            }
            // A logger may itself park and consume the unpark permit. PENDING records
            // publications made during that callback and is checked before sleeping.
        }
    }

    /** Explicit test synchronization; never called by playback. */
    static void awaitIdleForTest(ReceiverLog owner) {
        for (Registration reference : LOGS) {
            MusicJoinLog log = reference.get();
            if (log != null && log.belongsTo(owner)) log.awaitIdleForTest();
        }
    }

    static final class Registration extends WeakReference<MusicJoinLog> {
        final AtomicReference<MusicJoinLog.Observation> pending = new AtomicReference<>();
        Registration(MusicJoinLog log) { super(log); }
    }

    static String format(MusicJoinLog.Observation observation, int channels, int rate) {
        int binFrames = Math.max(1, rate / 50);
        long silenceFrames = observation.silenceFrames;
        for (int i = 0; i < observation.beforeCount / channels; i++) {
            if (observation.beforeSilence[i]) silenceFrames++;
        }
        MusicJoinCorrelation correlation = new MusicJoinCorrelation(rate, channels);
        correlation.held(observation.before, 0, observation.beforeCount);
        if (observation.joined) correlation.joined();
        correlation.after(observation.after, 0, observation.afterCount);
        return "Music join: RMS dBFS by 20 ms, held ["
                + levels(observation.before, observation.beforeCount, 40, binFrames, channels, true)
                + "] | new ["
                + levels(observation.after, observation.afterCount, 20, binFrames, channels, false)
                + "]; silence written " + String.format(Locale.ROOT, "%.3f",
                        silenceFrames * 1000.0 / rate)
                + " ms; underruns " + observation.atJoin + " at estimated join (sampled +"
                + observation.joinSampleDelayNs / 1_000_000L + " ms), " + observation.afterJoin
                + " after 400 ms (sampled +" + observation.afterSampleDelayNs / 1_000_000L
                + " ms); " + observation.correction.summary()
                + MusicJoinMetrics.summary(observation, channels, rate) + "; " + correlation.summary()
                + "; " + observation.reason;
    }

    private static String levels(short[] pcm, int count, int bins, int binFrames,
            int channels, boolean alignEnd) {
        StringBuilder text = new StringBuilder();
        int binSamples = binFrames * channels;
        int absent = alignEnd ? bins * binSamples - count : 0;
        for (int bin = 0; bin < bins; bin++) {
            int start = Math.max(0, bin * binSamples - absent);
            int end = Math.min(count, (bin + 1) * binSamples - absent);
            if (bin > 0) text.append(' ');
            if (end <= start) {
                text.append("na");
                continue;
            }
            double energy = 0;
            for (int sample = start; sample < end; sample++) {
                energy += (double) pcm[sample] * pcm[sample];
            }
            if (energy == 0) text.append("-inf");
            else text.append(String.format(Locale.ROOT, "%.1f",
                    10 * Math.log10(energy / ((end - start) * 32768.0 * 32768.0))));
        }
        return text.toString();
    }
}
