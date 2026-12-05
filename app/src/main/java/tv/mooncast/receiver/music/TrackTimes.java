package tv.mooncast.receiver.music;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackProgress;

/**
 * Associates independently arriving metadata and progress before either music view reads it.
 * A different span may precede its title; the previous span may also follow the next title.
 * The wire has no track identifier, so ambiguous reports wait instead of changing visible times.
 */
final class TrackTimes {
    static final long WAIT_NS = 1_500_000_000L;
    static final long INHERITED_NS = 300_000_000L;
    static final long SAME_LENGTH_NS = 3_000_000_000L;
    static final long SPAN_RETOUCH_MS = 150;
    private final TrackClock clock;
    private final Set<TrackProgress> bound = Collections.newSetFromMap(new IdentityHashMap<>());
    private String title = "";
    private String artist = "";
    private String previousTitle = "";
    private String previousArtist = "";
    private boolean previousIdentity;
    private long previousStreamSpanMs = -1;
    private long ownedStreamSpanMs = -1;
    private long previousStart = -1;
    private TrackProgress recovered;
    private long recoveredNs;
    private long recoveredPriorSpan;
    private long recoveredPriorStreamSpan;
    private long recoveredPriorStart;
    private TrackProgress returning;
    private long returningNs;
    private boolean titled;
    private boolean untitled;
    private boolean lengthless;
    private long lengthlessNs = Long.MIN_VALUE;
    private long changedNs;
    private long ownedSpanMs = -1;
    private long ownedStart = -1;
    private long inheritedSpanMs = -1;
    private long beforeRecoverySpanMs = -1;
    private long lastSpanMs = -1;
    private long firstSpanNs = Long.MIN_VALUE;
    /** The last sheet distinguishes a delayed own report from a pre-sheet report. */
    private long sheetNs = Long.MIN_VALUE;
    private long firstSpanAfterSheetNs = Long.MIN_VALUE;
    private boolean previousStartFresh;
    private boolean previousStartRecent;
    private long retouchedNs = Long.MIN_VALUE;
    private TrackProgress freshPrevious;
    private TrackProgress beforeTitle;
    private long beforeNs;
    private TrackProgress held;
    private long heldNs;
    private TrackProgress equalLength;
    private long equalNs;
    private int identity;
    private int videoIdentity = -1;
    private boolean foreignVideo;

    TrackTimes(TrackClock clock) { this.clock = clock; }

    boolean track(TrackInfo told, long nowNs) {
        if (told.title.isEmpty() && told.artist.isEmpty()) {
            untitled = true;
            freshPrevious = null;
            beforeTitle = null;
            lose();
            return false;
        }
        boolean wasUntitled = untitled;
        untitled = false;
        if (titled && !conflicts(title, told.title) && !conflicts(artist, told.artist)) {
            if (!told.title.isEmpty()) title = told.title;
            if (!told.artist.isEmpty()) artist = told.artist;
            sheetNs = nowNs;
            if (wasUntitled) lose();
            return false;
        }
        boolean first = !titled;
        // A sheet sees the elapsed deadline even when no presentation has been ticking.
        if (held != null && nowNs - heldNs >= WAIT_NS) {
            if (!wasUntitled && nowNs - heldNs - WAIT_NS <= WAIT_NS) {
                recover(heldNs + WAIT_NS, nowNs);
            } else lose();
        }
        TrackProgress reclaimed = recovered != null && nowNs - recoveredNs <= WAIT_NS
                ? recovered : null;
        boolean returns = previousIdentity && !conflicts(previousTitle, told.title)
                && !conflicts(previousArtist, told.artist);
        TrackProgress returned = returning;
        returning = null;
        previousIdentity = titled;
        previousTitle = title;
        previousArtist = artist;
        previousStreamSpanMs = reclaimed == null ? ownedStreamSpanMs : recoveredPriorStreamSpan;
        // A span near its own sheet stays with it. Only a first span arriving later
        // under a spanless sheet can be waiting for this adjacent new identity.
        previousStartFresh = reclaimed == null && firstSpanNs != Long.MIN_VALUE
                && firstSpanAfterSheetNs >= INHERITED_NS
                && nowNs - firstSpanNs < INHERITED_NS;
        previousStartRecent = reclaimed == null
                && (firstSpanNs != Long.MIN_VALUE && nowNs - firstSpanNs < INHERITED_NS
                || retouchedNs != Long.MIN_VALUE && nowNs - retouchedNs < WAIT_NS);
        TrackProgress fresh = previousStartFresh ? newestBound() : null;
        freshPrevious = null;
        previousStart = reclaimed == null ? ownedStart : recoveredPriorStart;
        ownedStreamSpanMs = -1;
        title = told.title;
        artist = told.artist;
        titled = true;
        identity++;
        foreignVideo = false;
        changedNs = nowNs;
        sheetNs = nowNs;
        inheritedSpanMs = reclaimed == null ? lastSpanMs : recoveredPriorSpan;
        beforeRecoverySpanMs = recovered == null ? -1 : recoveredPriorSpan;
        recovered = null;
        ownedSpanMs = -1;
        ownedStart = -1;
        firstSpanNs = Long.MIN_VALUE;
        firstSpanAfterSheetNs = Long.MIN_VALUE;
        retouchedNs = Long.MIN_VALUE;
        lengthless = lengthlessNs != Long.MIN_VALUE && nowNs - lengthlessNs <= WAIT_NS;
        bound.clear();
        equalLength = null;
        if (first && beforeTitle != null && nowNs - beforeNs <= WAIT_NS) {
            bind(beforeTitle, nowNs);
        }
        beforeTitle = null;
        TrackProgress waiting = held;
        held = null;
        // A previous span received before this sheet cannot be its new beginning.
        // The equal-length grace only applies to reports sent after the new identity.
        if (waiting != null && nowNs - waiting.atNanoTime <= WAIT_NS
                && waiting.durationMs != inheritedSpanMs) offer(waiting, nowNs);
        if (ownedSpanMs < 0 && reclaimed != null) bind(reclaimed, nowNs);
        // A report rejected under this clip may belong to the preceding track returning.
        // Its identity must come back promptly; it never supplies the current track's times.
        if (ownedSpanMs < 0 && returns && returned != null && nowNs - returningNs <= WAIT_NS) {
            bind(returned, nowNs);
        }
        if (ownedSpanMs < 0 && fresh != null) freshPrevious = fresh;
        return true;
    }

