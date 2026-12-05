package tv.mooncast.receiver.music;

import java.util.function.LongSupplier;
import tv.mooncast.receiver.airplay.TrackInfo;

/** A missing cover is undecided for three seconds; it never delays the track's words. */
final class ArtworkArrival {
    static final long WAIT_MS = 3_000;
    private final SaidTrack.Later later;
    private final LongSupplier now;
    private final Runnable changed;
    private String title = "", artist = "";
    private boolean unknown = true;
    private long deadline = Long.MIN_VALUE;
    private int revision;
    private boolean scheduled;
    private boolean missing;

    ArtworkArrival(SaidTrack.Later later, LongSupplier now, Runnable changed) {
        this.later = later;
        this.now = now;
        this.changed = changed;
    }

    void opened() { begin(now.getAsLong()); }

    void track(TrackInfo track, long arrivedNs, boolean hasCover) {
        boolean unidentified = track.title.isEmpty() && track.artist.isEmpty();
        boolean different = unknown != unidentified || conflicts(title, track.title)
                || conflicts(artist, track.artist);
        if (different) {
            missing = false;
            title = track.title;
            artist = track.artist;
            begin(arrivedNs);
        } else {
            if (!track.title.isEmpty()) title = track.title;
            if (!track.artist.isEmpty()) artist = track.artist;
        }
        unknown = unidentified;
        if (!missing) received(hasCover);
    }

    void received(boolean hasCover) {
        if (!hasCover) return;
        missing = false;
        if (deadline != Long.MIN_VALUE) cancel();
    }

    /** image/none also leaves an unchanged track undecided, once per missing-image interval. */
    void missing() {
        if (!missing && deadline == Long.MIN_VALUE) begin(now.getAsLong());
        missing = true;
    }

    /** Arm only while observed; the deadline belongs to the sender's update, never to the view. */
    boolean waiting() {
        if (deadline == Long.MIN_VALUE) return false;
        long remaining = deadline - now.getAsLong();
        if (remaining <= 0) return false;
        if (!scheduled) {
            scheduled = true;
            int current = revision;
            later.after(() -> {
                if (current != revision) return;
                scheduled = false;
                changed.run();
            }, (remaining + 999_999) / 1_000_000);
        }
        return true;
    }

    void forget() {
        cancel();
        title = artist = "";
        unknown = true;
        missing = false;
    }

    private void begin(long arrivedNs) {
        revision++;
        scheduled = false;
        deadline = arrivedNs + WAIT_MS * 1_000_000L;
    }

    private void cancel() {
        revision++;
        scheduled = false;
        deadline = Long.MIN_VALUE;
    }

    private static boolean conflicts(String before, String after) {
        return !before.isEmpty() && !after.isEmpty() && !before.equals(after);
    }
}
