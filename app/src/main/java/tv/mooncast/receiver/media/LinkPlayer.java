package tv.mooncast.receiver.media;

import android.view.SurfaceHolder;
import java.io.IOException;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.LongUnaryOperator;
import tv.mooncast.receiver.airplay.PlaybackListener;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.PlaybackState;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderResources;

/**
 * One video played from its address by a {@link PlayerEngine}. The next video gets a
 * player of its own, so late reports from the old one cannot be mistaken for its news.
 *
 * <p>The player fetches over HTTP, directly or through {@link SenderRelay} when only the
 * sender can read the address or its playlists. {@link PlayerProgress} interprets the engine's
 * reports, and {@link PatientPlayer} keeps a loaded video through network loss.
 *
 * <p>Used from the main thread only, where the player also reports.
 */
final class LinkPlayer implements PlatformPlayer.Reports, PlayerRelay.Player {
    interface Host {
        void onVideoSize(LinkPlayer player, int width, int height);

        /** Something a sender may read has changed. */
        void onPlayerChanged(LinkPlayer player);

        /** The video ended or failed; the player is released. */
        void onPlayerOver(LinkPlayer player);

        /** How many times the sender has read the video of this player as still loading. */
        int loadingReads(LinkPlayer player);
    }

    private final PlaybackRequest request;
    private final PlaybackListener listener;
    private final Host host;
    private final ReceiverLog log;
    private final MainThread main;
    private final PlatformPlayer.Factory players;
    private final PlayerProgress progress;
    private final PendingStart start;
    private final PlayerSound sound;
    private final OverlayRules overlays;
    /** The relay of the video, when the player cannot fetch it by itself. */
    private final PlayerRelay relay;
    private final long openedAtMs;
    private final Runnable startSeekExpired = this::onStartSeekExpired;
    private final Runnable loadExpired = this::onLoadExpired;
    private final Runnable holdExpired = this::onHoldExpired;
    /** How long the video is kept on "loading" however fast it loads: see {@link StartHold}. */
    private final long holdMs;
    private PatientPlayer player;
    /** Why the video failed, once it has; null for one that plays, was stopped or ended. */
    private FailureCause failure;

    /** True while {@link #player} was given nothing to load. */
    private boolean nothingLoaded = true;

    /** The screen last given, for the player that replaces one that broke. */
    private SurfaceHolder display;
    private boolean running;
    private boolean released;
    private boolean pictureSeen;
    /** A card was chosen; its sound may still be held before it can be heard. */
    private boolean shownInCard;
    private final PlayerPresentation presentation;
    private boolean pausedBetweenClips;
    /** A fresh player plays at 1, and gets a speed of its own. */
    private PlayerSpeed speed = new PlayerSpeed();
    private long durationMs = -1;
    private int bufferedPercent;
    private int videoWidth;
    private int videoHeight;
    /** The title the media carries, or null. */
    private String title;

    LinkPlayer(PlaybackRequest request, PlaybackListener listener, Host host,
            MainThread main, PlatformPlayer.Factory players, ReceiverLog log,
            Trial trial, SenderResources sender, Relays relays) {
        this.request = request;
        this.listener = listener;
        this.host = host;
        this.main = main;
        this.players = players;
        this.log = log;
        this.openedAtMs = main.nowMs();
        this.progress = new PlayerProgress(request.rate);
        this.presentation = new PlayerPresentation(progress, () -> released,
                () -> shownInCard || !progress.picturesNeeded());
        this.start = new PendingStart(request.startSeconds, request.startFraction);
        this.sound = new PlayerSound(request.parameters);
        this.holdMs = StartHold.millis(trial.startHoldMs(), request);
        this.overlays = new OverlayRules(trial.pausedAwakeMs());
        if (trial.readsAsLoaded()) progress.readAsLoaded();
        this.relay = new PlayerRelay(request, sender, relays, main, log, this);
    }

    /**
     * Starts loading. The video plays once it is loaded, {@link #setDisplay} gave a screen
     * and it has been kept on "loading" for long enough: see {@link StartHold}.
     */
    void open() { open(false); }

