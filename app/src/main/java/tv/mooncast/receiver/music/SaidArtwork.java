package tv.mooncast.receiver.music;

import java.util.function.LongSupplier;
import tv.mooncast.receiver.airplay.TrackInfo;

/** Associates cover changes with the adjacent track sheet, before either view reads them. */
final class SaidArtwork<A> {
    static final long SETTLE_MS = 300;
    /** How long a new cover that comes late in a title stays the next sheet's to claim. */
    static final long CLAIM_MS = 1_000;
    private final SaidTrack.Later later;
    private final LongSupplier now;
    private final Runnable changed;
    private TrackInfo known;
    private A shown;
    private A candidate;
    private boolean noCover;
    private int revision;
    private long sheetNs;
    /** A new cover after its title's cover wait: perhaps the next title's, sent first. */
    private A early;
    private long earlyNs;
    /** The shown cover came before this title's sheet; the title's own cover replaces it. */
    private boolean claimed;

    /** {@code now} times sheets and covers alike, as the main thread handles them. */
    SaidArtwork(SaidTrack.Later later, LongSupplier now, Runnable changed) {
        this.later = later;
        this.now = now;
        this.changed = changed;
    }

    void track(TrackInfo track) {
        if (track.title.isEmpty() && track.artist.isEmpty()) return;
        long nowNs = now.getAsLong();
        if (known == null) sheetNs = nowNs;
        else if (conflicts(known.title, track.title) || conflicts(known.artist, track.artist)) {
            // The old cover may survive image/none for this track, never for the next one.
            // A new cover just before this sheet, after the old title's own wait, is its own.
            revision++;
            claimed = early != null && nowNs - earlyNs <= CLAIM_MS * 1_000_000L;
            shown = claimed ? early : candidate;
            candidate = null;
            noCover = false;
            early = null;
            sheetNs = nowNs;
        }
        known = track;
    }

    void set(A cover) {
        long nowNs = now.getAsLong();
        int current = ++revision;
        boolean replaceable = claimed;
        claimed = false;
        early = cover != null && cover != shown && known != null
                && nowNs - sheetNs >= ArtworkArrival.WAIT_MS * 1_000_000L ? cover : null;
        earlyNs = nowNs;
        if (cover == shown || shown == null
                || cover != null && (known == null || noCover || replaceable)) {
            shown = cover;
            candidate = null;
            noCover = false;
            return;
        }
        // A different cover can precede its sheet. Keep the current track intact while
        // that sheet catches up; a cover-only correction takes effect after the same gap.
        candidate = cover;
        noCover = cover == null;
        later.after(() -> {
            if (current != revision) return;
            shown = candidate;
            candidate = null;
            noCover = false;
            changed.run();
        }, SETTLE_MS);
    }

    A get() { return shown; }

    A forget() {
        A old = shown;
        revision++;
        shown = null;
        candidate = null;
        noCover = false;
        early = null;
        claimed = false;
        return old;
    }

    void clear() { forget(); known = null; }

    private static boolean conflicts(String before, String after) {
        return !before.isEmpty() && !after.isEmpty() && !before.equals(after);
    }
}
