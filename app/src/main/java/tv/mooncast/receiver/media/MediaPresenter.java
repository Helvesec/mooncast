package tv.mooncast.receiver.media;

import android.graphics.Bitmap;
import android.content.Context;
import android.os.Handler;
import android.view.SurfaceHolder;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import tv.mooncast.receiver.airplay.MediaSelection;
import tv.mooncast.receiver.airplay.Photo;
import tv.mooncast.receiver.airplay.PlaybackListener;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.PlaybackSink;
import tv.mooncast.receiver.airplay.PlaybackState;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderResources;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.media.MediaScreens.Content;
import tv.mooncast.receiver.music.SharedFocus;
import tv.mooncast.receiver.music.ScreenReturnWindow;
import tv.mooncast.receiver.music.SoundFocus;

/**
 * Plays the video and shows the photo a sender hands over: the {@link PlaybackSink} of this
 * device. The receiver core calls it from the threads of its requests, which must not wait;
 * each call is passed to the main thread, where the player and the screen live, in the order
 * it came. Only the state a sender reads every second is answered on the spot, from the
 * last one the player gave.
 */
public final class MediaPresenter implements PlaybackSink, KeptScreen.Holder {
    /** The service that owns the presenter: see {@link MediaHost}. */
    public interface Host extends MediaHost {}

    /** The media screen, while it is up: see {@link MediaScreen}. */
    public interface Screen extends MediaScreen {}

    /**
     * How long a video or a photo waits for its screen before it is given up. The system
     * drops the request to open a screen from the background without a word when the app
     * may not display over others. A video must not then play unseen; and a photo nobody
     * sees must not count as shown for as long as its sender keeps a connection open, a
     * sender that fell silent included, while the service keeps the Wi-Fi radio and the
     * processor awake for it.
     */
    static final long SCREEN_LIMIT_MS = 15_000;

    private final MainThread main;
    private final Host host;
    private final ReceiverLog log;
    /**
     * Counts what was asked to be shown or taken away, from the threads of the core. A photo
     * is decoded off the main thread; one whose number is no longer the last when it is
     * ready was replaced or cleared meanwhile and is dropped.
     */
    private final AtomicInteger asked = new AtomicInteger();
    private final PhotoBacklog photoBacklog;
    /** The photo on the screen or on its way there. */
    private final PhotoShow photoShow;
    /** What a sender reads; fed on the main thread, and by what the sender asks for. */
    private final SenderReadout readout = new SenderReadout();

    // Main thread only.
    private final MediaScreens<Screen> screens;
    /** The video that plays, its player and all that is told of it. */
    private final VideoShow videoShow;
    /** What the sleep of the device ends of what is shown. */
    private final DeviceSleep sleep;
    private final MediaDeparture departure;
    /** The host was told why the last video failed, and nothing was shown since. */
    private boolean failureSaid;
    /** Another app took playback, or Back left this one: no failure until a new request. */
    private boolean yielded;
    private final MusicReturnPolicy musicReturn = new MusicReturnPolicy();
    /** The screen of a video taken back, kept for what its sender hands over next. */
    private final KeptScreen kept;
    /** Whether the mirror screen of the session waits under what is shown. */
    private BooleanSupplier mirrorUnder = () -> false;
    private BooleanSupplier sessionUnder = () -> false;
    private BooleanSupplier sessionConnected = () -> false;

    /**
     * The Android presenter. Its players read the sender tracks filled by {@link #onSelection}.
     *
     * @param focus the share a video has of the audio focus of the receiver
     */
    public MediaPresenter(Context context, Handler main, Host host, ReceiverLog log,
            int screenWidth, int screenHeight, SharedFocus.Part focus) {
        this(new HandlerMainThread(main), host, log, screenWidth, screenHeight,
                SenderRelay.relays(new HandlerMainThread(main), log),
                (asked, captions, chosen) -> asked.engine() == PlayerEngine.PLATFORM
                        ? AndroidPlayer.FACTORY
                        : Media3Player.factory(context, captions, chosen, asked.littleMemory(),
                                log));
        Presence presence = videoShow.present(
                new Presence(this.main, new AndroidSession(context, main, this), focus, log,
                        this::yieldPlayback, this::yieldReleasedSession));
        focus.tell(presence);
    }

