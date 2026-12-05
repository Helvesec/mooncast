package tv.mooncast.receiver.playback;

import java.util.function.LongSupplier;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.TrackProgress;

/**
 * Whether the music held at a pause ({@link HeldSound}) goes with the music that comes at the
 * resume, and from when: what the sender says of its track and what it took of the viewer's
 * orders, over one session and the streams of it.
 *
 * <p>The held music plays again when the sender says "playing" and the place it then gives its
 * track puts the new music where the held one ends. An order to play the sender took opens
 * earlier, since an iPhone may say "playing" half a second after its music went on; what it
 * says next is checked all the same, and takes the held music back when it is contrary. An
 * order to pause it took since keeps it from playing. An order that moves the track or a place
 * beyond its clock's uncertainty makes what is held of no use. After a reopened stream has
 * begun, its first place retains the larger initial uncertainty in either direction. A title alone
 * says nothing, since its place follows it within 20 ms; and the track that begins where the
 * one before ends is the music going on, not a move: the held music may well end in it. A
 * title told during the pause keeps the order to play from opening alone.
 *
 * <p>The places a sender gives are those of its player's own clock, off the sound by up to a
 * second or two: they tell whether two sounds go together, never when one is due.
 *
 * <p>Every method may be called from any thread.
 */
final class ResumeGate {
    enum Answer { WAIT, PLAY, REFUSE }

    /** The places measured at resumes lay between -0.8 and +0.45 s of where the sound was. */
    static final long SAME_PLACE_MS = 900;
    /**
     * Until a pause has put it right, the clock of a player lags behind: the places it gave
     * first after a stream opened or the track moved were up to 2.12 s ahead of its sound.
     */
    static final long FIRST_PLACE_MS = 2_200;
    /**
     * Music sent before a track changed is heard on for as long as the sender is ahead, and
     * the new one begins where the sender was 0.55 to 0.70 s later.
     */
    static final long CHANGE_MS = 700;
    /** Lengths are told in whole samples of a track; two further apart are of two tracks. */
    static final long SAME_LENGTH_MS = 1_000;
    /** "playing" came within 0.6 s of a pause taken, the order crossing the state. */
    static final long PAUSE_ORDER_NS = 1_000_000_000L;
    /** "playing" came within 0.6 s of the order to play it answers. */
    static final long PLAY_ORDER_NS = 1_500_000_000L;
    /** A reopened stream may take 1.5 s to appear; its first sound must still arrive soon. */
    static final long REOPEN_ORDER_NS = 3_000_000_000L;
    /** A state this old is not about to change by the order that was just taken. */
    static final long STEADY_NS = 1_000_000_000L;

    /** A place told this long before "playing" was told of the pause. */
    static final long STALE_NS = 500_000_000L;

    /** What was known of the track when a pause was told. */
    private static final class Before {
        final String title;
        final TrackProgress place;
        final boolean settled;
        final long from;

        Before(String title, TrackProgress place, boolean settled, long from) {
            this.title = title;
            this.place = place;
            this.settled = settled;
            this.from = from;
        }
    }

    private final LongSupplier nanoTime;
    private String title = "";
    /** The last place told while the track played, on the stream in progress. */
    private TrackProgress place;
    /** The title that was told when {@link #place} was. */
    private String placeTitle = "";
    /** The first place can precede the first title of its stream. */
    private TrackProgress untitledPlace;
    private boolean titleSinceOpening;
    /** A pause has put the places of the track right since the stream opened or it moved. */
    private boolean settled;
    private boolean pausedSincePlace;
    private long pauseSincePlaceNs;
    private long pauseSincePlaceAtNs;
    /** A provisional place already includes the pause that an accepted play ended. */
    private boolean pauseIncludedInPlace;
    /** Music received before this belongs to another track, or to another place in it. */
    private long from = Long.MIN_VALUE;
    private volatile long received = Long.MIN_VALUE;
    private boolean covered;

    private boolean paused;
    private long stateNs;
    private long pausedAtNs;
    private boolean stateSinceOpening;
    private long playNs = Long.MIN_VALUE;
    private long pauseNs = Long.MIN_VALUE;
    /** The accepted pause already associated with a previous transition to paused. */
    private long usedPauseNs = Long.MIN_VALUE;
    /** A PLAY accepted after a PAUSE whose state arrived later. */
    private long crossedPlayNs = Long.MIN_VALUE;
    private volatile long openUntilNs = Long.MIN_VALUE;

