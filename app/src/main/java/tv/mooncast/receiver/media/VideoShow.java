package tv.mooncast.receiver.media;

import android.view.SurfaceHolder;
import java.util.function.Supplier;
import tv.mooncast.receiver.airplay.MediaSelection;
import tv.mooncast.receiver.airplay.PlaybackListener;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderResources;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.media.MediaScreens.Content;

/**
 * The video that plays: its player, what its sender reads of it, what its screen and the
 * card of its sound are told, and what the device knows of it beside its screen. It shares
 * the screen with the photo through the {@link MediaScreens} of the presenter, and tells
 * the presenter ({@link VideoStage}) when the video is over by itself.
 *
 * <p>Used from the main thread only, where its player also reports.
 */
final class VideoShow implements LinkPlayer.Host, DeviceSleep.Shown {
    /** How often the state a sender reads is refreshed from the player. */
    private static final long STATE_INTERVAL_MS = 250;
    /** A line of measures is logged every so many refreshes: every two seconds. */
    private static final int MEASURES_EVERY = 8;

    private final MainThread main;
    private final PlayerEngines engines;
    /** What a player loads from when only the sender reads the video. */
    private final Relays relays;
    private final MediaPresenter.Host host;
    private final ReceiverLog log;
    private final MediaScreens<MediaPresenter.Screen> screens;
    private final SenderReadout readout;
    private final VideoStage stage;
    private final Runnable refresh = this::refresh;
    /** The wait of a video for its screen. */
    private final ScreenWait videoWait;
    /** What the video that plays says in captions, for the screen to draw. */
    private final CaptionBoard captions = new CaptionBoard();
    /** What the sender of the video that plays chose among its tracks, for its players. */
    final SenderTracks senderTracks = new SenderTracks();

    private LinkPlayer player;
    /** The number the readout gave the video of {@link #player}; 0 without a player. */
    private int playing;
    private SurfaceHolder display;
    private int videoWidth;
    private int videoHeight;
    /** What {@link #player} plays is loaded, held no longer, and has no picture. */
    private boolean soundOnly;
    /** The card of that sound, while it shows in one instead of on its screen. */
    private final SoundInCard soundCard;
    private final VideoScreenOverlay screenOverlay;
    private int refreshes;
    /** What a bench asks of the videos; nothing, as a rule. */
    private final Trial trial = new Trial();
    /** What the video that plays has on the device beside its screen. */
    private Presence presence;
    /**
     * The player of a video that played until the device paused it, through its media
     * session, as it went to sleep: see {@link MediaPresenter#onSessionOrder}. Null for any other.
     */
    private LinkPlayer pausedAsleep;
    /** The video plays on for its sound without a screen: see {@link #playOnUnseen}. */
    private boolean unseen;
    private final VideoScenes scenes;
    private final MusicClips clips;
    private final KeptClip keptClip;
    private java.util.function.BooleanSupplier musicUnder = () -> false;
    /** The track the card of the music names, which names the video heard alone as well. */
    private Supplier<TrackInfo> musicTrack = () -> null;
    /** The name of the sender the cards show on their line of origin, or null. */
    private Supplier<String> sender = () -> null;
    /** What hears that what plays became heard alone: {@link #whenHeardAlone}. */
    private Runnable heardAloneNow = () -> { };
    /** The video follows on the screen kept for it: see {@link KeptScreen#onIt}. */
    private boolean onKeptScreen;

    /**
     * @param readout what the senders read, which the presenter answers from on the threads
     *        of the core and this writes on the main thread
     */
    VideoShow(MainThread main, PlayerEngines engines, Relays relays,
            MediaPresenter.Host host, ReceiverLog log, MediaScreens<MediaPresenter.Screen> screens,
            SenderReadout readout, VideoStage stage) {
        this.main = main;
        this.clips = new MusicClips(main, log);
        this.keptClip = new KeptClip(main, () -> {
            clips.expired();
            release();
            screens.clear();
        });
        this.engines = engines;
        this.relays = relays;
        this.host = host;
        this.log = log;
        this.screenOverlay = new VideoScreenOverlay(log, host);
        this.screens = screens;
        this.readout = readout;
        this.stage = stage;
        this.videoWait = new ScreenWait(main, MediaPresenter.SCREEN_LIMIT_MS,
                this::onScreenExpired);
        this.soundCard = new SoundInCard(host, screens, videoWait, log);
        this.presence = Presence.none(main);
        this.scenes = new VideoScenes(soundCard, () -> player, this::unseen,
                this::seenAgain, this::playOnUnseen, host, screens, videoWait, log);
    }