    /** A viewer order retained between clips takes effect before loading can play sound. */
    void initially(ViewerCommand order) {
        progress.viewer(order);
        pausedBetweenClips = order == ViewerCommand.PAUSE;
    }

    /** Starts a following clip already heard alone, without allocating a video decoder. */
    void open(boolean heardAlone) {
        progress.heardAlone(heardAlone);
        player = new PatientPlayer(players, this, main, log);
        if (holdMs > 0) {
            progress.hold();
            main.postDelayed(holdExpired, holdMs);
        }
        report();
        try {
            float volume = sound.gain();
            if (volume < 1) log.info("Player: starts at volume " + volume);
            player.setVolume(volume);
            player.setPicturesNeeded(progress.picturesNeeded());
            // The time to load counts from here, whoever the video is read through.
            main.postDelayed(loadExpired, LoadLimits.LOAD_MS);
            if (!request.readBySender()) {
                nothingLoaded = false;
                player.load(request.location);
                relay.lookLater();
            } else if (!relay.asksSender()) {
                fail(FailureCause.OTHER,
                        "only its sender reads its address, and nothing can ask the sender", null);
            } else {
                relay.open();
            }
        } catch (IOException | RuntimeException refused) {
            fail(FailureCause.OTHER, "the player refused the address", refused);
        }
    }

    /** Loads the video from the relay, in a new player when the one before tried by itself. */
    @Override public void loadFromRelay(String localAddress, boolean looked)
            throws IOException {
        if (looked && !nothingLoaded) freshPlayer();
        nothingLoaded = false;
        log.info("Player: loading through the relay, "
                + (main.nowMs() - openedAtMs) + " ms after the request");
        player.load(localAddress);
    }

    @Override public boolean prepared() { return progress.isPrepared(); }

    @Override public boolean keepsThrough(FailureCause cause, String why) {
        return player.keepsThrough(cause, why);
    }

    /** Replaces the player by one that has its sound and its screen, and nothing loaded. */
    @Override public void freshPlayer() {
        player.release();
        running = false;
        speed = new PlayerSpeed();
        nothingLoaded = true;
        player = new PatientPlayer(players, this, main, log);
        player.setVolume(sound.gain());
        player.setPicturesNeeded(progress.picturesNeeded());
        if (display != null) player.setDisplay(display);
    }

    /** Gives the screen to draw on, or takes it away with null before its surface is gone. */
    void setDisplay(SurfaceHolder holder) {
        if (released) return;
        display = holder;
        try {
            player.setDisplay(holder);
        } catch (RuntimeException refused) {
            fail(FailureCause.OTHER, "the player refused the screen", refused);
            return;
        }
        progress.onScreen(holder != null);
        apply();
        presentedOnScreen();
    }

    void whenReadyToPlay(Consumer<Boolean> ready) { presentation.whenReadyToPlay(ready); }

    void whenPresented(Runnable shown) { presentation.whenPresented(shown); }

    private void presentedOnScreen() {
        if (!released && !shownInCard && display != null && progress.isPrepared()) presented();
    }

    void presented() { presentation.presented(); }

    /** A sound without pictures is shown in its card, or no longer: {@link PlayerProgress#shownElsewhere}. */
    void shownElsewhere(boolean shown) {
        if (released) return;
        shownInCard = shown;
        progress.shownElsewhere(shown);
        apply();
    }

    /** Plays on for its sound without a screen, or no longer: {@link PlayerProgress#heardAlone}. */
    void heardAlone(boolean heard) {
        if (released) return;
        progress.heardAlone(heard);
        apply();
    }

    /**
     * Moves to a position, or keeps it as the start of a video that still loads. Either
     * way {@link #state} gives that position from now on, and the caller passes it on.
     * A video its player does not move in ({@link Moves}) stays where it is, unless it
     * is its beginning that is asked for, which every player can go back to.
     */
    void seek(double positionSeconds) {
        if (released) return;
        long position = Math.round(positionSeconds * 1000);
        if (!progress.isPrepared()) {
            start.moveTo(position);
            log.info("Player: will start at " + seconds(position) + " s");
            return;
        }
        if (position > 0 && !Moves.possible(player)) {
            log.info("Player: asked to move to " + seconds(position) + " s of a video its "
                    + "player does not move in; it stays at " + seconds(position()) + " s");
            return;
        }
        if (durationMs > 0) position = Math.min(position, durationMs);
        try {
            player.seekTo(position);
        } catch (RuntimeException refused) {
            fail(FailureCause.OTHER, "the player refused to move", refused);
            return;
        }
        overlays.moved(main.nowMs());
        log.info("Player: moves to " + seconds(position) + " s");
    }

