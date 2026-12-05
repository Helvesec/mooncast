package tv.mooncast.receiver.harness;

import java.util.concurrent.locks.LockSupport;

/**
 * Carries the instants of a recording over to the replay. The recording dates everything on
 * the receiver's own timeline: when a picture or a frame arrived, and from there, through
 * {@link ReplayStamps}, when it was due. The replayer sends each at the same distance from
 * the start, and stamps it with what its own clock reads that far from the instant of
 * sending. The receiver that listens finds the gaps and the advance of the recording.
 *
 * <p>The replayer has one steady clock, the one its receiver measures: every stamp is an
 * instant of that clock, whatever the recorded sender's clock did meanwhile.
 */
final class ReplayTimeline {
    /** The last stretch of a wait is spun: no sleep ends closer than this to its instant. */
    private static final long SPIN_NS = 200_000L;
    /** The longest sleep, so that a replay that is stopped is seen to stop. */
    private static final long SLICE_NS = 50_000_000L;

    /**
     * The time the replay waits on. It is the machine's, {@link #MACHINE}; a test gives one
     * of its own to tell the waits the replayer asked for from those the machine added.
     */
    interface Time {
        /** The instant it is, counted like {@link System#nanoTime()}. */
        long nanoTime();

        /** Lets about {@code nanos} pass; it may return early or late. */
        void park(long nanos);

        /** One turn of a wait too short to sleep through. */
        void spin();

        Time MACHINE = new Time() {
            @Override public long nanoTime() { return System.nanoTime(); }
            @Override public void park(long nanos) { LockSupport.parkNanos(nanos); }
            @Override public void spin() { Thread.onSpinWait(); }
        };
    }

    private final FakeClock clock;
    private final double originMs;
    private final double speed;
    private final Time time;
    private volatile long startLocalNs;
    private volatile boolean stopped;

    /**
     * @param originMs the instant of the recording that the replay starts at
     * @param speed 2 replays twice as fast; the advance of each stamp stays what it was
     */
    ReplayTimeline(FakeClock clock, double originMs, double speed, Time time) {
        if (!(speed > 0)) throw new IllegalArgumentException("A replay speed is positive");
        this.clock = clock;
        this.originMs = originMs;
        this.speed = speed;
        this.time = time;
    }

    /**
     * The replay starts now: what the recording dates at its origin is sent at once. Called
     * again once the pictures that lead up to the window are sent, the window starts then.
     */
    void start() { startLocalNs = time.nanoTime(); }

    /** The instant it is on the time the replay waits on: what {@link #localNs} is compared with. */
    long nowNs() { return time.nanoTime(); }

    /** Ends every wait in progress or to come. */
    void stop() { stopped = true; }

    boolean stopped() { return stopped; }

    /** The instant, of the time the replay waits on, at which what the recording dates {@code recordedMs} is sent. */
    long localNs(double recordedMs) {
        return startLocalNs + Math.round((recordedMs - originMs) * 1_000_000.0 / speed);
    }

    /** The stamp, on the replayer's clock, of what arrived at {@code arrivalMs} and was due {@code leadMs} later. */
    long senderNs(double arrivalMs, double leadMs) {
        return clock.at(localNs(arrivalMs)) + Math.round(leadMs * 1_000_000.0);
    }

    /**
     * Waits for {@code localNs}; false when the replay was stopped first.
     *
     * <p>Each sleep covers half of what is left. A system that groups the wake-ups of idle
     * threads ends a sleep late by a share of its length, ten milliseconds on a sleep of
     * thirty on a Mac, and a picture that leaves that late is not the recording any more;
     * on half the way, even a sleep that lasts twice as long as asked is not late.
     */
    boolean awaitUntil(long localNs) {
        long waitNs;
        while ((waitNs = localNs - time.nanoTime()) > 0) {
            if (stopped) return false;
            if (waitNs > SPIN_NS) {
                time.park(Math.min(waitNs / 2, SLICE_NS));
            } else {
                time.spin();
            }
        }
        return !stopped;
    }
}