    private Before told;
    /** What the music held now was heard with, or null when none is held. */
    private volatile Before held;
    /** Where the track was when its sound was cut, or -1. */
    private long cutMs = -1;
    /** The last place told while playing since the pause, and the title it was told under. */
    private TrackProgress after;
    private String afterTitle;
    private long afterNs;
    /** The last one told before the state was "paused" again. */
    private TrackProgress afterLast;
    private String afterLastTitle;
    private TrackProgress whilePaused;
    private String whilePausedTitle;
    private boolean reopened;
    private String refusal;
    private boolean released;
    private long heldEnd;
    private long newFrom;
    private volatile boolean contrary;

    ResumeGate(LongSupplier nanoTime) { this.nanoTime = nanoTime; }

    // ---- What the sender and the viewer say ----

    /** The first stream of a session, or the next one, opens. */
    synchronized void streamOpened(boolean initiallyPaused, boolean holdsOn) {
        received = Long.MIN_VALUE;
        from = Long.MIN_VALUE;
        place = null;
        untitledPlace = null;
        titleSinceOpening = false;
        settled = false;
        pausedSincePlace = false;
        pauseSincePlaceNs = 0;
        pauseIncludedInPlace = false;
        paused = initiallyPaused;
        stateNs = nanoTime.getAsLong();
        pausedAtNs = holdsOn ? pausedAtNs : stateNs;
        stateSinceOpening = false;
        after = null;
        whilePaused = null;
        if (!holdsOn) {
            pauseNs = usedPauseNs = Long.MIN_VALUE;
            openUntilNs = Long.MIN_VALUE;
            crossedPlayNs = Long.MIN_VALUE;
        }
        told = null;
        reopened = holdsOn;
        if (!holdsOn) over();
    }

    /** A frame was handed over; {@code end} is the place after its last sample. */
    void received(long end) { received = end; }

    /** A video or a photo of the sender covers the session, or no longer. */
    synchronized void covered(boolean value) {
        covered = value;
        if (value) refuse("a video or a photo came over it");
    }

    synchronized void state(boolean nowPaused) {
        long now = nanoTime.getAsLong();
        stateSinceOpening = true;
        if (nowPaused) {
            if (!paused) {
                // A later phone pause must not inherit the timestamp of an earlier TV order.
                if (pauseNs != Long.MIN_VALUE && (pauseNs == usedPauseNs
                        || now - pauseNs >= PAUSE_ORDER_NS)) pauseNs = Long.MIN_VALUE;
                usedPauseNs = pauseNs;
                crossedPlayNs = pauseNs > pausedAtNs && playNs > pauseNs
                        && now - pauseNs < PAUSE_ORDER_NS && now - playNs < PLAY_ORDER_NS
                        ? playNs : Long.MIN_VALUE;
            }
            openUntilNs = crossedPlayNs != Long.MIN_VALUE && crossedPlayNs == playNs
                    ? playNs + PLAY_ORDER_NS : Long.MIN_VALUE;
        } else {
            crossedPlayNs = Long.MIN_VALUE;
        }
        if (nowPaused == paused) return;
        paused = nowPaused;
        stateNs = now;
        if (!nowPaused) {
            if (pausedSincePlace && !pauseIncludedInPlace) {
                pauseSincePlaceNs += now - pauseSincePlaceAtNs;
            }
            // A place told of a pause says nothing of the sound that follows it. One of a new
            // stream comes 10 to 20 ms before the state.
            if (after != null && now - afterNs > STALE_NS) after = null;
            return;
        }
        pausedAtNs = now;
        pausedSincePlace = true;
        pauseSincePlaceAtNs = now;
        pauseIncludedInPlace = false;
        afterLast = after;
        afterLastTitle = afterTitle;
        after = null;
        whilePaused = null;
        told = before();
    }