    void rate(double rate) {
        if (released) return;
        if (pausedBetweenClips && rate > 0) {
            log.info("Player: sender rate " + rate + " cancels the pause kept between clips, "
                    + (main.nowMs() - openedAtMs) + " ms after play (prepared="
                    + progress.isPrepared() + ")");
            pausedBetweenClips = false;
        }
        progress.rate(rate);
        apply();
    }

    /** The sender changes what is heard of the video, loaded or not: see {@link PlayerSound}. */
    void heard(PlayerSound.Change change) {
        if (released) return;
        String said = change.on(sound);
        float volume = sound.gain();
        try {
            player.setVolume(volume);
        } catch (RuntimeException refused) {
            fail(FailureCause.OTHER, "the player refused the volume", refused);
            return;
        }
        log.info("Player: " + said + ", volume " + volume);
    }

    void chooseSpeed(float rate) {
        if (!speedAvailable() || !VideoSpeeds.OPTIONS.contains(rate)) return;
        speed.choose(rate);
        overlays.raised(main.nowMs());
        apply();
    }

    private boolean speedAvailable() {
        return !released && durationMs > 0 && progress.isReady() && progress.pictured()
                && !player.isLive();
    }

    /** Viewer orders; held jumps share the music bar's rhythm. */
    void viewer(ViewerCommand order) { viewer(order, 0); }
    void viewer(ViewerCommand order, long heldMs) {
        if (released) return;
        boolean forward = order == ViewerCommand.FORWARD;
        if (order.jumps()) move(from -> Moves.jump(player, forward, from, durationMs > 0,
                SeekRhythm.stepMs(heldMs, durationMs)));
        else if (!order.hud()) {
            pausedBetweenClips = false;
            progress.viewer(order);
        }
        overlays.asked(order, main.nowMs());
        // The player may have refused a move, and the video be over.
        if (!released) apply();
    }

    /**
     * The viewer touched the bar of the HUD so far along it, in thousandths
     * ({@link HudTouch}): the video moves there as for a jump, which is {@link #move}.
     */
    void viewerAt(int thousandths) {
        if (released) return;
        move(from -> Moves.at(player, thousandths, from, durationMs));
        if (!released) apply();
    }

    /** The audio focus went away for a moment or came back: {@link PlayerProgress#focusLost}. */
    void focus(boolean lost) {
        if (released) return;
        if (lost) progress.focusLost(); else progress.focusBack();
        if (player != null) apply();
    }

    /**
     * Moves the video from where it stands to where {@code to} says: a jump, within what
     * there is to move in ({@link Jumps}), or a touch of the bar. The HUD comes up even
     * for a move that goes nowhere: the viewer who asked sees where the video stands. A
     * video its sender still reads as loading takes no move and shows no HUD.
     */
    private void move(LongUnaryOperator to) {
        if (!progress.isReady()) return;
        long from = position();
        long target = to.applyAsLong(from);
        overlays.moved(main.nowMs());
        if (target != from) seek(target / 1000.0);
    }

    /** Gives the video up for a reason of the host, such as a screen that never opened. */
    void abandon(String why) {
        if (!released) fail(FailureCause.OTHER, why, null);
    }

    /** Stops and frees the player; the sender is told nothing more of this video. */
    void release() {
        if (released) return;
        PlayerNews.sayDroppedUnsaid(player, log, this::measures);
        released = true;
        main.removeCallbacks(loadExpired);
        main.removeCallbacks(startSeekExpired);
        main.removeCallbacks(holdExpired);
        relay.close();
        try {
            player.release();
        } catch (RuntimeException ignored) {
            // Releasing is best effort: the player is not used again either way.
        }
    }