    /** Gives the video {@code given}, its session and focus on the device, and returns it. */
    Presence present(Presence given) {
        presence = given;
        return given;
    }

    /** Where the track the card of the music and the sender are read: see {@link #layOver}. */
    void namedBy(Supplier<TrackInfo> track, Supplier<String> from) {
        musicTrack = track;
        sender = from;
    }

    /**
     * What is run each time what plays becomes heard alone ({@link #heardAlone}), a turn of
     * the main thread later: where it becomes so, the player is still in use.
     */
    void whenHeardAlone(Runnable told) {
        heardAloneNow = told;
    }

    /** Whether a video has a player. */
    boolean plays() { return player != null; }

    /** Whether the current video has shown its first picture. */
    boolean pictureDrawn() { return player != null && player.pictureDrawn(); }

    /** The number of the video that plays; 0 for none. */
    int number() { return playing; }

    /** What a bench asks of the videos. */
    Trial trial() { return trial; }

    /** The captions of the video that plays. */
    CaptionBoard captions() { return captions; }

    /** Whether a video has a player, and is not paused: a question, with no effect. */
    @Override public boolean playsUnpaused() {
        return player != null && !player.overlay().paused;
    }

    /**
     * Takes in that the device paused the video as it goes to sleep. True when what plays
     * must end now: a sound in its card ({@link SoundInCard#endsAsleep}), or a video heard
     * alone, paused or not, which has no screen to end with and would stay for ever under
     * the card. Otherwise a paused video is marked to end with its screen, and this answers
     * false. It logs an active player's decision; a retained gap ends without a player.
     */
    @Override public boolean endsAsleep() {
        if (keptClip.on()) return true;
        if (player == null) return false;
        if (heardAlone()) {
            log.info("Player: the device goes to sleep under the video heard alone: it ends");
            return true;
        }
        if (!player.overlay().paused) return false;
        if (soundCard.endsAsleep()) return true;
        pausedAsleep = player;
        log.info("Player: paused by the device as it goes to sleep: it ends with its screen");
        return false;
    }

    /** Whether the video stays when the device takes its screen: paused, not by its sleep. */
    boolean staysWhenTaken() {
        return player != null && player.overlay().paused && player != pausedAsleep;
    }

    /**
     * Home or another screen leaves a music clip playing without its video decoder.
     * A direct clip uses the address-sound card; a clip over music uses its session's card.
     * The sender still reads playback at its current position. Returning the surface
     * enables pictures again without pausing its sound ({@link #setDisplay}). The session
     * clip keeps its sound as on the 19 November bench; its screen alone gives up pictures.
     * @return false when no video plays
     */
    boolean playOnUnseen() { return playOnUnseen(false); }

    private boolean playOnUnseen(boolean following) {
        if (player == null) return false;
        unseen = true;
        scenes.clear();
        LinkPlayer heard = player;
        heard.heardAlone(true);
        if (!clips.direct() && !following) heard.presented();
        if (player != heard) return false;
        videoWait.end();
        screens.show(Content.SOUND);
        tellProgress();
        clips.heardAlone();
        if (clips.direct()) {
            soundCard.clipHeardAlone();
        } else host.onClipUnseen(true);
        main.post(heardAloneNow);
        return true;
    }

    /**
     * The viewer left the screen of the music, with Home, while the screen of the
     * clip of its track was held for its pictures ({@link SoundInCard#screenWanted}): the
     * clip plays on for its sound, as when its viewer leaves its own screen
     * ({@link #playOnUnseen}), and asks for no screen from behind. Its screen opened over
     * where the viewer went 1.5 s later; without the permission to display over other apps
     * none came, and the clip, which waited for it unheard, ended 15 s later, its sender told
     * of a failure. The screen held is as
     * one asked for from that screen that has not come ({@link VideoScenes#recalled}):
     * {@link VideoScenes#sceneGone} handles both. A clip on its screen is left as it is.
     */
    void musicLeft() {
        if (player == null) return;
        if (soundCard.letHeldScreenGo() && !unseen()) scenes.recalled = true;
        scenes.sceneGone("the screen of the music");
    }