    /** With the main thread and the players given: those of a test, whatever the engine. */
    MediaPresenter(MainThread main, PlatformPlayer.Factory players, Host host,
            ReceiverLog log, int screenWidth, int screenHeight) {
        this(main, players, SenderRelay.relays(main, log), host, log, screenWidth, screenHeight);
    }

    /** With the relays given as well. */
    MediaPresenter(MainThread main, PlatformPlayer.Factory players, Relays relays, Host host,
            ReceiverLog log, int screenWidth, int screenHeight) {
        this(main, players, relays, host, log, screenWidth, screenHeight,
                data -> DecodedPhoto.of(PhotoDecoder.decode(data, screenWidth, screenHeight)));
    }

    /** With what reads a photo given as well. */
    MediaPresenter(MainThread main, PlatformPlayer.Factory players, Relays relays, Host host,
            ReceiverLog log, int screenWidth, int screenHeight, PhotoBacklog.Reader photos) {
        this(main, host, log, screenWidth, screenHeight, relays,
                (asked, captions, chosen) -> players, photos);
    }

    /** With the players of each engine given. */
    MediaPresenter(MainThread main, Host host, ReceiverLog log, int screenWidth,
            int screenHeight, Relays relays, PlayerEngines engines) {
        this(main, host, log, screenWidth, screenHeight, relays, engines,
                data -> DecodedPhoto.of(PhotoDecoder.decode(data, screenWidth, screenHeight)));
    }

    /** With the players of each engine and what reads a photo given. */
    private MediaPresenter(MainThread main, Host host, ReceiverLog log, int screenWidth,
            int screenHeight, Relays relays, PlayerEngines engines, PhotoBacklog.Reader photos) {
        this.main = main;
        this.host = host;
        this.log = log;
        this.screens = new MediaScreens<>(host::onShowing);
        this.videoShow = new VideoShow(main, engines, relays, host, log, screens, readout,
                this::onVideoOver);
        this.sleep = new DeviceSleep(videoShow, this::onViewer, this::endForViewer,
                this::endHeardAloneAsleep, host::deviceAwake);
        videoShow.whenHeardAlone(sleep::onHeardAlone);
        this.kept = new KeptScreen(main, log, screens, this::sayFailure);
        this.departure = new MediaDeparture(screens, videoShow, kept, host, log,
                this::endForViewer);
        this.photoShow = new PhotoShow(main, log, screens, host, screenWidth, screenHeight,
                () -> {
                    musicReturn.photo();
                    boolean alreadyYielded = yielded;
                    endFailure();
                    // The photo takes the screen kept, which is no longer given back.
                    kept.end("a photo takes it");
                    videoShow.replaced();
                    videoShow.forgetClip();
                    return alreadyYielded || !yielded;
                });
        this.photoBacklog = new PhotoBacklog(main, photos, this::showPhoto);
    }

    /** Gives the video the session and the focus of a test instead of none. */
    Presence presentOn(Presence.Session session, SoundFocus.Platform focus) {
        return videoShow.present(new Presence(main, session, focus, log, this::yieldPlayback,
                this::yieldReleasedSession));
    }

    // ---- From the receiver core, on its threads ----

    @Override public void onPlay(PlaybackRequest request, PlaybackListener listener) {
        onPlay(request, listener, null);
    }

    /** This device plays a video whose address only its sender reads: see {@link SenderRelay}. */
    @Override public boolean playsThroughSender() { return true; }

    @Override public void onPlay(PlaybackRequest request, PlaybackListener listener,
            SenderResources sender) {
        asked.incrementAndGet();
        // While the player is opening, the sender already reads the new start position.
        int video = readout.videoAsked(request.startSeconds, request.startFraction);
        main.post(() -> startVideo(video, request, listener, sender));
    }

