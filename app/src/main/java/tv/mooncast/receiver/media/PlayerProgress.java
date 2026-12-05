package tv.mooncast.receiver.media;

import tv.mooncast.receiver.airplay.PlaybackState;
import tv.mooncast.receiver.airplay.PlaybackStatus;

/**
 * What one video played from its address is doing, worked out from what its player reports
 * and from what the sender asked: whether the player must run, the status the sender is told,
 * and the state it reads to draw its controls. It knows nothing of the player itself, so the
 * rules are tested without one.
 *
 * <p>The player runs only when everything is there: the video is loaded, it stands at its
 * start position, a screen shows it (or, for a sound, a card: {@link #shownElsewhere}),
 * it is no longer held ({@link #hold}), and the sender wants it to move. Until then the sender is told it is loading, however long the
 * screen takes to open: a video heard before it is seen has lost its first pictures.
 *
 * <p>A paused video needs no screen to stay paused. Once a screen has shown it, it reads
 * as paused whether that screen is there or not: the device may take the screen of a
 * paused video, to sleep or to show its screen saver, and the video is kept for when
 * the screen is back ({@link MediaScreens#takenByDevice}). Told to move meanwhile, it
 * loads until it has a screen again.
 *
 * <p>Not thread-safe: the player's host calls it from the one thread the player reports on.
 */
public final class PlayerProgress {
    private double wantedRate;
    /** The speed to go back to when the viewer ends a pause. */
    private double resumeRate = 1;
    /**
     * The video was paused because the audio focus went away for a moment, and neither
     * its viewer nor its sender has decided anything since.
     */
    private boolean pausedForAMoment;
    private boolean prepared;
    /** The move to the start position was asked and has not been reported done. */
    private boolean startPending;
    private boolean onScreen;
    /** A screen has shown what the player draws, now or before. */
    private boolean seen;
    /** The host shows a sound without pictures elsewhere than on a screen: see {@link #shownElsewhere}. */
    private boolean elsewhere;
    /** A video plays on for its sound, without a screen: see {@link #heardAlone}. */
    private boolean heardAlone;
    /** The player ran out of data and waits for more. */
    private boolean stalled;
    /** The video is kept from starting, whatever else is there: see {@link #hold}. */
    private boolean held;
    /** The video is read as loaded whole once ready: see {@link #readAsLoaded}. */
    private boolean readsLoaded;
    /** The player found pictures in what it loaded. */
    private boolean pictured;
    /** A track was read without decoding it; preparation confirms the kind of content. */
    private boolean videoTrackKnown;
    private PlaybackStatus over;
    private PlaybackStatus told;

    /** @param rate the speed the sender starts at: 0 loads and waits, more plays */
    public PlayerProgress(double rate) {
        wantedRate = rate;
    }

    /**
     * Keeps the video as one that still loads, and its player still, until
     * {@link #release}, however fast it loads: the sender is told "loading", and reads a
     * video that is not ready and has no length yet, exactly as while a slow one loads.
     * A video a web page hands over starts held: the page of an iPhone did not run its
     * clock for a file that was ready at once. Which, how long, and why, is the rule of
     * {@link StartHold}.
     */
    public void hold() { held = true; }

    /** The time a held video was kept still is over. */
    public void release() { held = false; }

    /**
     * Reads the video as loaded whole from the moment it is ready, whatever its player
     * says of what it has loaded. Off unless a trial asks for it: it is the arm that
     * tells two explanations of the iPhone's clock apart. A video held on "loading"
     * ({@link #hold}) differs in two things from one that is not, at the first reading
     * that finds it ready: it comes out of a loading that lasted, and its player has had
     * the time to say that all of it is loaded. Measured with a file of 45 s: "at 0.461 s,
     * loaded to 45.000 s" after a hold of 1.5 s, "at 0.865 s, loaded to 0.865 s" without.
     * This gives the second without the first, but only to a video that is not held, and
     * a video of a web page is held as a rule: the trial must ask for a hold of 0 with it
     * ({@link StartHold#millis}). The video is then read "loaded to 45.000 s" at that
     * reading without having been held: a clock that then runs wanted the loaded range,
     * one that runs only when the video is held as well wanted the wait.
     */
    public void readAsLoaded() { readsLoaded = true; }

    /**
     * The sender sets the speed: 0 pauses. A sender that makes the video move decides
     * for itself, whatever paused it; one that says 0 of a video paused for a moment
     * ({@link #focusLost}) only says back what it was told, and the video still goes on
     * by itself when the moment is over.
     */
    public void rate(double rate) {
        if (rate > 0) pausedForAMoment = false;
        wantedRate = rate;
    }

