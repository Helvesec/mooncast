package tv.mooncast.receiver.music;

import java.util.function.Supplier;
import java.util.function.LongSupplier;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.playback.AudioPosition;
import tv.mooncast.receiver.playback.SeekOutputGain;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.airplay.TrackProgress;

/**
 * What the sender of a session said of what it plays: its own name, the track, its cover,
 * and where the track is ({@link TrackClock}). Kept for {@link NowPlaying}, which says
 * when it is told and forgotten. Knows nothing of Android; used from the main thread only.
 * {@code A} is the cover as the screen draws it.
 */
final class SaidTrack<A> {
    /** Runs a task on the main thread after a delay. */
    interface Later {
        void after(Runnable task, long delayMs);
    }

    /** How long the cover shown outlives a "no cover" of its sender: see {@link #artwork}. */
    static final long NO_COVER_KEPT_MS = SaidArtwork.SETTLE_MS;

    private final Later later;
    /** Told when the visible cover or the trust in the announced track changes. */
    private final Runnable changed;
    private String senderName = "";
    private TrackInfo track;
    /** The stream's explicit pause; kept after closure and across new track metadata. */
    private boolean paused;
    private boolean aimPaused;
    private boolean commandStateKnown;
    /** A state received with no stream open belongs to the next opening. */
    private boolean stateBeforeOpening;
    private final HeldPause held = new HeldPause();
    /** What the viewer's next toggle reads until the sender answers the last order. */
    private final OrderedState ordered = new OrderedState();
    /** A play accepted with no stream waits for the output, across its next opening. */
    private final ResumingSound resuming;
    /**
     * The stream closed and none followed it while the session went on: the track is paused,
     * whatever its sender said last, until a stream opens ({@link #holdClosedStream}).
     */
    private boolean closedStream;
    /** Kept until a position belongs to the announced track, or the session ends. */
    private boolean mismatched;
    private final SaidArtwork<A> artwork;
    private final ArtworkArrival artworkArrival;
    private final TrackClock clock;
    private final TrackTimes times;
    private final TrackChecks checks;
    private final LongSupplier now;
    private boolean soundOpen;
    private TrackProgress sheetAnchor;
    private TrackProgress aimReport;
    private final BarAim aim;

    SaidTrack(Later later, Runnable changed) { this(later, changed, () -> null); }

    SaidTrack(Later later, Runnable changed, Supplier<AudioPosition.Snapshot> position) {
        this(later, changed, position, System::nanoTime);
    }

    SaidTrack(Later later, Runnable changed, Supplier<AudioPosition.Snapshot> position,
            LongSupplier now) {
        this(later, changed, position, now, null, () -> true);
    }

    SaidTrack(Later later, Runnable changed, Supplier<AudioPosition.Snapshot> position,
            LongSupplier now, MusicHost host, java.util.function.BooleanSupplier presented) {
        this.now = now;
        resuming = new ResumingSound(position);
        clock = new TrackClock(position);
        times = new TrackTimes(clock);
        this.later = later;
        this.changed = changed;
        artwork = new SaidArtwork<>(later, now, changed);
        artworkArrival = new ArtworkArrival(later, now, changed);
        checks = new TrackChecks(later, now, () -> tick(now.getAsLong(), soundOpen));
        aim = new BarAim(new BarAim.Host() {
            public boolean enabled() { return host != null && presented.getAsBoolean()
                    && host.musicDeviceAwake(); }
            public tv.mooncast.receiver.playback.SeekOutputGain seekOutputGain() { return host == null ? null : host.seekOutputGain(); }
            public long nowMs() { return now.getAsLong() / 1_000_000; }
            public long positionMs() { return clock.positionMs(); }
            public long durationMs() { return clock.durationMs(); }
            public Object progressToken() { return aimReport; }
            public boolean reportApplied(Object token) {
                return token != null && clock.report() == token;
            }
            public boolean timesShown() { return SaidTrack.this.timesShown(); }
            public boolean paused() { return knownPaused(); }
            public boolean senderPaused() { return aimPaused; }
            public void later(Runnable task, long delay) { later.after(task, delay); }
            public void changed() { changed.run(); }
            public void send(MusicCommand command,
                    java.util.function.Consumer<MusicCommand.Result> completed) {
                // Eligibility was checked at the press. Losing the presentation ends the
                // gesture and must still send its final aim; session end cancels it via forget.
                if (host != null) host.musicCommand(command, completed);
                else completed.accept(MusicCommand.Result.CLOSED);
            }
            public void accepted(MusicCommand command) {
                SaidTrack.this.accepted(command, now.getAsLong());
                if (host != null) host.musicMoveConfirmed(command);
            }
            public void log(String line) { if (host != null) host.musicAimLog(line); }
        });
    }