    @Override public void onSeek(double positionSeconds) {
        readout.moveAsked(positionSeconds);
        main.post(() -> videoShow.seek(positionSeconds));
    }

    @Override public void onRate(double rate) {
        main.post(() -> videoShow.rate(rate));
    }

    @Override public void onMuted(boolean muted) {
        // After the video it is about: the core asks in the order of the requests.
        main.post(() -> videoShow.muted(muted));
    }

    @Override public void onVolume(double decibels) {
        main.post(() -> videoShow.volume(decibels));
    }

    @Override public void onVideoMetadata(PlaybackListener video, TrackInfo metadata) {
        main.post(() -> videoShow.metadata(video, metadata));
    }

    @Override public void onSelectionRequested(MediaSelection said) {
        main.post(() -> videoShow.senderTracks.requested(said));
    }

    @Override public void onSenderSessionEnded(String session) {
        main.post(() -> {
            if (!sessionConnected.getAsBoolean()) videoShow.senderTracks.ended(session);
        });
    }

    public TelevisionTracks televisionTracks() { return videoShow.senderTracks.television(); }

    @Override public void onSelection(MediaSelection said) {
        main.post(() -> videoShow.chosen(said));
    }

    @Override public void onStop() {
        asked.incrementAndGet();
        main.post(() -> endVideo("stopped", KeptScreen.End.OTHER));
    }

    @Override public void onTakenBack() {
        asked.incrementAndGet();
        main.post(() -> endVideo("stopped", KeptScreen.End.TAKEN_BACK));
    }

    /** A queued music item gives the screen back once the session song is available. */
    @Override public void onQueued() {
        main.post(() -> {
            if (!sessionUnder.getAsBoolean()) giveKeptScreenBack("its sender queued a video");
        });
    }

    @Override public PlaybackState playbackState() {
        return readout.read();
    }

    @Override public void onPhoto(Photo shown) { onPhoto(shown, false); }

    @Override public void onPhoto(Photo shown, boolean stopVideo) {
        int number = asked.incrementAndGet();
        if (stopVideo) main.post(() -> endVideo("replaced by a photo", KeptScreen.End.OTHER));
        photoBacklog.ask(number, shown);
    }

    @Override public void onPhotoCleared() {
        asked.incrementAndGet();
        main.post(photoShow::clear);
    }

    // ---- For the media screen, on the main thread ----

    /**
     * A screen is up. It is told what to show before this returns.
     *
     * @return false when there is nothing to show, in which case it has no reason to stay
     */
    public boolean attach(Screen shown) {
        boolean givenBack = screens.taken();
        if (!screens.attach(shown)) return false;
        if (givenBack) host.onScreenTakenByDevice(false);
        videoShow.screenUp(shown);
        photoShow.screenCame();
        if (screens.content() == Content.VIDEO) {
            videoShow.showOn(shown);
        } else {
            photoShow.showOn(shown);
        }
        return true;
    }

    /** The screen went; the departure policy decides what plays on. */
    public void detach(Screen gone, boolean viewerLeft) { departure.detach(gone, viewerLeft); }

    /** Home and other screens leave a music clip playing for its sound. */
    public boolean onScreenStopped(Screen gone, ScreenStop why, boolean closing,
            BooleanSupplier leaveTheSessionUnder) {
        return departure.onScreenStopped(gone, why, closing, leaveTheSessionUnder);
    }

    /** The existing sleep rule: paused videos stay, playing videos end. */
    public boolean onScreenTaken(Screen gone) { return departure.onScreenTaken(gone); }

    /**
     * Whether what is shown would stay if the device took its screen now: a paused video
     * does ({@link #onScreenTaken}), anything else ends, a video the device paused itself
     * as it went to sleep included ({@link #onSessionOrder}). Main thread only.
     */
    public boolean staysWhenTaken() {
        return videoShow.staysWhenTaken();
    }