    /** A kept-screen successor with no new title cannot supply the old title's times. */
    void videoStarted(boolean follows) {
        foreignVideo = follows && videoIdentity == identity;
        videoIdentity = identity;
        if (foreignVideo) bound.clear();
    }

    void progress(TrackProgress told, long nowNs) {
        if (told == null) return;
        if (told.durationMs <= 0) {
            lengthless = true;
            lengthlessNs = told.atNanoTime;
            beforeTitle = held = equalLength = freshPrevious = null;
        } else lengthlessNs = Long.MIN_VALUE;
        if (told.range == TrackProgress.Range.MISMATCH || told.durationMs <= 0) {
            clock.told(told, nowNs);
            return;
        }
        if (!titled) {
            beforeTitle = told;
            beforeNs = told.atNanoTime;
            clock.told(told, nowNs);
            return;
        }
        boolean local = told.sampleRate == 0 && told.streamTimestamp < 0;
        if (local) {
            if (!foreignVideo && !untitled) bind(told, nowNs);
            return;
        }
        if (untitled && told.durationMs == ownedSpanMs) {
            bindKeepingStart(told, nowNs);
            return;
        }
        if (untitled && told.durationMs != inheritedSpanMs && sameStart(told)) {
            bind(told, nowNs);
            return;
        }
        if (untitled) hold(told);
        else offer(told, nowNs);
    }

    void tick(long nowNs) {
        if (freshPrevious != null && nowNs - changedNs >= INHERITED_NS) {
            TrackProgress waiting = freshPrevious;
            freshPrevious = null;
            if (!untitled && ownedSpanMs < 0) bind(waiting, nowNs);
        }
        if (equalLength != null && nowNs - equalNs >= SAME_LENGTH_NS) {
            TrackProgress waiting = equalLength;
            equalLength = null;
            if (!untitled && ownedSpanMs < 0) bind(waiting, nowNs);
        }
        if (held != null && nowNs - heldNs >= WAIT_NS) {
            if (untitled) lose();
            else recover(heldNs + WAIT_NS, nowNs);
        }
    }

    private void recover(long deadlineNs, long nowNs) {
        TrackProgress waiting = held;
        recoveredPriorSpan = lastSpanMs;
        recoveredPriorStreamSpan = ownedStreamSpanMs;
        recoveredPriorStart = ownedStart;
        bind(waiting, nowNs);
        recovered = waiting;
        recoveredNs = deadlineNs;
    }

    long deadlineNs() {
        return Math.min(freshPrevious == null ? Long.MAX_VALUE : changedNs + INHERITED_NS,
                Math.min(held == null ? Long.MAX_VALUE : heldNs + WAIT_NS,
                        equalLength == null ? Long.MAX_VALUE : equalNs + SAME_LENGTH_NS));
    }

    boolean shows(TrackProgress applied) {
        return !untitled && applied != null && bound.contains(applied)
                && (!foreignVideo || applied.sampleRate > 0);
    }

    /** A new title awaits its duration until the sender explicitly says it has none. */
    boolean expectsTimes() {
        return titled && !untitled && (held != null || equalLength != null || !lengthless);
    }