    /** The sender took an order of the viewer. */
    synchronized void ordered(MusicCommand command) {
        long now = nanoTime.getAsLong();
        boolean steady = now - stateNs >= STEADY_NS;
        boolean toggle = command == MusicCommand.PLAY_PAUSE;
        if (command == MusicCommand.PLAY || toggle && paused && steady) {
            playNs = now;
            crossedPlayNs = Long.MIN_VALUE;
            if ((paused || held != null) && refusal == null) openUntilNs = now + PLAY_ORDER_NS;
        } else if (command == MusicCommand.PAUSE || toggle && !paused && steady) {
            pauseNs = now;
            playNs = Long.MIN_VALUE;
            crossedPlayNs = Long.MIN_VALUE;
            openUntilNs = Long.MIN_VALUE;
        } else if (!toggle) {
            crossedPlayNs = Long.MIN_VALUE;
            playNs = Long.MIN_VALUE;
            changed();
            // Once the held music plays and the sender says so, what it sent before the move
            // plays on as it would have, the held music with it: it is no longer looked at.
            if (released && !paused && refusal == null) over();
            else refuse("the viewer moved the track");
        }
    }

    /** The first title labels its initial place; later titles wait for their next place. */
    synchronized void title(String told) {
        if (told.isEmpty()) return;
        title = told;
        if (!titleSinceOpening && untitledPlace != null) {
            if (place == untitledPlace) placeTitle = told;
            if (after == untitledPlace) {
                afterTitle = told;
                if (released) {
                    String moved = apart(after, told);
                    if (moved != null) refuse(moved);
                }
            }
        }
        titleSinceOpening = true;
        untitledPlace = null;
    }

    synchronized void progress(TrackProgress told) {
        if (paused && !reopened) {
            whilePaused = told;
            whilePausedTitle = title;
            checkWhilePaused();
        }
        if (told.range == TrackProgress.Range.MISMATCH) refuse("a place outside its track");
        if (!usable(told) || paused && !reopened) return;
        if (untitledPlace == null && !titleSinceOpening) untitledPlace = told;
        after = told;
        afterTitle = title;
        afterNs = nanoTime.getAsLong();
        // A repeated paused clock is not new evidence and must not become the next reference.
        if (repeated(after, afterTitle)) return;
        if (released) {
            String moved = apart(told, title);
            if (moved != null) refuse(moved);
            else if (reopened && title.equals(held.title)
                    && !near(at(newFrom, told) - at(heldEnd, held.place))) {
                // Keep the sound-based reference until a credible player clock replaces it.
                return;
            }
        }
        // Across a pause the stream went on and the track did not. A displacement beyond that
        // pause and the initial clock uncertainty is a move, even under the same title.
        boolean goesOn = place != null && !pausedSincePlace && follows(told, place);
        long drift = place == null ? 0 : at(told.streamTimestamp, place) - told.positionMs
                - pauseSincePlaceNs / 1_000_000L;
        // An opening place can run ahead of the sound before the first paused state arrives.
        long uncertainty = pausedSincePlace || !settled && drift > 0
                ? FIRST_PLACE_MS : SAME_PLACE_MS;
        boolean jumped = place != null && !goesOn && (!title.equals(placeTitle)
                || place.sampleRate != told.sampleRate || Math.abs(drift) > uncertainty);
        if (jumped) changed();
        else if (pausedSincePlace && place != null) settled = true;
        pausedSincePlace = false;
        pauseSincePlaceNs = 0;
        pauseIncludedInPlace = false;
        place = told;
        placeTitle = title;
    }

    // ---- For the player ----

    /** Whether a pause told now may hold the music: its track is known well enough. */
    synchronized boolean mayHold() { return !covered && place != null; }

    /** Nothing received before this is held by the pause told last. */
    synchronized long holdFrom() { return told == null ? Long.MAX_VALUE : told.from; }

    /** The music is held from {@code cutAt} on, the first sample that was not heard. */
    synchronized void holds(long cutAt) {
        over();
        held = told;
        if (held == null || held.place == null) {
            refusal = held == null ? "no pause told on this stream"
                    : "no place of the track before the pause";
            openUntilNs = Long.MIN_VALUE;
            return;
        }
        cutMs = at(cutAt, held.place);
        if (covered) refuse("a video or a photo came over it");
        checkWhilePaused();
    }

    /** The order that opened early is over: what it let play is held again. */
    synchronized void pausedAgain() {
        told = before();
        pausedSincePlace = true;
        pauseSincePlaceNs = 0;
        pauseSincePlaceAtNs = nanoTime.getAsLong();
        pauseIncludedInPlace = false;
    }