    /** Ends what is shown and has the receiver core end it too, which tells the sender. */
    private void endForViewer() {
        host.onViewerLeft();
        clearMedia();
    }

    /** Capture the sender, then end the covered session before giving its screen back. */
    private void endHeardAloneAsleep() {
        host.onViewerLeft();
        host.onClipEndedAsleep();
        clearMedia();
    }

    /** The sender retained between clips, captured on the main thread before stopping. */
    public String keptSenderDevice() { return videoShow.keptSenderDevice(); }

    /** Another app needs playback: release the media and end its sender session. */
    public void yieldPlayback() { endAll("another app takes playback"); }

    /** The same end for the viewer who leaves the app with Back. */
    public void onLeftWithBack() { endAll("the app was left with Back"); }

    private void endAll(String why) {
        yielded = true;
        asked.incrementAndGet();
        kept.end(why);
        // End the waiting session before removing any card or screen that covers it.
        host.onPlaybackTaken();
        endFailure();
        clearMedia();
    }

    /** A released standalone video's own failure remains reportable. */
    private void yieldReleasedSession() {
        if (host.hasSenderSession()) yieldPlayback();
    }

    private void clearMedia() {
        videoShow.forgetClip();
        videoShow.release();
        photoShow.drop();
        // Nothing is shown from now on; the stop the core sends back finds nothing to end.
        screens.clear();
    }

    /**
     * Whether a video or a photo is on screen or on its way there: the screen is then
     * theirs, what only plays sound leaves it to them, and the receiver core is not moved
     * to another port under them. Main thread only.
     */
    public boolean showing() {
        return screens.content() != Content.NONE;
    }

    /**
     * Whether a video or a photo keeps the screen from a session that only plays sound.
     * The card of a failure keeps it from nothing: the screen of the video is closed then.
     */
    @Override public boolean holdsScreen() { return showing(); }

    /** Whether a video heard alone plays or loads, unpaused: {@link VideoShow#unseenUnpaused}. */
    public boolean unseenUnpaused() { return videoShow.unseenUnpaused(); }

    /**
     * The session in progress ended. The receiver core lets a video play on when only the
     * channel of its sender broke; a video heard alone, or brought back a moment ago to a
     * screen not come yet, has nothing on screen, and ends with it: {@link VideoShow#heardAlone}.
     */
    public void onSessionEnded() {
        televisionTracks().endSession();
        videoShow.forgetClip();
        if (!videoShow.heardAlone()) return;
        log.info("The session ended: the video heard alone without its screen ends as well");
        endForViewer();
    }

    /** The number of the video that plays, which no other has; 0 for none. Main thread only. */
    public int playing() { return videoShow.number(); }

    /** What a bench asks of the videos asked for from now on: see {@link Trial}. */
    public Trial trial() { return videoShow.trial(); }

    /** Where the screen reads the captions of the video that plays. Main thread only. */
    public CaptionBoard captions() { return videoShow.captions(); }

    /** The surface of the screen exists: the video may draw on it. */
    public void setDisplay(SurfaceHolder holder) {
        videoShow.setDisplay(holder);
    }

    /** Returns once nothing draws on the surface of {@code holder} any more. */
    public void clearDisplay(SurfaceHolder holder) {
        videoShow.clearDisplay(holder);
    }

    /**
     * The viewer gave an order to the video that plays, or to its HUD, on the receiver
     * itself. A photo takes none. Held jumps retain their event-clock duration.
     */
    public void onViewer(ViewerCommand order) { onViewer(order, 0); }
    public void onViewer(ViewerCommand order, long heldMs) {
        if (!videoShow.plays() && !videoShow.keepsCard()) return;
        if (order == ViewerCommand.STOP) {
            log.info("The viewer stopped the video: it ends");
            endForViewer();
        } else {
            videoShow.viewer(order, heldMs);
        }
    }
    /** Moves to the viewer's touch along the bar, in thousandths. */
    public void onViewerAt(int thousandths) { videoShow.viewerAt(thousandths); }