    /**
     * The viewer is leaving the screen of the music over the clip of its track, or no longer:
     * see {@link SoundInCard#musicLeaving}. The clip plays for its sound meanwhile, untold,
     * once it knows what it shows ({@link SoundInCard#heardMeanwhile}), which its player says
     * ({@link #onPlayerChanged}): one that knew it before the departure has asked for its
     * screen already. Its screen, when it comes, lowers that as for a clip seen again
     * ({@link #setDisplay}).
     */
    void musicLeaving(boolean leaving) {
        scenes.asked(soundCard.musicLeaving(leaving, player));
        heardMeanwhile(player);
    }

    /** Whether a video plays on for its sound, without a screen. */
    boolean unseen() { return unseen && player != null; }

    /**
     * Whether a clip is retained between tracks, plays for sound, or did until a scene of the
     * app brought it back, its screen not come yet: the end of its session and the sleep of
     * the device end it as one heard alone. It played on with no session, or on a device
     * asleep. So does the clip that
     * plays for its sound while the screen of the music is being left
     * ({@link SoundInCard#playsMeanwhile}): heard as well, it played on after its session, and
     * on a device asleep before Android stopped the screen of the music.
     */
    @Override public boolean heardAlone() {
        return keptClip.on() || player != null
                && (unseen || scenes.backFromUnseen || soundCard.playsMeanwhile());
    }

    /**
     * Whether that video plays, or loads to play: neither paused, by its viewer or its
     * sender, nor over. One that still loads is a sound on its way, not a pause: the card of
     * the music said "En pause" while it loaded, then lost a line as it played.
     */
    boolean unseenUnpaused() {
        return keptClip.unpaused() || unseen() && player.goesOn();
    }

    /**
     * What plays gives way to what replaces it, a video or a photo: the host hears that a
     * video heard alone is over, and takes its card away for what replaces it. A video that
     * just ends tells it nothing: the card of the music stays for what comes after the clip,
     * and does not go only to come back a moment later.
     */
    void replaced() {
        boolean was = unseen() || keptClip.on();
        release();
        if (was && !clips.direct()) host.onClipUnseen(false);
    }

    /**
     * Opens the player of the video numbered {@code video}, and shows it on a screen up: on
     * the screen kept for it when it {@code follows} ({@link KeptScreen}).
     */
    void start(int video, PlaybackRequest request, PlaybackListener listener,
            SenderResources sender, boolean follows, boolean mirrorUnder, MusicClips.Next next) {
        host.onVideoStarted(follows);
        senderTracks.start(request);
        screenOverlay.video(listener);
        videoWidth = 0;
        videoHeight = 0;
        soundOnly = false;
        boolean followCard = next.follows;
        clips.start(next);
        log.info("Player: opening " + request);
        LinkPlayer opened = new LinkPlayer(request, listener, this, main,
                engines.of(trial, captions, senderTracks), log, trial, sender, relays);
        player = opened;
        playing = video;
        keptClip.opened(opened, presence);
        if (followCard) soundCard.clipFollows();
        opened.open(followCard);
        // The address may have been refused on the spot, and the video given up already.
        if (player != opened) return;
        if (followCard && !playOnUnseen(true)) return;
        refreshes = 0;
        main.postDelayed(refresh, STATE_INTERVAL_MS);
        MediaPresenter.Screen shown = screens.attached();
        if (shown != null) {
            soundCard.screenKept();
            screens.show(Content.VIDEO);
            // The kept screen shows a video still: told again, it would take its black away.
            onKeptScreen = follows;
            if (!follows) shown.onVideo();
            // A screen told of a video starts with nothing laid over it.
            screenOverlay.forget();
            layOver();
        } else if (!unseen()) {
            soundCard.screenWanted(mirrorUnder);
        }
        if (display != null && !unseen()) opened.setDisplay(display);
    }

    /** Ends the video for {@code why}, with a last line of its measures. */
    void end(String why) {
        if (player != null) log.info("Player: " + why + ", " + player.measures());
        release();
    }

    boolean keepsCard() { return keptClip.on(); }

    String keptSenderDevice() { return keptClip.on() ? clips.device() : null; }

    void giveKeptClipBack() {
        if (keptClip.on()) { clips.forget(); release(); screens.clear(); }
    }

    MusicClips.Next nextClip(PlaybackRequest request, boolean mirrorUnder) {
        return clips.next(request, musicUnder.getAsBoolean(), mirrorUnder);
    }

    void clipEnded() { clips.ended(); }

    /** Release the decoder while retaining the card, media session and focus for a successor. */
    boolean keepCard() {
        return keptClip.keep(clips.canFollow() && unseen(), this::releasePlayer, soundCard, presence);
    }

