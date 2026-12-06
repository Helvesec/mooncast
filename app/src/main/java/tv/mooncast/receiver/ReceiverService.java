package tv.mooncast.receiver;

import android.app.Service;
import android.content.Intent;
import android.graphics.Bitmap;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.nsd.NsdManager;
import android.net.wifi.WifiManager;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Surface;
import java.util.function.BooleanSupplier;
import tv.mooncast.receiver.airplay.AirPlayReceiver;
import tv.mooncast.receiver.airplay.SessionInfo;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.media.FailureCause;
import tv.mooncast.receiver.media.HandlerMainThread;
import tv.mooncast.receiver.media.MediaPresenter;
import tv.mooncast.receiver.media.SoundCard;
import tv.mooncast.receiver.music.ArtworkDecoder;
import tv.mooncast.receiver.music.NowPlaying;
import tv.mooncast.receiver.music.SoundPlaying;
import tv.mooncast.receiver.playback.AudioRenderer;
import tv.mooncast.receiver.playback.PlaybackDelay;
import tv.mooncast.receiver.playback.PlaybackSink;
import tv.mooncast.receiver.playback.PlaybackStats;
import tv.mooncast.receiver.playback.VideoRenderer;

/**
 * Keeps the receiver running: it owns the receiver core, announces it on the network, and
 * connects its sessions to the screen and the audio output. It runs in the foreground so that
 * the system keeps it alive while no activity is shown, which is its normal condition on a
 * television; on a device held in hand it ends a minute after its app was left, see
 * {@link Lifetime}.
 *
 * <p>The state seen by activities lives on the main thread. The receiver core is started,
 * closed and told to end a session on one worker thread, because those calls open or close
 * sockets and wait for threads.
 */