    /** Selects the playback speed for the current video. Main thread only. */
    public void onVideoSpeed(float speed) { videoShow.chooseSpeed(speed); }

    /**
     * Media-session orders retain held duration while awake, with unchanged sleep handling.
     * See {@link DeviceSleep#onSessionOrder}.
     * @param deviceAwake Android says, as the order comes, that the device is awake
     */
    public void onSessionOrder(ViewerCommand order, boolean deviceAwake) {
        onSessionOrder(order, deviceAwake, 0);
    }
    public void onSessionOrder(ViewerCommand order, boolean deviceAwake, long heldMs) {
        sleep.onSessionOrder(order, deviceAwake, command -> onViewer(command, heldMs));
    }

    /** The display of the device went off: it sleeps. See {@link DeviceSleep#onDeviceAsleep}. */
    public void onDeviceAsleep() {
        sleep.onDeviceAsleep();
    }

    /** The home screen of the app came in front, or went: see {@link VideoShow#appHome}. */
    public void onAppHome(boolean inFront, boolean underASession) {
        videoShow.appHome(inFront, underASession);
    }

    /** The screen of the music came in front, or went: see {@link SoundInCard#musicInFront}. */
    public void onMusicScreenInFront(boolean inFront) {
        videoShow.musicInFront(inFront);
    }

    /**
     * The viewer left the screen of the music, with Home, and what plays is the clip
     * of its track: see {@link VideoShow#musicLeft}.
     */
    public void onMusicLeftOverItsClip() {
        videoShow.musicLeft();
    }

    /**
     * The viewer is leaving the screen of the music over the clip of its track, or no longer,
     * as Android said before it stops that screen: see {@link SoundInCard#musicLeaving}.
     */
    public void onMusicLeaving(boolean leaving) {
        videoShow.musicLeaving(leaving);
    }

    /** Where the track the card of the music names and the sender are read, for the session. */
    public void nameClipHeardAloneBy(Supplier<TrackInfo> track, Supplier<String> sender) {
        videoShow.namedBy(track, sender);
    }

    /** Another card of the app is up, or none is any more: see {@link SoundInCard#otherCard}. */
    public void onOtherCard(boolean up) {
        videoShow.otherCard(up);
    }

    /**
     * Whether the screen is kept, dark, for what the sender of the video it showed hands over
     * next ({@link KeptScreen}): nothing plays on it, and leaving it ends nothing in the core.
     */
    public boolean keepsScreen() { return kept.on(); }

    /** Leaving a kept music clip also leaves the music screen underneath it. */
    public boolean keepsMusicClip() { return kept.on() && videoShow.musicClip(); }

    /** The screen kept is left: see {@link KeptScreen#leave}. False: the screen is to close. */
    public boolean leaveKeptScreen(Screen gone, ScreenStop why, boolean closing,
            BooleanSupplier leaveTheSessionUnder) {
        departure.leaveKeptScreen(gone, why, closing, leaveTheSessionUnder);
        return false;
    }

    @Override public void giveKeptScreenBack(String why) {
        kept.giveBack(why);
        videoShow.giveKeptClipBack();
    }

    @Override public boolean returnsClosedMusic() { return musicReturn.returnsClosed; }
    @Override public boolean awaitsSong() { return musicReturn.awaitsSong(); }
    @Override public ScreenReturnWindow returnWindow() { return musicReturn.returnWindow; }

    @Override public void musicUnder(BooleanSupplier waits) { videoShow.musicUnder(waits); }

    @Override public void sessionConnected(BooleanSupplier alive) { sessionConnected = alive; }
    @Override public void sessionUnder(BooleanSupplier alive) { sessionUnder = alive; }

    @Override public void picturesUnder(BooleanSupplier waits) {
        mirrorUnder = waits;
    }