    /**
     * True once the video is loaded, held no longer, and turned out to be a sound without
     * pictures.
     */
    boolean soundOnly() {
        return !released && progress.soundOnly();
    }

    /** Preparation identifies a sound before the sender's start hold allows it to play. */
    boolean preparedSoundOnly() {
        return !released && progress.isPrepared() && !progress.pictured() && !progress.isOver();
    }

    /** True once the player found pictures in what it loaded, whatever else it knows. */
    boolean hasPictures() { return !released && progress.pictured(); }

    /** True once the player said that it drew the first picture of the video. */
    boolean pictureDrawn() { return pictureSeen; }

    /** The device that handed the video over, or null. */
    String senderDevice() { return request.senderDevice; }

    boolean hasRequestedHud() { return overlays.hasRequestedHud(); }

    /** True while the video plays, or loads to play: see {@link PlayerProgress#goesOn}. */
    boolean goesOn() { return !released && progress.goesOn(); }

    PlaybackState state() {
        if (released) return PlaybackState.NOT_READY;
        return progress.state(position(), durationMs, bufferedPercent, speed.current());
    }

    /** What is laid over the video on its screen now: see {@link OverlayRules}. */
    Overlay overlay() {
        return overlays.awaiting(player.awaitsNetwork()).at(main.nowMs(), progress.status(),
                position(), durationMs, title, progress.soundOnly())
                .withSpeed(speedAvailable() ? speed.selection() : 0);
    }

    /** The existing sound face, even when the underlying track also has pictures. */
    Overlay soundOverlay() {
        return overlay().asSound(position(), durationMs, progress.isPrepared(), progress.wantedRate() <= 0);
    }

    /** What the device is told of the video beside its screen: see {@link Presence}. */
    SessionFacts facts() {
        return new SessionFacts(progress.status(), position(), durationMs,
                speed.current(), title, progress.isPrepared() && Moves.possible(player));
    }

    /** Why the video failed, for its screen; null for one that did not. */
    FailureCause failure() { return failure; }

    /** One line of measures for the log of a trial. */
    String measures() {
        return "state=" + progress.status() + " position=" + seconds(position())
                + " s duration=" + (durationMs > 0 ? seconds(durationMs) + " s" : "unknown")
                + " video=" + videoWidth + "x" + videoHeight + " buffered=" + bufferedPercent
                + "% screen=" + (pictureSeen ? "drawn"
                        : progress.soundOnly() ? "sound only" : "none yet");
    }

    private long position() {
        if (released) return 0;
        if (!progress.isPrepared()) return start.whileLoading();
        try {
            return player.positionMs();
        } catch (RuntimeException unknown) {
            return 0;
        }
    }

    // ---- Reports of the player ----

    @Override public void onLoaded(long loadedDurationMs, int width, int height) {
        if (released) return;
        main.removeCallbacks(loadExpired);
        durationMs = loadedDurationMs;
        long startMs = start.onceLoaded(durationMs);
        log.info("Player: loaded in " + (main.nowMs() - openedAtMs)
                + " ms, duration " + (durationMs > 0 ? seconds(durationMs) + " s" : "unknown")
                + ", starts at " + seconds(startMs) + " s");
        // The size comes with the loading as a rule; asked here in case its report is late.
        if (width > 0 && height > 0) progress.pictureSized();
        progress.prepared(startMs > 0);
        if (startMs > 0) {
            try {
                player.seekTo(startMs);
                main.postDelayed(startSeekExpired, LoadLimits.START_SEEK_MS);
            } catch (RuntimeException refused) {
                fail(FailureCause.OTHER, "the player refused the start position", refused);
                return;
            }
        }
        apply();
        presentedOnScreen();
    }

    @Override public void onMoved() {
        if (released) return;
        main.removeCallbacks(startSeekExpired);
        progress.startReached();
        apply();
    }

    private void onLoadExpired() {
        if (released || !progress.loadTimedOut()) return;
        log.warn("Player: " + request + " cannot be played: not loaded within "
                + LoadLimits.LOAD_MS / 1000 + " s", null);
        failure = FailureCause.UNREACHABLE;
        finish();
    }