    /**
     * The viewer pressed play/pause on the remote of the receiver: a video that moves
     * pauses, a paused one goes on at the speed it had. The sender hears of it as of any
     * change, and its own controls follow.
     */
    public void togglePause() {
        pausedForAMoment = false;
        if (wantedRate > 0) halt(); else goOn();
    }

    /**
     * An order of the viewer that pauses or goes on; any other changes nothing here. A
     * key to pause does nothing to a video that is paused, a key to play nothing to
     * one that moves; either is the viewer deciding, whatever paused the video before.
     */
    public void viewer(ViewerCommand order) {
        if (order == ViewerCommand.PLAY_PAUSE) {
            togglePause();
        } else if (order == ViewerCommand.PLAY) {
            pausedForAMoment = false;
            goOn();
        } else if (order == ViewerCommand.PAUSE) {
            pausedForAMoment = false;
            halt();
        }
    }

    /**
     * Another app took the audio focus for a moment: a moving video pauses until
     * {@link #focusBack}, unless its viewer or sender decides meanwhile. A video
     * already paused stays as it was. A permanent loss ends the player in Presence.
     */
    public void focusLost() {
        boolean pausedByThis = wantedRate > 0 || pausedForAMoment;
        halt();
        pausedForAMoment = pausedByThis;
    }

    /** The audio focus is back: a video that was paused for that moment goes on. */
    public void focusBack() {
        if (!pausedForAMoment) return;
        pausedForAMoment = false;
        goOn();
    }

    private void halt() {
        if (wantedRate <= 0) return;
        resumeRate = wantedRate;
        wantedRate = 0;
    }

    private void goOn() {
        if (wantedRate <= 0) wantedRate = resumeRate;
    }

    public double wantedRate() { return wantedRate; }

    /**
     * True for a video that plays, or loads to play: neither its viewer, its sender nor the
     * audio focus paused it, and it is not over. Whether it is heard yet or not.
     */
    public boolean goesOn() { return over == null && wantedRate > 0; }

    /**
     * The player loaded the video.
     *
     * @param movesToStart it was told to move to a start position, and will report when there
     */
    public void prepared(boolean movesToStart) {
        prepared = true;
        pictured |= videoTrackKnown;
        startPending = movesToStart;
    }

    /** The player stands at the start position. */
    public void startReached() { startPending = false; }

    /** A screen shows what the player draws, or stopped showing it. */
    public void onScreen(boolean shown) {
        onScreen = shown;
        seen |= shown;
    }

    /**
     * The host shows a sound without pictures elsewhere than on a screen of the player, in
     * a card laid over the other apps, or no longer. Such a sound needs no screen: it
     * plays, pauses and is told to its sender as if a screen showed it. A video does, and
     * so does what turns out to have pictures after all.
     */
    public void shownElsewhere(boolean shown) { elsewhere = shown; }

    /**
     * A video plays on for its sound, without a screen, or no longer: the clip of a track
     * over the music of its sender, whose viewer went elsewhere. It plays, pauses and is
     * told to its sender as if a screen showed it. Raised before its screen goes, and
     * lowered once a screen shows it again: the player never stands still in between.
     */
    public void heardAlone(boolean heard) { heardAlone = heard; }

    /** A clip heard alone gives up its video decoder until its surface comes back. */
    public boolean picturesNeeded() { return !heardAlone; }

    /**
     * A screen shows what the player draws, or nothing needs to: see {@link #shownElsewhere}
     * and {@link #heardAlone}.
     */
    private boolean shown() { return onScreen || heardAlone || (elsewhere && soundOnly()); }

    public void stalled(boolean waitsForData) { stalled = waitsForData; }

    /** The player told the size of the pictures: what it plays has some. */
    public void pictureSized() { pictured = true; }

    /** Metadata alone must not open a clip's screen over music before preparation. */
    public void knownVideoTrack() {
        videoTrackKnown = true;
        if (prepared) pictured = true;
    }

    /** The player found pictures in what it loaded: what it plays is no sound alone. */
    public boolean pictured() { return pictured; }

    /**
     * True for what is loaded, no longer held, and has no picture: a sound, which an
     * iPhone hands over by its address like a video when a page of Safari plays it. Its
     * screen is black for as long as it lasts unless the screen is told to say what it
     * is. While it is held ({@link #hold}) nothing is heard, and the screen must not say
     * that a sound plays: it is black as for anything that still loads. A player may
     * learn of its pictures after it loaded, and this then turns false.
     */
    public boolean soundOnly() { return prepared && !held && !pictured && over == null; }