    /** The service is going away: nothing plays on. */
    public void shutdown() {
        kept.shutdown();
        photoBacklog.shutdown();
        videoShow.shutdown();
        photoShow.drop();
        screens.clear();
    }

    // ---- Main thread ----

    private void startVideo(int video, PlaybackRequest request, PlaybackListener listener,
            SenderResources sender) {
        yielded = false;
        musicReturn.start(request);
        // A video replaces the one before without a stop in between. Its sender already
        // reads where it starts, which the end of the old one must not take back.
        endFailure();
        boolean follows = kept.follows();
        boolean mirror = mirrorUnder.getAsBoolean();
        MusicClips.Next next = videoShow.nextClip(request, mirror);
        // On the screen kept the video before is released already, its choices kept.
        if (!follows && !(videoShow.keepsCard() && next.follows))
            videoShow.replaced();
        if (yielded) return;
        photoShow.drop();
        videoShow.start(video, request, listener, sender, follows, mirror, next);
    }

    private void endVideo(String why, KeptScreen.End end) {
        endFailure();
        boolean keep = videoShow.plays() && keeps(end);
        if (end == KeptScreen.End.TAKEN_BACK && videoShow.plays())
            musicReturn.finished(main::nowMs);
        boolean drawn = videoShow.pictureDrawn();
        if (end != KeptScreen.End.OTHER) videoShow.clipEnded();
        else videoShow.forgetClip();
        if (end != KeptScreen.End.OTHER && videoShow.keepCard()) return;
        videoShow.end(why);
        if (keep) {
            boolean waiting = end == KeptScreen.End.TAKEN_BACK && musicReturn.waitsForSong
                    && sessionUnder.getAsBoolean();
            videoShow.keepScreen(waiting || !drawn ? Overlay.keptWaiting() : Overlay.keptDark());
            kept.begin(waiting);
        } else if (screens.content().played()) {
            screens.clear();
        }
    }

    /** Whether the screen of the video that came to its {@code end} is kept. */
    private boolean keeps(KeptScreen.End end) {
        return KeptScreen.keeps(end, screens.content() == Content.VIDEO
                && screens.attached() != null, !videoShow.soundOnly(), mirrorUnder.getAsBoolean());
    }

    /**
     * The video ended or failed by itself, its player released. One refused on the spot is
     * over before it is shown: the photo it let go is still what the screen is for, and with
     * nothing kept, that screen closes, or is turned away when it comes.
     */
    private void onVideoOver(FailureCause failure, boolean unseen, boolean drawn) {
        musicReturn.ended(failure == null, main::nowMs);
        if (videoShow.keepsCard()) return;
        if (failure != null) videoShow.forgetClip();
        if (failure == FailureCause.DECODER_RECLAIMED) {
            log.info("The system reclaimed the decoder: the media and its session end");
            yieldPlayback();
            return;
        }
        if (failure == null && keeps(KeptScreen.End.OVER)) {
            videoShow.keepScreen(drawn ? Overlay.keptDark() : Overlay.keptWaiting());
            kept.begin();
            return;
        }
        if (failure != null && unseen && screens.attached() != null) {
            // Its sender may send it again: the screen is kept, the card of the failure later.
            videoShow.keepScreen(Overlay.keptWaiting());
            kept.beginAfterFailure(failure);
            return;
        }
        Content left = screens.content();
        if (left.played() || left == Content.PHOTO && !photoShow.keeps()) screens.clear();
        // The card is laid over what the screen covered, which the screen leaves first.
        if (failure != null) sayFailure(failure);
    }

    private void sayFailure(FailureCause failure) {
        if (yielded) return;
        failureSaid = true;
        host.sayFailure(failure);
    }

    /** Takes the card of the last failure away, when one was said. */
    private void endFailure() {
        if (!failureSaid) return;
        failureSaid = false;
        host.endFailure();
    }

    private void showPhoto(int number, Photo shown, DecodedPhoto picture) {
        if (number != asked.get()) return;
        photoShow.show(shown, picture);
    }
}