    /**
     * The video that ended stays on its screen, kept for what its sender hands over next
     * ({@link KeptScreen}): told once what is over it from now on.
     */
    void keepScreen(Overlay kept) {
        screenOverlay.keep(kept, screens.attached());
    }

    /** Whether what played last turned out to be a sound without pictures. */
    boolean soundOnly() { return soundOnly; }

    /** Lets go of the player, of its card and of its wait for a screen. */
    void release() {
        keptClip.end();
        if (soundCard.over()) log.info("Player: the card of the sound is taken away");
        releasePlayer();
        presence.closed();
        unseen = false;
        scenes.clear();
    }

    private void releasePlayer() {
        main.removeCallbacks(refresh);
        videoWait.end();
        if (player != null) player.release();
        player = null;
        screenOverlay.video(null);
        pausedAsleep = null;
        onKeptScreen = false;
        readout.videoGone(playing);
        playing = 0;
    }

    /** The service is going away: the video waits for no screen, and its player goes. */
    void shutdown() {
        videoWait.end();
        release();
    }

    /** Moves the video, and tells the readout where it stands from now on. */
    void seek(double positionSeconds) {
        if (player != null) player.seek(positionSeconds);
        // The player states the position it moves to from here on, loaded or not; it
        // may also have failed on the move, and be gone.
        readout.moveHanded(playing, positionSeconds,
                player != null ? player.state() : null);
        layOver();
    }

    /** Plays the video at the speed its sender set. */
    void rate(double rate) {
        if (player != null) player.rate(rate);
    }

    void chooseSpeed(float rate) {
        if (player != null) player.chooseSpeed(rate);
    }

    /** Silences the video, or lets it be heard again, as its sender said. */
    void muted(boolean muted) {
        if (player != null) player.heard(PlayerSound.silence(muted));
    }

    void metadata(PlaybackListener video, TrackInfo track) {
        if (player != null && screenOverlay.metadata(video, track)) layOver();
    }

    /** Sets the video to the volume of its sender's session, and tells the host. */
    void volume(double decibels) {
        if (player == null) return;
        player.heard(PlayerSound.sessionAt(decibels));
        // The player may have refused the volume, and be gone.
        if (player != null) host.onVideoVolume(playing);
    }

    /** Keeps what the sender chose among the tracks, for the players of its video. */
    void chosen(MediaSelection said) {
        senderTracks.say(said);
    }

    /** A screen is up: the card of the sound hears of it. */
    void screenUp(MediaPresenter.Screen shown) {
        soundCard.screenUp(shown);
    }

    /** Tells the screen {@code shown}, which just came, of the video and of all it knows. */
    void showOn(MediaPresenter.Screen shown) {
        scenes.clear();
        shown.onVideo();
        if (videoWidth > 0) shown.onVideoSize(videoWidth, videoHeight);
        // A sound loads faster than its screen opens.
        if (soundOnly) shown.onSoundOnly(true);
        screenOverlay.forget();
        layOver();
    }

    /** Gives the player the surface of the screen; its wait for a screen ends. */
    void setDisplay(SurfaceHolder holder) {
        display = holder;
        videoWait.end();
        if (player == null) return;
        player.setDisplay(holder);
        // Shown again: lowered only now, the player never stood still for its screen.
        if (!unseen && player != null) player.heardAlone(false);
    }

    /** Takes the surface of {@code holder} from the player, when it is the one given. */
    void clearDisplay(SurfaceHolder holder) {
        if (display != holder) return;
        display = null;
        if (player != null) player.setDisplay(null);
    }

    /** Passes an order of the viewer, but stop, to the player there is. */
    void viewer(ViewerCommand order) { viewer(order, 0); }
    void viewer(ViewerCommand order, long heldMs) {
        if (player != null) player.viewer(order, heldMs);
        else keptClip.viewer(order, soundCard, presence);
    }

    /** Moves the video where the viewer touched its bar. */
    void viewerAt(int thousandths) {
        if (player != null) player.viewerAt(thousandths);
    }

    void appHome(boolean front, boolean under) {
        if (front) {
            clips.seen();
            if (keptClip.on()) { release(); screens.clear(); }
        }
        scenes.appHome(front, under);
    }

    void musicInFront(boolean front) {
        if (front) clips.seen();
        scenes.musicInFront(front);
    }

    private void seenAgain() {
        unseen = false;
        clips.seen();
        soundCard.clipSeen();
        if (!clips.direct()) host.onClipUnseen(false);
    }

    void musicUnder(java.util.function.BooleanSupplier waits) { musicUnder = waits; }