public final class ReceiverService extends Service
        implements MediaPresenter.Host, LifetimeWatch.Host {
    /** Watches what the receiver is at; called on the main thread. */
    interface Observer {
        void onReadiness(Readiness readiness);
    }

    /** The mirror screen, while it is shown; called on the main thread. */
    public interface Screen {
        void onPictureSize(int width, int height);

        /**
         * The session this screen was showing ended. The screen is already detached and must
         * give the surface back before it returns: the next session may open before the
         * system has taken this screen down, and must not draw on it.
         */
        void onSessionEnded();
    }

    public final class Connection extends Binder {
        public ReceiverService service() { return ReceiverService.this; }
    }

    /** A sender that plays sends sound without a gap; after this long without any it paused. */
    private static final long SOUND_GAP_NS = 2_000_000_000L;
    /** The side of the square a cover is drawn in, as a share of the height of the screen. */
    private static final float ARTWORK_SHARE = 0.6f;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final LogcatLog log = new LogcatLog();
    private final PlaybackDelay delay = new PlaybackDelay();
    /** From Android 14 on the decoder reports when pictures really reached the screen. */
    private final PlaybackStats stats =
            new PlaybackStats(Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE);
    private final Connection connection = new Connection();

    private VideoRenderer video;
    private AudioRenderer audio;
    private PlaybackSink sink;
    /** Plays the video and shows the photo a sender hands over. */
    private MediaPresenter media;
    /** The receiver core in use, on its control thread. */
    private CoreControl core;
    /** Announces the receiver core that listens, and announces it again when called for. */
    private Announcer announcer;
    private MulticastReception multicast;
    private DeviceName deviceName;
    private DisplayPower displayPower;
    /** Tells the viewer of a screen the system did not open. */
    private ScreenAlerts alerts;
    /** Opens the screens a sender brings up. */
    private ScreenOpener opener;
    /** The Wi-Fi radio and the processor kept awake, while a sender is served. */
    private SessionLocks locks;
    /** What is let go when the system says that memory runs short. */
    private MemoryRelief relief;
    /** Ends a receiver nobody uses, on a device held in hand. */
    private LifetimeWatch lifetime;

    // Main thread only.
    private Observer observer;
    /** The session in progress, its screens, its music, its focus and its silences. */
    private SessionDesk desk;
    private ReceiverFocus focus;
    private int artworkSide;
    /** The cards of the sessions: the code, a failure, the music and a sound over the apps. */
    private SessionCards cards;
    private boolean destroyed;
    /** The place in the foreground, and whether the system refused it since it was told. */
    private ForegroundPlace foreground;
    /** The notification that keeps the service in the foreground. */
    private ServiceNotice notice;
    /** Tells what draws the volume a sender sets of each change, and when it goes. */
    private VolumeBoard volumes;

    @Override public void onCreate() {
        super.onCreate();
        foreground = new ForegroundPlace(new RefusalMark(getFilesDir(), log));
        notice = new ServiceNotice(this, foreground, log);
        deviceName = new DeviceName(getContentResolver(),
                getString(R.string.default_receiver_name), log);
        deviceName.watch(main, () -> core.lookAtName());
        // One audio focus for all that plays here: the sound of a session and a video.
        focus = new ReceiverFocus(getApplication(), getSystemService(AudioManager.class),
                main, log);
        media = new MediaPresenter(this, main, this, log,
                getResources().getDisplayMetrics().widthPixels,
                getResources().getDisplayMetrics().heightPixels, focus.part());
        volumes = new VolumeBoard(new HandlerTimer(main), this::nowMs, log);
        artworkSide = (int) (getResources().getDisplayMetrics().heightPixels * ARTWORK_SHARE);
        desk = new SessionDesk(new HandlerMainThread(main), log,
                () -> stats.report(delay.currentNs()), media, media::playing, volumes,
                focus.part(), image -> ArtworkDecoder.decode(image, artworkSide),
                () -> cards, followsSession);
        media.nameClipHeardAloneBy(desk.music()::track, desk::sender);
        video = new VideoRenderer(delay, stats, ThisDisplay.releasePolicy(this), desk, log);
        audio = new AudioRenderer(delay, stats, log);
        sink = new PlaybackSink(video, audio, delay, stats, desk);
        cards = new SessionCards(this, main, log, desk.music(), media, this::soundPlaying,
                desk::sender, this::onCodeDismissed,
                (screen, name) -> opener.open(screen, name, desk.sender()), volumes);
        core = new CoreControl(main, log, this::getFilesDir, deviceName,
                () -> ThisDisplay.announced(this), sink, media, cards.codesAsked(() -> destroyed),
                () -> main.post(lifetime::onSenderConnected), followsCore,
                new AndroidDacpDiscovery(getSystemService(NsdManager.class), main));
        announcer = new Announcer(getSystemService(NsdManager.class),
                getSystemService(ConnectivityManager.class), main, log, this::tellReadiness,
                core::listening, this::servesASender);
        multicast = new MulticastReception(getSystemService(WifiManager.class), log);
        multicast.open();
        locks = RadioLocks.of(this, log);
        relief = new MemoryRelief(Runtime.getRuntime()::gc, log)
                .with("photos kept ahead", core::forgetPhotosKeptAhead)
                .with("unused cover data", desk::forgetUnseenCover);
        announcer.open();
        displayPower = new DisplayPower(this, log);
        displayPower.watch(main, this::onDisplayOff, this::onDisplayOn);
        announcer.onWatched(displayPower.on());
        alerts = new ScreenAlerts(this, main, log, cards.codes());
        opener = new ScreenOpener(this, alerts, log, () -> desk.music().screenWakeRequested(),
                () -> desk.music().screenRequestId(), id -> desk.music().onScreenRequestAsleep(id));
        alerts.open();
        lifetime = new LifetimeWatch(((ReceiverApp) getApplication()).front(),
                new HandlerTimer(main), this, log, new LifetimeAwake(this, log));
        lifetime.open();
        core.start();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        notice.enter(readiness());
        BenchOptions requested = benchOptions(intent);
        if (requested != null && !requested.equals(core.options())) {
            log.info("Bench options: " + requested);
            core.restartUnder(requested);
        }
        if (intent != null && BenchBuilds.thisBuildHonoursBench()) {
            BenchCrash.startIfAsked(new IntentExtras(intent), log);
        }
        lifetime.look();
        return Lifetime.keptBySystem(kind()) ? START_STICKY : START_NOT_STICKY;
    }

    @Override public IBinder onBind(Intent intent) {
        return connection;
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        relief.onTrim(level);
    }

    @Override public void onLowMemory() {
        super.onLowMemory();
        relief.onLowMemory();
    }

    @Override public void onDestroy() {
        destroyed = true;
        desk.ending();
        core.ending();
        lifetime.close();
        deviceName.close();
        displayPower.close();
        alerts.close();
        announcer.close();
        core.stop();
        desk.soundOver();
        media.shutdown();
        focus.close();
        cards.close();
        // What the receiver core reports while it closes is no longer heard.
        locks.close();
        multicast.close();
        core.shutdown(() -> {
            audio.onClosed();
            video.shutdown();
        });
        super.onDestroy();
    }

    // ---- For the activities, on the main thread ----

    /** Sets the one observer of the state and tells it the current state at once. */
    public void observe(Observer watcher) {
        observer = watcher;
        watcher.onReadiness(readiness());
    }

    public void stopObserving(Observer watcher) {
        if (observer == watcher) observer = null;
    }

    /**
     * The mirror screen is shown. Returns false when no session is in progress, in which case
     * the screen has no reason to stay.
     */
    public boolean attachScreen(Screen shown) {
        return desk.attachScreen(shown);
    }

    /**
     * The mirror screen is gone. When the user left it, the session it was showing ends: a
     * sender must not keep streaming to a screen nobody looks at.
     */
    public void detachScreen(Screen gone, boolean userLeft) {
        desk.detachScreen(gone, userLeft);
    }

    /** Whether {@code stopped}, no longer visible, waits under what covers its session. */
    public boolean keepsScreenUnder(Screen stopped) {
        return desk.keepsScreenUnder(stopped);
    }

    /** The mirror screen that waited under what covered its session is visible again. */
    public void onScreenVisible(Screen shown) {
        desk.onScreenVisible(shown);
    }

    /**
     * The viewer left the media screen for somewhere else: see {@link ScreenLoan}.
     *
     * @param musicLeft the music screen that waits under it may be left as well
     *        ({@link tv.mooncast.receiver.media.ScreenStop#leavesTheMusicUnder})
     * @return true when the session stays, and the video over it plays on for its music
     */
    public boolean onMediaScreenLeftForElsewhere(boolean musicLeft) {
        return desk.onMediaScreenLeftForElsewhere(musicLeft);
    }

    /** Back on a screen of a session left the app: what plays and the session end at once. */
    public void onLeftWithBack() { media.onLeftWithBack(); }

    /** A closing media screen's Back belongs only to its own session's music return. */
    public BooleanSupplier backOnMusicReturn() { return desk.backOnMusicReturn(); }

    /** The viewer left the screen of the music: see {@link SessionDesk#musicLeftOverItsClip}. */
    public void onMusicScreenLeft() {
        if (desk.musicLeftOverItsClip()) media.onMusicLeftOverItsClip();
    }

    /** The viewer is leaving that screen, or no longer: {@link MediaPresenter#onMusicLeaving}. */
    public void onMusicScreenLeaving(boolean leaving) {
        media.onMusicLeaving(leaving && desk.musicLeftOverItsClip());
    }

    /** The clip over the music of its sender is heard alone, or no longer: {@link ScreenLoan}. */
    @Override public void onClipUnseen(boolean unseen) {
        desk.onClipUnseen(unseen);
    }

    /** That clip ended as the device goes to sleep: its session ends ({@link ScreenLoan}). */
    @Override public void onClipEndedAsleep() { desk.onClipEndedAsleep(); }

    /** Whether Android says the device is awake: a clip heard alone ends asleep. */
    @Override public boolean deviceAwake() { return displayPower == null || displayPower.on(); }

    @Override public void onVideoStarted(boolean follows) { desk.music().onVideoStarted(follows); }

    /** Where that clip is: the card of the music shows it as the progress of the track. */
    @Override public void onUnseenProgress(long positionMs, long durationMs) {
        long now = System.nanoTime();
        desk.music().onProgress(new TrackProgress(positionMs, Math.max(0, durationMs), now), now);
    }

    public void setSurface(Surface surface) {
        video.setSurface(surface);
    }

    /** Returns once nothing draws on {@code surface} any more. */
    public void clearSurface(Surface surface) {
        video.clearSurface(surface);
    }

    /** What the music screen shows, and where it attaches itself. */
    public NowPlaying<Bitmap> music() {
        return desk.music();
    }

    /**
     * True while the sound of the session arrives: its sender plays, and has not paused; or
     * while a music clip plays, loads or awaits its next clip, unpaused, unseen; or
     * while that sound is on its way ({@link tv.mooncast.receiver.music.AwaitedSound}).
     */
    public boolean soundPlaying() {
        return SoundPlaying.of(media.unseenUnpaused(), sink.soundPaused(), desk.soundAwaited(),
                desk.music().soundOpen() && sink.soundArrives(SOUND_GAP_NS),
                desk.music().knownPaused());
    }

    /** What plays a video from its address and shows photos, for the media screen. */
    public MediaPresenter media() {
        return media;
    }

    /** For the home screen: what a sender brought up that could not be shown, or null. */
    Unshown unshownScreen() {
        return alerts.unshown();
    }

    /** For the home screen: the viewer answered the card that said {@code said}. */
    void unshownAnswered(Unshown said) {
        alerts.answered(said);
    }

    /** For the home screen: what became of the place of the service in the foreground. */
    ForegroundPlace foreground() {
        return foreground;
    }

    /** The pairing code to show, for the screen that shows it. */
    PairingCodeBoard pairingCodes() {
        return cards.codes();
    }

    /** Why the last video failed, for the card that says it. */
    FailureBoard failures() {
        return cards.failures();
    }

    /** The volume a sender sets, for what draws it. */
    VolumeBoard volumes() {
        return volumes;
    }

    /** The viewer left the screen of a pairing code: the receiver core withdraws that code. */
    private void onCodeDismissed(String code) {
        core.dismissPairingCode(code);
    }

    /** The media screen is wanted: a sender handed over a video or a photo. */
    @Override public void openMediaScreen() {
        opener.open(MediaActivity.class, "media", desk.sender());
    }

    /**
     * The viewer left: tell its sender, preserving music unless a retained bubble was stopped
     * ({@link tv.mooncast.receiver.airplay.AirPlayReceiver#stopPlayback}).
     */
    @Override public void onViewerLeft() {
        core.stopPlayback(desk.onStoppedHere());
    }

    @Override public void onPlaybackTaken() { core.yieldPlayback(desk.onPlaybackTaken()); }
    @Override public boolean hasSenderSession() { return desk.inSession(); }

    /** A video or a photo a sender handed over takes the screen, or none has it any more. */
    @Override public void onShowing(boolean showing) {
        locks.onMedia(showing);
        lifetime.look();
        desk.onMediaShowing(showing);
    }

    @Override public void onMediaSeen(String device) { desk.onMediaSeen(device); }
    @Override public void onScreenTakenByDevice(boolean taken) { desk.onMediaScreenTaken(taken); }
    @Override public void onSoundCardShowing(boolean showing) {
        desk.music().onSoundCardShowing(showing);
    }

    /** A video failed: a card says why over what its screen covered. */
    @Override public void sayFailure(FailureCause cause) {
        cards.sayFailure(cause);
    }

    @Override public void endFailure() {
        cards.endFailure();
    }

    /** A sound without pictures plays in its card instead of on its screen, when one is laid. */
    @Override public SoundCard laySoundCard() {
        return cards.laySoundCard();
    }

    @Override public boolean mayLaySoundCards() {
        return cards.mayLaySoundCards();
    }

    /** The name the sender of the session in progress gave, or null. */
    String senderName() { return desk.sender(); }

    /** The video that plays follows the volume its sender set on its session: see VolumeNotice. */
    @Override public void onVideoVolume(int video) {
        volumes.onVideoVolume(video);
    }

    // ---- Receiver core ----

    /**
     * What the receiver core tells the service, on the main thread. Held here rather than
     * implemented by the service, which the activities hold: they have no business with it.
     */
    private final CoreControl.Host followsCore = new CoreControl.Host() {
        @Override public void onCoreChanged() {
            tellReadiness();
        }

        @Override public void onListening(AirPlayReceiver listening) {
            announcer.announce(listening);
        }

        /** The receiver core closes: no session goes on, and nothing is announced. */
        @Override public void onStopping() {
            desk.onCoreStopping();
            locks.onSession(false);
            volumes.onSessionClosed();
            announcer.withdraw();
        }

        @Override public boolean servesASender() {
            return ReceiverService.this.servesASender();
        }
    };

    /**
     * What the session in progress asks of the service, on the main thread but for the end
     * of a session, which any thread asks for. Held here rather than implemented by the
     * service, as {@link #followsCore} is.
     */
    private final SessionDesk.Host followsSession = new SessionDesk.Host() {
        @Override public boolean deviceAwake() { return ReceiverService.this.deviceAwake(); }
        @Override public void onSession(boolean open) {
            if (!open) media.onSessionEnded();
            locks.onSession(open);
            tellReadiness();
        }

        @Override public void lookAtLifetime() {
            lifetime.look();
        }
        @Override public void picturesHidden(boolean hidden) {
            video.setCovered(hidden);
        }
        @Override public void soundSilenced(boolean silenced) {
            audio.setSilenced(silenced);
        }
        @Override public void soundFocusChanged(SessionInfo target, boolean audible) {
            audio.setFocusAudible(target.clock, audible);
        }
        @Override public void onPlaybackTaken(SessionInfo target) { media.yieldPlayback(); }

        @Override public void endSession(SessionInfo target) {
            core.closeSession(target);
        }
    };

    /**
     * The viewer pressed "Réessayer" on the home card: what the receiver tries again by
     * itself is tried now, a start that failed or an announcement the system refused. A
     * start already under way is left to end, so that two cores never listen at once.
     */
    void tryAgainNow() {
        if (destroyed) return;
        AirPlayReceiver current = core.listening();
        switch (HomeCard.retry(readiness().phase, core.waitsToStartAgain(), current != null)) {
            case START:
                log.info("The receiver starts again now, as the viewer asked");
                core.startAgainNow();
                break;
            case ANNOUNCEMENT:
                log.info("The receiver is announced again now, as the viewer asked");
                announcer.announce(current);
                tellReadiness();
                break;
            default:
                break;
        }
    }

    /** Whether closing the receiver core now would cut a sender off; on the main thread. */
    @Override public boolean servesASender() {
        AirPlayReceiver listening = core.listening();
        return ControlPort.moveWouldCutASender(
                listening == null ? 0 : listening.connectedSenders(), desk.inSession(),
                media.showing(), cards.codes());
    }

    // ---- For LifetimeWatch, which ends a receiver nobody uses; on the main thread ----

    @Override public boolean servesUnderLocks() {
        return locks.held();
    }

    @Override public DeviceKind kind() {
        return ThisDevice.kind(this);
    }

    @Override public long nowMs() {
        return SystemClock.elapsedRealtime();
    }

    /** The service stops, and is not started again: onDestroy closes what it holds. */
    @Override public void stopForGood() {
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    /**
     * Reads the bench options of a start request. They are honoured in the builds of
     * {@link BenchBuilds} only: trusting a relay header lets whoever connects name any sender
     * address.
     */
    private BenchOptions benchOptions(Intent intent) {
        if (intent == null || !BenchBuilds.thisBuildHonoursBench()) return null;
        try {
            return BenchRequest.read(new IntentExtras(intent));
        } catch (InvalidBenchOptionException invalid) {
            log.warn("Bench options ignored: " + invalid.getMessage(), null);
            return null;
        }
    }

    // ---- Network ----

    /**
     * The display came back on. A device that slept is announced afresh, so that senders
     * find it again without waiting; see {@link WakeGate} for when it is not. What its
     * viewer could not be told while it slept is told now; see {@link ToastGate}.
     */
    private void onDisplayOn() {
        alerts.onDisplayOn();
        announcer.onWake();
    }

    /**
     * The display went off: the device sleeps, and a clip heard alone ends with its session. The
     * music a video seen brought back on its screen is left again: no sound turns the display on.
     */
    private void onDisplayOff() {
        announcer.onSleep();
        media.onDeviceAsleep();
        desk.music().onDeviceAsleep();
    }

    // ---- Presentation ----

    /**
     * What the receiver is at right now: whether its core listens and on which port, what
     * the system answered for its announcement, and the session in progress if any.
     */
    private Readiness readiness() {
        AirPlayReceiver listening = core.listening();
        return Readiness.under(core.options(), core.name(),
                listening == null ? 0 : listening.port(), core.startFailure(),
                announcer.announcement(), announcer.connected(), desk.inSession(),
                desk.sender());
    }

    /** Something of {@link #readiness} changed: the home screen and the notification follow. */
    private void tellReadiness() {
        if (destroyed) return;
        Readiness now = readiness();
        if (observer != null) observer.onReadiness(now);
        notice.follow(now);
    }
}
