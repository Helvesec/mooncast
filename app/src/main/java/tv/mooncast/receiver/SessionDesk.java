package tv.mooncast.receiver;

import android.graphics.Bitmap;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SessionInfo;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.media.KeptScreen;
import tv.mooncast.receiver.media.MainThread;
import tv.mooncast.receiver.music.AwaitedSound;
import tv.mooncast.receiver.music.MusicHost;
import tv.mooncast.receiver.music.NowPlaying;
import tv.mooncast.receiver.music.SharedFocus;
import tv.mooncast.receiver.music.SoundFocus;
import tv.mooncast.receiver.playback.AudioPosition;
import tv.mooncast.receiver.playback.SeekOutputGain;
import tv.mooncast.receiver.playback.PlaybackSink;
import tv.mooncast.receiver.playback.VideoPlaybackException;
import tv.mooncast.receiver.playback.VideoRenderer;

/**
 * The session in progress, as the app follows it: what the receiver core and the renderers
 * say of it on their threads is handed to the main thread in the order it came, and there it
 * moves the mirror screen, the music, the audio focus, the silences of the sound, the screen
 * lent to a video of its own sender and the line of the measures. Taken out of
 * {@link ReceiverService}, which was the host of all of them and went past 600 lines.
 *
 * <p>The methods of {@link PlaybackSink.Host} are called on the threads of the receiver core,
 * those of {@link VideoRenderer.Host} on any thread; everything else on the main thread,
 * where the state of the session is kept.
 */