    boolean directMusicClip() { return player != null && clips.direct(); }

    boolean musicClip() { return clips.music(); }

    boolean leftKeptScreen() { return keptClip.leftScreen(clips, host); }

    void forgetClip() { clips.forget(); }

    /**
     * Tells the host where a video heard alone is, for the card of the music, once it knows
     * how long it is: until then the card keeps the line and the times of the track. A clip
     * heard alone before it loaded took them away, and the card grew by that line 0.7 to 7 s
     * later, as it loaded.
     */
    private void tellProgress() {
        if (!unseen() || clips.direct()) return;
        SessionFacts now = player.facts();
        if (now.durationMs > 0) host.onUnseenProgress(now.positionMs, now.durationMs);
    }

    /** Another card of the app is up, or none is: the card of the sound hears of it. */
    void otherCard(boolean up) {
        soundCard.otherCard(up, player);
    }

    private void onScreenExpired() {
        // The scene that asked for it went under a screen of a session, not its own: appHome.
        if (!soundCard.sceneInFront() && scenes.sceneGone("the scene that asked for it")) return;
        if (player != null && display == null) {
            player.abandon("no screen opened within " + MediaPresenter.SCREEN_LIMIT_MS / 1000
                    + " s");
        }
    }

    private void refresh() {
        if (player == null) return;
        readout.reported(playing, player.state());
        layOver();
        tellProgress();
        if (++refreshes % MEASURES_EVERY == 0) log.info("Player: " + player.measures());
        main.postDelayed(refresh, STATE_INTERVAL_MS);
    }

    @Override public void onVideoSize(LinkPlayer source, int width, int height) {
        if (source != player) return;
        videoWidth = width;
        videoHeight = height;
        MediaPresenter.Screen shown = screens.attached();
        if (shown != null) shown.onVideoSize(width, height);
    }

    @Override public void onPlayerChanged(LinkPlayer source) {
        if (source != player) return;
        readout.reported(playing, source.state());
        scenes.asked(soundCard.playerChanged(source));
        soundCard.preparedSound(source);
        if (source.soundOnly() != soundOnly) {
            soundOnly = !soundOnly;
            log.info("Player: " + (soundOnly ? "a sound without pictures"
                    : "pictures after all") + ", " + source.measures());
            MediaPresenter.Screen shown = screens.attached();
            if (!soundCard.turned(source, soundOnly) && shown != null) {
                shown.onSoundOnly(soundOnly);
            }
        }
        heardMeanwhile(source);
        layOver();
    }

    /** Lets {@code source} play for its sound when {@link SoundInCard#heardMeanwhile} says. */
    private void heardMeanwhile(LinkPlayer source) {
        if (source == null || !soundCard.heardMeanwhile(source)) return;
        log.info("Player: the screen of the music is being left: the clip plays for its sound,"
                + " its screen held");
        source.heardAlone(true);
        if (!clips.direct()) source.presented();
        main.post(heardAloneNow);
    }

    /** Draws the current overlay and updates the device session, even before a screen opens. */
    private void layOver() {
        if (player == null) return;
        Overlay now = onKeptScreen ? KeptScreen.onIt(player.overlay(), player.pictureDrawn())
                : player.overlay();
        presence.changed(unseen() && !clips.direct() ? musicTrack.get()
                : soundCard.inCard() ? new TrackInfo(now.title, "", "") : null, sender.get());
        // Paused no longer: a pause that comes later is the viewer's or the sender's.
        if (!now.paused) pausedAsleep = null;
        if (clips.direct()) soundCard.sayClip(player.soundOverlay(), player.prepared());
        else soundCard.say(now);
        MediaPresenter.Screen shown = screens.attached();
        if (screens.taken() && !now.paused && screens.show(Content.VIDEO)) {
            log.info("Player: told to go on while the device has its screen: it asks for one");
            host.openMediaScreen();
        }
        screenOverlay.show(now, player, onKeptScreen, shown);
    }

    @Override public int loadingReads(LinkPlayer source) {
        return source == player ? readout.loadingReads(playing) : 0;
    }

    @Override public void onPlayerOver(LinkPlayer source) {
        if (source != player) return;
        FailureCause failure = source.failure();
        boolean drawn = source.pictureDrawn();
        if (failure == null) clips.ended();
        boolean unseen = onKeptScreen && !drawn;
        if (failure != null || !keepCard()) release();
        stage.onVideoOver(failure, unseen, drawn);
    }
}