    private void onHoldExpired() {
        if (released) return;
        log.info("Player: held on loading for " + (main.nowMs() - openedAtMs)
                + " ms, read as loading " + host.loadingReads(this)
                + " times by its sender, " + measures());
        progress.release();
        apply();
    }

    private void onStartSeekExpired() {
        if (released) return;
        log.info("Player: no report of the move to the start position; playing from here");
        progress.startReached();
        apply();
    }

    @Override public void onNews(PlayerNews news, String said) {
        if (released) return;
        if (news.endsTheVideo()) {
            // The player would go on with the sound alone, over a black screen, or with
            // the pictures alone, and the sender would believe its video is playing.
            fail(FailureCause.UNSUPPORTED, "its " + (news == PlayerNews.NO_SOUND ? "sound"
                    : "pictures") + " cannot be decoded (" + said + ")", null);
            return;
        }
        if (news == PlayerNews.STALLED) {
            progress.stalled(true);
        } else if (news == PlayerNews.RESUMED) {
            progress.stalled(false);
        } else if (news == PlayerNews.FIRST_PICTURE) {
            pictureSeen = true;
            log.info("Player: first picture drawn "
                    + (main.nowMs() - openedAtMs) + " ms after the request, "
                    + measures());
        } else if (news.logged(said) != null) {
            log.info("Player: " + news.logged(said) + ", " + measures());
        }
        apply();
    }

    @Override public void onBuffered(int percent) {
        bufferedPercent = percent;
    }

    @Override public void onPictureSize(int width, int height) {
        if (released || width <= 0 || height <= 0) return;
        videoWidth = width;
        videoHeight = height;
        progress.pictureSized();
        host.onVideoSize(this, width, height);
        host.onPlayerChanged(this);
    }

    @Override public void onVideoTrack() {
        if (released) return;
        progress.knownVideoTrack();
        host.onPlayerChanged(this);
    }

    @Override public void onTitle(String carried) {
        if (released) return;
        title = carried;
        host.onPlayerChanged(this);
    }

    @Override public void onTracks(HudTracks played) {
        if (released) return;
        overlays.playing(played);
        host.onPlayerChanged(this);
    }

    @Override public void onEnd() {
        if (released || progress.isOver()) return;
        running = false;
        log.info("Player: reached the end, " + measures());
        progress.ended();
        finish();
    }

    @Override public void onError(FailureCause cause, String said) {
        if (released) return;
        if (!relay.look(cause, said)) fail(cause, said, null);
    }

    // ---- Carrying out what the progress decides ----

    /** Starts or halts the player as the progress says, and tells the sender of a change. */
    private void apply() {
        try {
            player.setPicturesNeeded(progress.picturesNeeded());
            boolean run = progress.shouldRun();
            if (run && !running) {
                player.start();
                running = true;
            } else if (!run && running) {
                player.pause();
                running = false;
            }
            if (run) speed.apply(player, progress.wantedRate(), speedAvailable(), log);
        } catch (RuntimeException refused) {
            fail(FailureCause.OTHER, "the player refused to " + (running ? "pause" : "start"),
                    refused);
            return;
        }
        report();
        presentation.afterApply();
    }

    private void report() {
        PlaybackStatus changed = progress.changedStatus();
        if (changed != null) {
            log.info("Player: " + measures());
            listener.onPlaybackStatus(changed);
        }
        host.onPlayerChanged(this);
    }

    @Override public void fail(FailureCause cause, String why, Throwable thrown) {
        log.warn("Player: " + request + " cannot be played: " + why
                + (thrown == null ? "" : " (" + thrown.getClass().getSimpleName() + ")"), null);
        failure = cause;
        progress.failed();
        finish();
    }

    /** Tells the sender the final status, frees the player and tells the host. */
    private void finish() {
        PlaybackStatus last = progress.changedStatus();
        release();
        if (last != null) listener.onPlaybackStatus(last);
        host.onPlayerOver(this);
    }

    private static String seconds(long millis) {
        return String.format(Locale.ROOT, "%.3f", millis / 1000.0);
    }
}