    void sender(String sender) {
        senderName = TrackInfo.clean(sender);
        artworkArrival.opened();
    }

    String senderName() { return senderName; }

    void track(TrackInfo told, long nowNs) {
        aim.track(told == null ? "" : told.title, 0);
        artwork.track(told);
        track = told;
        artworkArrival.track(told, nowNs, hasCover());
        sheetAnchor = times.track(told, nowNs) && times.shows(clock.pendingReport())
                ? clock.pendingReport() : null;
        schedule();
    }

    void videoStarted(boolean follows) { times.videoStarted(follows); }

    boolean timesShown() {
        return !mismatched && times.shows(clock.report()) && clock.durationMs() > 0;
    }

    boolean timesExpected() { return !mismatched && times.expectsTimes(); }

    void tick(long nowNs, boolean sound) {
        boolean resumed = resuming.heard();
        if (resumed) aim.pausedChanged();
        boolean shown = timesShown();
        boolean expected = timesExpected();
        TrackProgress applied = clock.report();
        times.tick(nowNs);
        clock.tick(nowNs, sound);
        if (resumed || shown != timesShown() || expected != timesExpected()
                || applied != clock.report()) {
            changed.run();
        }
        schedule();
    }

    /** Never null; empty texts when the sender said nothing of its track. */
    TrackInfo track() {
        return mismatched || track == null ? new TrackInfo("", "", "") : track;
    }

    /** Cover ownership follows the announced identity, including pre-sheet artwork. */
    void artwork(A cover) {
        artwork.set(cover);
        if (cover == null) artworkArrival.missing();
        else artworkArrival.received(hasCover());
    }

    A artwork() { return mismatched ? null : artwork.get(); }

    boolean artworkWaiting() { return !hasCover() && artworkArrival.waiting(); }

    private boolean hasCover() {
        return !mismatched && track != null
                && (!track.title.isEmpty() || !track.artist.isEmpty()) && artwork.get() != null;
    }

    /** Lets go of the cover, and returns it: null when there was none. */
    A forgetArtwork() { return artwork.forget(); }

    void progress(TrackProgress told, long nowNs) { progress(told, nowNs, null); }

    void progress(TrackProgress told, long nowNs, SeekOutputGain.Anchor anchor) {
        if (told == null) return;
        sheetAnchor = null;
        boolean before = mismatched;
        boolean shown = timesShown();
        boolean expected = timesExpected();
        if (told.range == TrackProgress.Range.MISMATCH) mismatched = true;
        else if (told.range == TrackProgress.Range.IN_TRACK) mismatched = false;
        boolean local = told.sampleRate == 0 && told.streamTimestamp < 0;
        if (!local) aim.track(track == null ? "" : track.title, told.durationMs);
        times.progress(told, nowNs);
        if (!local) {
            aimReport = told;
            aim.progress(told.positionMs, anchor);
        }
        schedule();
        if (before != mismatched || shown != timesShown() || expected != timesExpected()) {
            changed.run();
        }
    }

    TrackClock clock() { return clock; }
    BarAim barAim() { return aim; }

    /** The new stream owns its state; an accepted resume still awaits its played samples. */
    void soundOpened() {
        resuming.opened(!soundOpen && pauseSaid(), now.getAsLong());
        soundOpen = true;
        held.soundOpened();
        ordered.forget();
        closedStream = false;
        if (!stateBeforeOpening) { paused = false; commandStateKnown = false; }
        stateBeforeOpening = false;
        aimPaused = paused;
        clock.soundOpened();
        aim.streamOpened();
        schedule();
    }