    /**
     * Whether the new music is known to follow the held one, now that the sender paused again
     * before it played; the places are those of their end and beginning.
     */
    synchronized boolean together(long endOfHeld, long beginningOfNew) {
        heldEnd = endOfHeld;
        newFrom = beginningOfNew;
        return refusal == null && held != null && afterLast != null
                && apartReported(afterLast, afterLastTitle) == null;
    }

    /** Whether the held music may play now, before the new one which is known to have come. */
    synchronized Answer ask(long endOfHeld, long beginningOfNew) {
        if (held == null && refusal == null) refusal = "nothing held";
        if (refusal != null) return Answer.REFUSE;
        long now = nanoTime.getAsLong();
        if (pauseNs != Long.MIN_VALUE && pauseNs > pausedAtNs && pauseNs > playNs
                && now - pauseNs < PAUSE_ORDER_NS) {
            return Answer.WAIT;
        }
        heldEnd = endOfHeld;
        newFrom = beginningOfNew;
        boolean repeated = after != null && repeated(after, afterTitle);
        // A phone resume has no accepted TV order. A repeated clock can still establish
        // continuity within its ordinary uncertainty, as before; farther away it proves
        // nothing and leaves the order free to authorize a later resume.
        boolean byPlace = !repeated || !playOrdered(now)
                && apartReported(after, afterTitle) == null;
        if (after != null && byPlace && (!paused || reopened)) {
            // A paused place ages while RTP advances; wait for its replacement or state.
            if (paused && now - afterNs > STALE_NS) return Answer.WAIT;
            refusal = apart(after, afterTitle);
            if (refusal != null) return Answer.REFUSE;
            if (!paused && (!reopened || stateSinceOpening)) return Answer.PLAY;
        }
        // A title told during the pause is a track chosen at the telephone: its place decides.
        return playOrdered(now) && title.equals(held.title) ? Answer.PLAY
                : Answer.WAIT;
    }

    synchronized boolean awaitingNewPlace() {
        return reopened && (after == null || repeated(after, afterTitle) || !stateSinceOpening);
    }

    /** Whether the music is resumed as far as it is known. */
    synchronized boolean resumed() { return !paused || playOrdered(nanoTime.getAsLong()); }

    /** Its short pause and following sound may already be inside the unplayed cut. */
    synchronized boolean crossedPlay() {
        return crossedPlayNs != Long.MIN_VALUE && crossedPlayNs == playNs
                && playOrdered(nanoTime.getAsLong());
    }

    /** The held music plays from now on. */
    synchronized void released() {
        released = true;
        if (held != null && (after == null || repeated(after, afterTitle))) {
            // The sound goes on at its new place until the sender says better.
            TrackProgress was = held.place;
            place = new TrackProgress(was.positionMs, was.durationMs, was.atNanoTime,
                    was.streamTimestamp + newFrom - heldEnd & 0xffffffffL, was.sampleRate,
                    was.range);
            placeTitle = held.title;
            settled = held.settled;
            pauseSincePlaceNs = 0;
            pauseIncludedInPlace = true;
        }
    }

    /** Accepted orders use the same local clock as packet delivery. */
    synchronized long pauseOrderNs() { return pauseNs; }
    synchronized long playOrderNs() { return playNs; }

    /** Numeric player-clock positions only; metadata never belongs in the audio log. */
    synchronized String positionSummary() {
        return "held position " + (held == null ? -1 : held.place.positionMs)
                + " ms, new position " + (after == null ? -1 : after.positionMs) + " ms";
    }

    /** Why the held music is of no use, or null. */
    synchronized String refusal() { return refusal; }

    /** How far apart the sender's places put the held music and the new one, for the log. */
    synchronized String told() {
        if (held == null || after == null) return "no place told since";
        long off = at(newFrom, after) - at(heldEnd, held.place);
        long length = held.place.durationMs;
        return length > 0 && near(off + length)
                ? "places " + (off + length) + " ms apart, in the track that follows"
                : "places " + off + " ms apart";
    }

    /** Nothing is held any more. */
    synchronized void over() {
        held = null;
        cutMs = -1;
        refusal = null;
        released = false;
        contrary = false;
        reopened = false;
    }

    /** What plays again turned out not to go with what follows. */
    boolean contrary() { return contrary; }

    /** While the sender has not said "playing" yet, the viewer's order lets sound out. */
    boolean opening() {
        long until = openUntilNs;
        return until != Long.MIN_VALUE && held != null && nanoTime.getAsLong() < until;
    }

