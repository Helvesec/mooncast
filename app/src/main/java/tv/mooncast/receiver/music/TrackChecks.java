package tv.mooncast.receiver.music;

import java.util.function.LongSupplier;

/** One effective delayed check; replaced or ended arrivals leave only harmless callbacks. */
final class TrackChecks {
    private final SaidTrack.Later later;
    private final LongSupplier now;
    private final Runnable check;
    private long deadline = Long.MAX_VALUE;
    private int turn;

    TrackChecks(SaidTrack.Later later, LongSupplier now, Runnable check) {
        this.later = later;
        this.now = now;
        this.check = check;
    }

    void at(long next) {
        if (next == deadline) return;
        deadline = next;
        int current = ++turn;
        if (next == Long.MAX_VALUE) return;
        long delay = Math.max(0, next - now.getAsLong());
        later.after(() -> {
            if (current != turn) return;
            deadline = Long.MAX_VALUE;
            check.run();
        }, (delay + 999_999) / 1_000_000);
    }

    void cancel() { at(Long.MAX_VALUE); }
}