final class SessionDesk implements PlaybackSink.Host, VideoRenderer.Host, ScreenLoan.Host,
        MusicHost, SoundFocus.Sound {
    /** The cards that bring the screens of the session in front; on the main thread. */
    interface Cards {
        void openMirror();

        void openMusic();

        NowPlaying.Screen layMusicCard();
    }

    /** What the session asks of the service that holds it; on the main thread. */
    interface Host {
        default boolean deviceAwake() { return true; }

        /** A session opened, or the one in progress ended. */
        void onSession(boolean open);

        /** Whether the receiver is still of use is to be looked at again. */
        void lookAtLifetime();

        /** The pictures of the session are hidden, or shown again. */
        void picturesHidden(boolean hidden);

        /**
         * Whether the sound of the session is kept from being heard: true as long as one
         * reason remains, whichever it is.
         */
        void soundSilenced(boolean silenced);

        default void soundFocusChanged(SessionInfo target, boolean audible) {}

        /** Another app took playback: end the session and any address media as well. */
        default void onPlaybackTaken(SessionInfo target) { endSession(target); }

        /** Ends this captured session, without affecting one that may replace it. */
        void endSession(SessionInfo target);
    }

    private static final long STATS_INTERVAL_MS = 5_000;

    private final MainThread main;
    private final ReceiverLog log;
    /** The line of the measures of the session. */
    private final Supplier<String> measures;
    /** The number of the video that plays, 0 for none. */
    private final IntSupplier videoPlaying;
    private final VolumeBoard volumes;
    /** Reads the cover of a track; null when it cannot be read. */
    private final TrackArtwork<Bitmap> covers;
    private final Supplier<Cards> cards;
    private final Host host;
    /** What shows the videos and the photos of the senders, and may keep a screen for them. */
    private final KeptScreen.Holder media;
    private final Runnable reportStats = this::reportStats;

    private volatile Supplier<AudioPosition.Snapshot> audioPosition = () -> null;
    private volatile Consumer<MusicCommand> ordersTaken = command -> {};
    private volatile SeekOutputGain seekGain;

    // Main thread only.
    private boolean inSession;
    /** The session in progress, as the receiver core described it; null for none. */
    private SessionInfo session;
    /** The name the sender of the session gave. */
    private String sender;
    private final SessionScreen screens = new SessionScreen();
    private final MediaMusicReturn musicReturn = new MediaMusicReturn();
    /** The screen of a session that only plays sound. */
    private final NowPlaying<Bitmap> music;
    /** Audio focus held by a sound stream or the music presentation waiting for its return. */
    private final SoundFocus focus;
    private final SharedFocus.Part focusOfSession;
    /** Why the sound of the session is not heard: each reason comes and goes by itself. */
    private final SessionSilence silence = new SessionSilence();
    /** The screen of the session, while a video of its own sender covers it. */
    private final ScreenLoan loan;
    /** Whether the sound of the session is on its way, for the cards of the music. */
    private final AwaitedSound awaited = new AwaitedSound(this::later);
    /** The service ends: nothing that was posted runs any more. */
    private boolean ended;

    /**
     * @param measures the line of the measures, written every few seconds of a session and
     *        at its end
     * @param holder what may hold the screen before the music does, and keeps the screen of a
     *        video for what its sender hands over next
     * @param videoPlaying the number of the video that plays, 0 for none
     * @param focusOfSession the part of the audio focus the sound of the session holds
     * @param covers reads the cover of a track, on the thread that brings it
     * @param cards the cards, which are made after this
     */
    SessionDesk(MainThread main, ReceiverLog log, Supplier<String> measures,
            KeptScreen.Holder holder, IntSupplier videoPlaying, VolumeBoard volumes,
            SharedFocus.Part focusOfSession, Function<byte[], Bitmap> covers,
            Supplier<Cards> cards, Host host) {
        this.main = main;
        this.focusOfSession = focusOfSession;
        this.log = log;
        this.measures = measures;
        this.videoPlaying = videoPlaying;
        this.volumes = volumes;
        this.covers = new TrackArtwork<>(covers);
        this.cards = cards;
        this.host = host;
        this.media = holder;
        loan = new ScreenLoan(this, screens, log);
        // The screen of a video is not kept over the mirror screen, which comes back at once.
        holder.picturesUnder(() -> loan.lent() && screens.hasPictures());
        holder.musicUnder(loan::coveredByTheClipOfItsMusic);
        // What shows a video or a photo says itself whether the music may have the screen.
        music = new NowPlaying<>(this, holder);
        holder.sessionUnder(() -> inSession && !sessionOver() && !music.soundOpen());
        holder.sessionConnected(() -> inSession && !sessionOver());
        focus = new SoundFocus(focusOfSession, this);
        focusOfSession.tell(focus);
    }

    @Override public void onAudioPosition(Supplier<AudioPosition.Snapshot> source) {
        audioPosition = source;
    }
    @Override public void onMusicOrders(Consumer<MusicCommand> taken) { ordersTaken = taken; }

    @Override public AudioPosition.Snapshot audioPosition() { return audioPosition.get(); }
    @Override public void onSeekOutputGain(SeekOutputGain value) { seekGain = value; }
    @Override public SeekOutputGain seekOutputGain() { return seekGain; }

    // ---- For the service, on the main thread ----

    /** Whether a session is in progress. */
    boolean inSession() {
        return inSession;
    }

    /** The name the sender of the session in progress gave, or null. */
    String sender() {
        return sender;
    }

    /** The music of the session, for its screen and its card. */
    NowPlaying<Bitmap> music() {
        return music;
    }

    /** Back queued for this media screen can only leave the same session's music return. */
    BooleanSupplier backOnMusicReturn() {
        SessionInfo attachedSession = session;
        return musicReturn.capture(() -> !ended && inSession && attachedSession != null
                && session == attachedSession && !attachedSession.over());
    }

    /** Attaches the mirror screen; false when no session is in progress. */
    boolean attachScreen(ReceiverService.Screen shown) {
        return screens.attach(shown);
    }

    /** Detaches the mirror screen, and ends the session when the viewer left it. */
    void detachScreen(ReceiverService.Screen gone, boolean userLeft) {
        if (screens.detach(gone, userLeft)) {
            log.info("The mirror screen was left: the session ends");
            host.endSession(session);
        }
    }

    /** Whether the mirror screen {@code stopped} waits under what covers the session. */
    boolean keepsScreenUnder(ReceiverService.Screen stopped) {
        return screens.staysUnder(stopped);
    }

    /** The mirror screen that waited under a cover is seen again. */
    void onScreenVisible(ReceiverService.Screen shown) {
        screens.onVisible(shown);
    }

    /**
     * The viewer went elsewhere from the media screen, and from the music under it if said.
     * Returns true when the session stays, and the video over it plays on for its music.
     */
    boolean onMediaScreenLeftForElsewhere(boolean musicLeft) {
        music.onMediaSeen(false);
        boolean musicGoesOn = loan.onViewerWentElsewhere(musicLeft);
        if (musicLeft) music.onViewerWentElsewhere(false);
        return musicGoesOn;
    }

    /** The clip over the music ended as the device goes to sleep: see {@link ScreenLoan}. */
    void onClipEndedAsleep() {
        loan.onClipEndedAsleep();
    }

    /**
     * The viewer left the screen of the music, as with Home. True when the clip of its
     * track covers the session: the clip is then to play on for its sound under the card of
     * the music, as when its viewer leaves its own screen, if that screen was not asked for
     * yet ({@link tv.mooncast.receiver.media.MediaPresenter#onMusicLeftOverItsClip}). A
     * question, with no effect.
     */
    boolean musicLeftOverItsClip() {
        return loan.coveredByTheClipOfItsMusic();
    }

    /** The clip over the music of its sender is heard alone, or no longer: see ScreenLoan. */
    void onClipUnseen(boolean unseen) {
        awaited.onClipHeardAlone(unseen);
        music.onClipUnseen(unseen);
    }

    /** The viewer stopped what was shown here: its sender is told "stopped". */
    SessionInfo onStoppedHere() {
        SessionInfo target = session;
        awaited.onStoppedHere();
        return target;
    }

    /** Another app owns playback, or Back left the app: nothing brings this session back. */
    SessionInfo onPlaybackTaken() {
        SessionInfo target = session;
        inSession = false;
        focus.onPlaybackTaken();
        loan.onSessionChanged();
        screens.onSessionClosed();
        music.onSessionClosed();
        awaited.forget();
        focusOfSession.cancelArrival();
        return target;
    }

    /**
     * Whether the sound of the session is on its way: the cards of the music do not say
     * that its sender paused meanwhile ({@link AwaitedSound}).
     */
    boolean soundAwaited() {
        return awaited.awaited(music.knownPaused());
    }

    /** A video or a photo of a sender has the screen, or none has it any more. */
    void onMediaShowing(boolean showing) {
        musicReturn.showing(showing);
        loan.onMediaShowing(showing);
        music.onMediaShowing(showing);
    }

    /**
     * A video or a photo that {@code device} handed over was drawn on its screen. One of another
     * device takes the place of what the sender of the session showed there before.
     */
    void onMediaSeen(String device) {
        if (inSession) music.onMediaSeen(session.isOf(device));
    }

    /** The device took the media screen from a paused video that stays, or gave it back. */
    void onMediaScreenTaken(boolean taken) {
        loan.onMediaScreenTaken(taken);
    }

    /** The receiver core closes: no session goes on. */
    void onCoreStopping() {
        inSession = false;
        session = null;
        sender = null;
    }

    /** The service ends: nothing posted runs from now on, and the music is closed. */
    void ending() {
        ended = true;
        covers.clear();
        focusOfSession.cancelArrival();
        main.removeCallbacks(reportStats);
        // Takes the card of the music away: nothing else would.
        music.onSessionClosed();
    }

    /** The receiver core has stopped: the audio focus of the session is given up. */
    void soundOver() {
        focus.onSessionClosed();
    }

    // ---- The screen of a session under a video of its own sender: see ScreenLoan ----

    @Override public void onSessionCovered(boolean withSound, long cover) {
        main.post(() -> {
            if (!ended && inSession) loan.onCovered(withSound, cover);
        });
    }

    @Override public void onSessionUncovered(long cover) {
        main.post(() -> {
            if (!ended) loan.onUncovered(cover);
        });
    }

    @Override public void hidePictures(boolean hidden) {
        host.picturesHidden(hidden);
    }

    @Override public void silenceSound(boolean silenced) {
        host.soundSilenced(silence.set(SessionSilence.Reason.COVER, silenced));
    }

    @Override public void endCoveredSession() {
        host.endSession(session);
    }

    @Override public boolean sessionOver() {
        return session != null && session.over();
    }

    @Override public void lendMusicScreen() {
        awaited.onScreenLent();
        music.onScreenLent();
    }

    @Override public void returnMusicScreen() {
        awaited.onScreenReturned(music.soundOpen());
        music.onScreenReturned();
    }

    // ---- From the receiver core and the renderers, on their threads ----

    @Override public void onSessionOpened(SessionInfo opened) {
        covers.clear();
        main.post(() -> {
            if (ended) return;
            inSession = true;
            session = opened;
            sender = opened.senderName;
            host.onSession(true);
            main.removeCallbacks(reportStats);
            main.postDelayed(reportStats, STATS_INTERVAL_MS);
            loan.onSessionChanged();
            media.giveKeptScreenBack("another session opened");
            screens.onSessionOpened();
            host.lookAtLifetime();
            // A sender that takes over is not always preceded by the end of the one before.
            focus.onSessionClosed();
            focusOfSession.beginArrival();
            awaited.forget();
            music.onSessionOpened(sender);
            volumes.onSessionOpened();
        });
    }

    @Override public void onSessionClosed() {
        covers.clear();
        main.post(() -> {
            if (ended) return;
            main.removeCallbacks(reportStats);
            log.info("Session ended: " + measures.get());
            inSession = false;
            session = null;
            sender = null;
            host.onSession(false);
            loan.onSessionChanged();
            media.giveKeptScreenBack("its session ended");
            screens.onSessionClosed();
            focus.onSessionClosed();
            focusOfSession.cancelArrival();
            awaited.forget();
            music.onSessionClosed();
            volumes.onSessionClosed();
            host.lookAtLifetime();
        });
    }

    @Override public void onSoundOpened() {
        main.post(() -> {
            if (ended || !inSession) return;
            // A first song after a video takes its kept screen without the usual open delay.
            boolean keptUnlent = media.keepsScreen() && !loan.lent();
            music.onSoundOpened();
            media.giveKeptScreenBack("the sound of its session is back");
            focus.onSoundOpened();
            publishSoundFocus();
            awaited.onSoundOpened();
            if (keptUnlent) music.onScreenReturned();
        });
    }

    @Override public void onSoundClosed() {
        main.post(() -> {
            if (ended) return;
            if (session != null) host.soundFocusChanged(session, false);
            awaited.onSoundClosed();
            music.onSoundClosed();
            focus.onSoundClosed(music.keepsPresentation(), music.awaitsPresentation());
        });
    }

    /**
     * The sender set the volume of its session. Whether its sound is heard here is read on
     * the main thread, as is the video that plays, which the change waits for when it is not.
     */
    @Override public void onVolume(double decibels) {
        main.post(() -> {
            if (ended) return;
            volumes.onSessionVolume(decibels, music.soundOpen() && !silence.silenced(),
                    videoPlaying.getAsInt());
        });
    }

    @Override public void onTrackInfo(TrackInfo track) {
        long receivedNs = System.nanoTime();
        main.post(() -> {
            if (!ended) music.onTrackInfo(track, receivedNs);
        });
    }

    /** Comparison bytes and a decoded cover no screen needs can go on a memory shortage. */
    long forgetUnseenCover() {
        long bytes = covers.forget();
        Bitmap cover = music.forgetUnseenArtwork();
        return bytes + (cover == null ? 0 : cover.getAllocationByteCount());
    }

    /**
     * Decoded here, on the thread of the sender's requests, which a large cover may keep
     * for a moment: the sender waits for its answer and nothing else does. Identical bytes
     * reuse the previous image. Told to the screen in order, even when repeated, so it can
     * cancel an earlier, delayed "no cover".
     */
    @Override public void onTrackArtwork(byte[] image) {
        Bitmap cover = covers.read(image);
        if (image != null && cover == null) log.info("The cover of the track could not be read");
        main.post(() -> {
            if (!ended) music.onArtwork(cover);
        });
    }

    @Override public void onTrackPlaybackState(TrackPlaybackState state) {
        main.post(() -> {
            if (!ended) music.onPlaybackState(state, System.nanoTime());
        });
    }

    @Override public void onTrackProgress(TrackProgress progress) {
        SeekOutputGain gain = seekGain;
        SeekOutputGain.Anchor anchor = gain == null ? null : gain.capture(progress);
        main.post(() -> {
            if (!ended) music.onProgress(progress, System.nanoTime(), anchor);
        });
    }

    // ---- The music screen and the audio focus, on the main thread ----

    /** Brought in front under the card of a failure, while one says why. */
    @Override public void openMusicScreen() {
        musicReturn.musicAsked();
        cards.get().openMusic();
    }

    @Override public NowPlaying.Screen layMusicCard() {
        return cards.get().layMusicCard();
    }

    @Override public void onMusicPresentationKept(boolean kept) {
        if (inSession) focus.keepPresentation(kept, music.awaitsPresentation());
    }

    @Override public void onMusicCardLaid() { focusOfSession.arrived(); }

    @Override public void later(Runnable task, long delayMs) {
        main.postDelayed(() -> {
            if (!ended) task.run();
        }, delayMs);
    }

    @Override public boolean musicDeviceAwake() { return host.deviceAwake(); }

    @Override public void musicCommand(MusicCommand command,
            Consumer<MusicCommand.Result> completed) {
        SessionInfo target = session;
        if (ended || target == null) completed.accept(MusicCommand.Result.CLOSED);
        else target.musicCommand(command, result -> {
            if (result == MusicCommand.Result.ACCEPTED) ordersTaken.accept(command);
            main.post(() -> completed.accept(result));
        });
    }

    @Override public void musicMoveConfirmed(MusicCommand command) { ordersTaken.accept(command); }

    @Override public void musicAimLog(String line) { log.info(line); }

    @Override public void onMusicCommandUnavailable(MusicCommand.Result reason, boolean mute) {
        if (reason == MusicCommand.Result.BUSY) {
            log.info("Music remote: a command is already in progress; no local action");
        } else if (reason == MusicCommand.Result.TIMED_OUT) {
            log.info("Music remote: DACP reply timed out; no local action");
        } else {
            log.info("Music remote: command " + reason.name().toLowerCase(java.util.Locale.ROOT)
                    + (mute ? ": play/pause falls back to the television's sound"
                            : ": no local action"));
        }
    }

    @Override public void onViewerSilenced(boolean silenced) {
        log.info(silenced ? "The viewer turned the sound of the session off on this device"
                : "The sound of the session is heard again");
        host.soundSilenced(silence.set(SessionSilence.Reason.VIEWER, silenced));
    }

    /** Another app holds the audio focus for a moment, or gave it back. */
    @Override public void silence(boolean silenced) {
        host.soundSilenced(silence.set(SessionSilence.Reason.FOCUS, silenced));
        publishSoundFocus();
    }

    private void publishSoundFocus() {
        if (session != null) host.soundFocusChanged(session, focus.canPlaySound());
    }

    /** Another app took the audio focus for good: it is heard instead of the sender. */
    @Override public void end() {
        log.info("The audio focus is gone for good: the session ends");
        host.onPlaybackTaken(session);
    }

    /**
     * The session has pictures to show. This is what opens the mirror screen: a session that
     * only carries sound never gets here, and plays from this service without a screen.
     */
    @Override public void onPictureSize(int width, int height) {
        main.post(() -> {
            if (ended) return;
            music.onPictures();
            if (screens.onPictureSize(width, height)) openMirrorScreen();
        });
    }

    @Override public void onVideoFailure(VideoPlaybackException failure) {
        main.post(() -> {
            if (ended || session == null || session.clock != failure.sessionClock()) return;
            log.warn("The session ends: " + failure.getMessage(), failure.getCause());
            host.endSession(session);
        });
    }

    /**
     * Shows the mirror screen for the session in progress. From the background the system
     * only lets this through when the user allowed the app to display over other apps; the
     * request is otherwise dropped without an error, and the session ends when its pictures
     * have waited for a screen long enough; the viewer is then told, see {@link ScreenWatch}.
     * Brought in front under the card of a failure, while one says why.
     */
    @Override public void openMirrorScreen() {
        cards.get().openMirror();
    }

    private void reportStats() {
        if (ended || !inSession) return;
        log.info(measures.get());
        main.postDelayed(reportStats, STATS_INTERVAL_MS);
    }
}