    private boolean playOrdered(long now) {
        return playNs != Long.MIN_VALUE && (playNs >= pausedAtNs || playNs == crossedPlayNs)
                && (!reopened || now - playNs < REOPEN_ORDER_NS)
                && (!paused || openUntilNs != Long.MIN_VALUE && now < openUntilNs);
    }

    private Before before() { return new Before(placeTitle, place, settled, from); }

    /** The track, or the place in it, is another from about where the sender is now. */
    private void changed() {
        settled = false;
        long last = received;
        if (last == Long.MIN_VALUE) return;
        int rate = place == null ? 44_100 : place.sampleRate;
        from = last + CHANGE_MS * rate / 1000;
    }

    private void refuse(String why) {
        if (held == null || refusal != null) return;
        refusal = why;
        openUntilNs = Long.MIN_VALUE;
        if (released) contrary = true;
    }

    private void checkWhilePaused() {
        if (held == null || whilePaused == null || cutMs < 0 || released
                || repeated(whilePaused, whilePausedTitle)) return;
        // Its length is looked at once the music plays.
        String why = apart(whilePausedTitle, held.place.durationMs,
                whilePaused.positionMs - cutMs);
        if (why != null) refuse(why + " during the pause");
    }

    /** A player can repeat its paused position even though the sound has since advanced. */
    private boolean repeated(TrackProgress told, String toldTitle) {
        return held != null && held.place != null && toldTitle.equals(held.title)
                && told.sampleRate == held.place.sampleRate
                && Math.abs(told.durationMs - held.place.durationMs) <= SAME_LENGTH_MS
                && cutMs - held.place.positionMs >= 300
                && Math.abs(told.positionMs - held.place.positionMs) <= 50;
    }

    /** Why the two sounds do not go together by the places told, or null. */
    private String apart(TrackProgress told, String toldTitle) {
        return repeated(told, toldTitle) ? null : apartReported(told, toldTitle);
    }

    /** The clock's original uncertainty, without an accepted order to replace its evidence. */
    private String apartReported(TrackProgress told, String toldTitle) {
        if (held.place.sampleRate != told.sampleRate) return "another length of track";
        return apart(toldTitle, told.durationMs, at(newFrom, told) - at(heldEnd, held.place));
    }

    /**
     * Why a place told under a title, of a track of that length, does not go with the held
     * music, from which it puts the sound {@code offMs} further on; or null. It may be of the
     * track that follows the one the held music was told in, and goes with it when that track
     * begins where the other ends.
     */
    private String apart(String toldTitle, long lengthMs, long offMs) {
        long length = held.place.durationMs;
        if (length > 0 && near(offMs + length)) return null;
        if (!toldTitle.equals(held.title)) return "another track";
        if (length <= 0 || Math.abs(length - lengthMs) > SAME_LENGTH_MS) {
            return "another length of track";
        }
        // A reopened player's first clock can be wrong in either direction even after an
        // order let its music out. A larger displacement still withdraws the held music.
        return released && reopened && Math.abs(offMs) <= FIRST_PLACE_MS || near(offMs)
                ? null : "the track moved by " + offMs + " ms";
    }

    /** Whether the sound is that far from the held music as the places of a track go. */
    private boolean near(long offMs) {
        return offMs <= SAME_PLACE_MS && offMs >= -most(held);
    }

    /** Whether a place is of the track that begins where the one of {@code was} ends. */
    private static boolean follows(TrackProgress told, TrackProgress was) {
        return was.sampleRate == told.sampleRate && was.durationMs > 0 && Math.abs(
                told.positionMs + was.durationMs - at(told.streamTimestamp, was)) <= SAME_PLACE_MS;
    }

    private static long most(Before before) {
        return before.settled ? SAME_PLACE_MS : FIRST_PLACE_MS;
    }

    private static boolean usable(TrackProgress told) {
        return told.streamTimestamp >= 0 && told.sampleRate > 0
                && told.range == TrackProgress.Range.IN_TRACK;
    }

    /** Where the track is at a sample of the stream, by a place told. */
    private static long at(long sample, TrackProgress told) {
        return told.positionMs
                + (int) (sample - told.streamTimestamp) * 1000L / told.sampleRate;
    }
}
