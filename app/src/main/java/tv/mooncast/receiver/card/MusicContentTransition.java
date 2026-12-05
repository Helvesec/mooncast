package tv.mooncast.receiver.card;

import java.util.Objects;
import tv.mooncast.receiver.airplay.TrackInfo;

/**
 * The track's artwork, words and progress leave before the next track appears. The fixed
 * controls stay outside it. It retains only the shown snapshot and the newest waiting one;
 * the caller owns their images and reads this from the UI thread.
 *
 * <p>The sender exposes no stable track identifier here. A change of a known title or artist
 * identifies a new track, as does losing or gaining the whole identity. Filling a missing
 * field of a known track, an album or artwork does not. Replaying a
 * track with unchanged metadata cannot be distinguished from continuing that track.
 */
public final class MusicContentTransition<T> {
    /** Each departure and arrival lasts as long as a landscape dissolve. */
    public static final long FADE_MILLIS = 1_100;

    private enum Phase { STILL, OUT, IN }

    private T shown;
    private T waiting;
    private String title = "";
    private String artist = "";
    private boolean unknown = true;
    private Phase phase = Phase.STILL;
    private long began;
    private float departureAlpha = 1;
    private float alpha = 1;
    private boolean preparing;

    /** A fresh snapshot, including metadata that may arrive after its track began. */
    public void update(TrackInfo track, T snapshot, long nowMs, boolean animate) {
        Objects.requireNonNull(track);
        Objects.requireNonNull(snapshot);
        if (!preparing) advance(nowMs, animate);
        boolean unidentified = track.title.isEmpty() && track.artist.isEmpty();
        boolean different = shown != null && unknown != unidentified
                || conflicts(title, track.title) || conflicts(artist, track.artist);
        unknown = unidentified;
        if (different) {
            title = track.title;
            artist = track.artist;
        } else {
            if (!track.title.isEmpty()) title = track.title;
            if (!track.artist.isEmpty()) artist = track.artist;
        }
        if (phase == Phase.OUT) {
            // A newer pending picture replaces the old target before it can be promoted.
            waiting = snapshot;
            if (preparing && nowMs - began >= FADE_MILLIS) began = nowMs - FADE_MILLIS;
            preparing = false;
            advance(nowMs, animate);
            return;
        }
        preparing = false;
        advance(nowMs, animate);
        if (shown == null || !animate) {
            boolean first = shown == null;
            shown = snapshot;
            settle();
            if (first && animate) {
                phase = Phase.IN;
                began = nowMs;
                alpha = 0;
            }
        } else if (different) {
            waiting = snapshot;
            if (phase != Phase.OUT) {
                departureAlpha = alpha;
                phase = Phase.OUT;
                began = nowMs;
            }
        } else if (phase == Phase.OUT) {
            waiting = snapshot;
        } else {
            shown = snapshot;
        }
    }

    /** Moves the fade, or finishes it immediately when system animations are disabled. */
    public void advance(long nowMs, boolean animate) {
        if (!animate) {
            if (preparing) return;
            if (waiting != null) shown = waiting;
            settle();
            return;
        }
        long elapsed = Math.max(0, nowMs - began);
        if (phase == Phase.OUT && elapsed >= FADE_MILLIS) {
            if (preparing) { alpha = 0; return; }
            shown = waiting;
            waiting = null;
            phase = Phase.IN;
            began += FADE_MILLIS;
            elapsed = Math.max(0, nowMs - began);
        }
        if (phase == Phase.IN && elapsed >= FADE_MILLIS) settle();
        else if (phase == Phase.OUT) {
            alpha = departureAlpha * (1 - curve(elapsed));
        } else if (phase == Phase.IN) {
            alpha = curve(elapsed);
        }
    }

    /** Finish a departure, but do not reveal a target whose newer pixels are not ready. */
    public void awaitPicture() { preparing = true; }

    /** Time while the window is hidden does not consume the remaining visible fade. */
    public void delay(long hiddenMillis) {
        if (phase != Phase.STILL) began += Math.max(0, hiddenMillis);
    }

    public T shown() { return shown; }

    public float alpha() { return alpha; }

    /** Departing words retain their own snapshot even if that title is requested again. */
    public boolean leaving() { return phase == Phase.OUT; }

    /** A fully departed picture needs no frame until its preparation calls back. */
    public boolean moving() {
        return phase != Phase.STILL && !(phase == Phase.OUT && preparing && alpha == 0);
    }

    /** The presentation detached; no artwork or identity is kept by this transition. */
    public void clear() {
        shown = null;
        title = "";
        artist = "";
        unknown = true;
        settle();
    }

    private void settle() {
        waiting = null;
        preparing = false;
        phase = Phase.STILL;
        alpha = 1;
    }

    private static boolean conflicts(String known, String told) {
        return !known.isEmpty() && !told.isEmpty() && !known.equals(told);
    }

    private static float curve(long elapsed) {
        return CardCurve.FAST_OUT_SLOW_IN.at(elapsed / (float) FADE_MILLIS);
    }
}