    /** The closing stream keeps its pause; a later state may describe the next stream. */
    void soundClosed() {
        resuming.closed();
        soundOpen = false;
        aimPaused = true;
        aim.pausedChanged();
        ordered.forget();
        stateBeforeOpening = false;
        clock.soundClosed();
        sheetAnchor = null;
        schedule();
    }

    /** The sender accepted the viewer's order: {@link HeldPause} says what answers it. */
    void accepted(MusicCommand command, long nowNs) {
        resuming.accepted(command, nowNs, pauseSaid(), soundOpen);
        held.accepted(command, nowNs);
        ordered.accepted(command, nowNs);
        if (command == MusicCommand.PLAY) aimPaused = false;
        aim.pausedChanged();
    }

    /**
     * Records the player's state and returns true only when a known track's pause ends. A
     * "playing" that contradicts a pause held by {@link HeldPause} is not taken.
     */
    boolean state(TrackPlaybackState state, long nowNs, boolean soundOpen) {
        if (!held.takes(state, nowNs, soundOpen)) return false;
        ordered.said(state);
        if (!soundOpen) stateBeforeOpening = true;
        commandStateKnown = true;
        boolean resumed = knownPaused() && !closedStream && state == TrackPlaybackState.PLAYING;
        paused = state != TrackPlaybackState.PLAYING;
        aimPaused = paused;
        TrackProgress own = clock.pendingReport() == sheetAnchor ? sheetAnchor : null;
        sheetAnchor = null;
        clock.state(state, nowNs, soundOpen);
        // The state carried by a new sheet must not erase the report it has just claimed.
        if (own != null && state != TrackPlaybackState.PLAYING) clock.told(own, nowNs);
        aim.pausedChanged();
        schedule();
        return resumed;
    }

    private void schedule() {
        long anchor = soundOpen && !timesShown() ? clock.deadlineNs(now.getAsLong())
                : Long.MAX_VALUE;
        checks.at(Math.min(times.deadlineNs(), anchor));
    }

    /** A title or an artist identifies a paused track; an album alone still shows "?". */
    boolean knownPaused() {
        return (paused || closedStream || resuming.waiting()) && identified();
    }

    private boolean identified() {
        return !mismatched && track != null && (!track.title.isEmpty() || !track.artist.isEmpty());
    }

    /**
     * The stream of an identified track closed, and neither a stream nor a video followed it
     * while the session went on: the track is paused from now on, and the next play/pause asks
     * to play. An iPhone that pauses Spotify says "paused", then "playing" within 84 ms, and
     * closes the stream two seconds later; one that stops playing here ends its session within
     * half a second of the stream. Nothing else tells a pause from a queue that ended or an app
     * closed on the phone: they stay paused too, until a stream opens or the session ends.
     *
     * @return whether the track is held paused
     */
    boolean holdClosedStream() {
        closedStream = !soundOpen && identified();
        aim.pausedChanged();
        return closedStream;
    }

    /** A video of the sender takes over: a pause held by {@link #holdClosedStream} is over. */
    boolean dropClosedStream() {
        boolean was = closedStream;
        closedStream = false;
        return was;
    }

    boolean pauseSaid() { return paused || closedStream; }

    /**
     * The order the viewer's play/pause sends now: the opposite of what the last accepted
     * order asked for while the sender has not answered it ({@link OrderedState}), else of
     * what the sender said.
     *
     * @param awaitsStream the stream closed, and the music is shown paused until one follows
     */
    MusicCommand toggle(boolean awaitsStream, long nowNs) {
        if (resuming.waiting()) return MusicCommand.PLAY;
        MusicCommand next = ordered.toggle(nowNs);
        if (next != null) return next;
        if (pauseSaid() || awaitsStream) return MusicCommand.PLAY;
        return commandStateKnown ? MusicCommand.PAUSE : MusicCommand.PLAY_PAUSE;
    }

    /** The session is over: nothing it said stays. */
    void forget() {
        aim.forget();
        senderName = "";
        track = null;
        paused = aimPaused = false;
        commandStateKnown = false;
        stateBeforeOpening = false;
        held.forget();
        ordered.forget();
        resuming.forget();
        closedStream = false;
        mismatched = false;
        soundOpen = false;
        checks.cancel();
        sheetAnchor = aimReport = null;
        artwork.clear();
        artworkArrival.forget();
        times.forget();
        clock.forget();
    }
}