    void forget() {
        bound.clear();
        title = artist = previousTitle = previousArtist = "";
        titled = untitled = lengthless = foreignVideo = previousIdentity = false;
        returning = recovered = null;
        lengthlessNs = Long.MIN_VALUE;
        previousStart = -1;
        ownedSpanMs = ownedStart = inheritedSpanMs = lastSpanMs = -1;
        beforeRecoverySpanMs = -1;
        firstSpanNs = Long.MIN_VALUE;
        firstSpanAfterSheetNs = Long.MIN_VALUE;
        retouchedNs = Long.MIN_VALUE;
        sheetNs = Long.MIN_VALUE;
        previousStartFresh = previousStartRecent = false;
        ownedStreamSpanMs = previousStreamSpanMs = -1;
        held = beforeTitle = equalLength = freshPrevious = null;
        identity = 0;
        videoIdentity = -1;
    }

    private void offer(TrackProgress told, long nowNs) {
        // A timed recovery may still be followed by the span heard before it.
        boolean inherited = told.durationMs == inheritedSpanMs
                || told.durationMs == beforeRecoverySpanMs
                && (ownedSpanMs >= 0 || told.atNanoTime - changedNs < INHERITED_NS);
        // Only an old beginning with its old span is a report of the previous track.
        // A just-acquired or retouched relation may have preceded its own sheet.
        // Refuse it only during the new sheet's initial 300 ms window.
        if (sameStart(told, previousStart) && told.durationMs == previousStreamSpanMs
                && (!previousStartRecent || told.atNanoTime - changedNs < INHERITED_NS)) {
            if (previousStartFresh) freshPrevious = told;
            rememberReturn(told);
            return;
        }
        if (ownedSpanMs < 0) {
            if (!inherited || told.atNanoTime - changedNs >= INHERITED_NS) bind(told, nowNs);
            else if (told.positionMs < 5_000) {
                // Equal-length successors are indistinguishable from a stale first report.
                // Keep the candidate until the sender's delayed correction had time to arrive.
                equalLength = told;
                equalNs = told.atNanoTime;
            }
            return;
        }
        if (told.durationMs == ownedSpanMs) bindKeepingStart(told, nowNs);
        else if (!inherited && (sameStart(told)
                || Math.abs(told.durationMs - ownedSpanMs) <= SPAN_RETOUCH_MS)) bind(told, nowNs);
        else if (!inherited) hold(told);
        else rememberReturn(told);
    }

    private void rememberReturn(TrackProgress told) {
        if (told.durationMs == previousStreamSpanMs) {
            returning = told; returningNs = told.atNanoTime;
        }
    }

    private void hold(TrackProgress told) {
        if (held == null || held.durationMs != told.durationMs || !sameStart(told, start(held))) {
            heldNs = told.atNanoTime;
        }
        held = told;
    }

    private void lose() {
        if (held != null && held.sampleRate > 0) lastSpanMs = held.durationMs;
        held = null;
    }

    private void bind(TrackProgress told, long nowNs) {
        freshPrevious = null;
        if (held == told) held = null;
        if (recovered != told) {
            // A refreshed position keeps the recovery's provenance and original deadline.
            recovered = recovered != null && told.durationMs == recovered.durationMs
                    && sameStart(told, start(recovered)) ? told : null;
        }
        equalLength = null;
        mark(told, true);
        clock.told(told, nowNs);
    }

    private void bindKeepingStart(TrackProgress told, long nowNs) {
        long start = ownedStart;
        bind(told, nowNs);
        if (start >= 0) ownedStart = start;
    }

    private TrackProgress newestBound() {
        TrackProgress pending = clock.pendingReport();
        if (bound.contains(pending)) return pending;
        TrackProgress applied = clock.report();
        return bound.contains(applied) ? applied : null;
    }

    private void mark(TrackProgress told, boolean said) {
        // Only the applied report and the newest pending report can ever be displayed.
        bound.removeIf(report -> report != clock.report() && report != clock.pendingReport());
        bound.add(told);
        if (ownedSpanMs < 0 && told.durationMs > 0 && told.sampleRate > 0) {
            firstSpanNs = told.atNanoTime;
            firstSpanAfterSheetNs = told.atNanoTime - sheetNs;
        }
        if (ownedSpanMs >= 0 && told.sampleRate > 0
                && (ownedSpanMs != told.durationMs || !sameStart(told))) {
            retouchedNs = told.atNanoTime;
        }
        ownedSpanMs = told.durationMs;
        lengthless = told.durationMs <= 0;
        if (told.sampleRate > 0) ownedStart = start(told);
        if (said && told.sampleRate > 0) ownedStreamSpanMs = lastSpanMs = told.durationMs;
    }

    private boolean sameStart(TrackProgress told) { return sameStart(told, ownedStart); }

    private static boolean sameStart(TrackProgress told, long reference) {
        long start = start(told);
        if (start < 0 || reference < 0 || told.sampleRate <= 0) return false;
        return Math.abs((long) (int) (start - reference)) * 1000 / told.sampleRate <= 500;
    }

    private static long start(TrackProgress told) {
        if (told.streamTimestamp < 0 || told.sampleRate <= 0) return -1;
        return (told.streamTimestamp - told.positionMs * told.sampleRate / 1000) & 0xffffffffL;
    }

    private static boolean conflicts(String old, String next) {
        return !old.isEmpty() && !next.isEmpty() && !old.equals(next);
    }
}