    /** The video reached its end. Nothing changes the status afterwards. */
    public void ended() { if (over == null) over = PlaybackStatus.ENDED; }

    /** The video cannot be played. Nothing changes the status afterwards. */
    public void failed() { if (over == null) over = PlaybackStatus.FAILED; }

    /**
     * The time a video is given to load has run out. An address that never answers would
     * otherwise keep its sender on "loading" and a black screen lit for as long as the
     * player cares to wait, which for a server that accepts the connection and says
     * nothing is for ever.
     *
     * @return true when the video is given up for it, which makes it failed: it had not
     *         loaded. A video that loaded in time is left alone, whatever it still waits
     *         for, and so is one that is over already.
     */
    public boolean loadTimedOut() {
        if (prepared || over != null) return false;
        over = PlaybackStatus.FAILED;
        return true;
    }

    public boolean isPrepared() { return prepared; }

    /**
     * True once the sender reads the video as ready: loaded, standing where it starts,
     * held no longer and not over. Until then it still loads for its sender, which
     * reads its start position, and nothing but its sender moves it.
     */
    public boolean isReady() { return prepared && !startPending && !held && over == null; }

    /**
     * A sound in its card can be heard, or was explicitly paused so no sound is expected.
     * A focus pause still awaits its sound: reclaiming focus may release that pause, but
     * must not end arrival while the player still waits for data.
     */
    public boolean readyToPresentSound() {
        return isReady() && (!stalled || (wantedRate <= 0 && !pausedForAMoment));
    }

    /** A temporary focus pause still awaits playback, even when all data is ready. */
    public boolean pausedForFocus() { return pausedForAMoment; }

    public boolean isOver() { return over != null; }

    /** True when the player must be running now; false when it must stand still. */
    public boolean shouldRun() {
        return over == null && prepared && !startPending && shown() && !held
                && wantedRate > 0;
    }

    public PlaybackStatus status() {
        if (over != null) return over;
        if (!prepared || startPending || held) return PlaybackStatus.LOADING;
        // Without a screen a video loads, unless it is paused and was seen already.
        if (!shown() && !(seen && wantedRate <= 0)) return PlaybackStatus.LOADING;
        if (wantedRate <= 0) return PlaybackStatus.PAUSED;
        return stalled ? PlaybackStatus.LOADING : PlaybackStatus.PLAYING;
    }

    /**
     * The status to tell the sender now, or null when it was told this one last: a sender
     * hears of each change once, except that of a screen that goes away under a video.
     */
    public PlaybackStatus changedStatus() {
        PlaybackStatus now = status();
        // A screen that goes away is followed at once by the end of the video, when the
        // viewer left, or by another screen: the sender is not told "loading" for the gap.
        if (told != null && over == null && !shown()) return null;
        if (now == told) return null;
        told = now;
        return now;
    }

    public PlaybackState state(long positionMs, long durationMs, int bufferedPercent) {
        return state(positionMs, durationMs, bufferedPercent, wantedRate);
    }

    /**
     * The state the sender reads about once a second.
     *
     * @param positionMs where the player is
     * @param durationMs the length of the video, or 0 or less when the player knows none
     * @param bufferedPercent how much of the duration is loaded, counted from its beginning,
     *        as the player last said; 0 before it said anything
     * @param appliedRate the last speed accepted by the player
     */
    PlaybackState state(long positionMs, long durationMs, int bufferedPercent, double appliedRate) {
        PlaybackStatus status = status();
        // A held video still loads for its sender, in what it reads as in what it is
        // told: not ready, and of no length yet.
        boolean ready = isReady();
        double duration = durationMs > 0 && !held ? durationMs / 1000.0 : 0;
        int percent = ready && readsLoaded ? 100
                : Math.max(0, Math.min(100, bufferedPercent));
        double position = Math.max(0, positionMs) / 1000.0;
        PlaybackState.Builder state = PlaybackState.builder()
                .duration(duration)
                .position(position)
                .rate(status == PlaybackStatus.PLAYING ? appliedRate : 0)
                .readyToPlay(ready)
                .buffer(status == PlaybackStatus.LOADING, percent >= 100, ready && !stalled);
        if (ready && duration > 0) {
            // What was played is loaded. The player says how much it has loaded only a
            // second or so after it started, and says 0 until then: a sender that reads
            // the state one second after it asked for a file loaded in 0.1 s found a video
            // playing at 0.8 s of which nothing was loaded.
            double loaded = Math.max(duration * percent / 100, Math.min(position, duration));
            state.loaded(0, loaded).seekable(0, duration);
        }
        return state.build();
    }
}
