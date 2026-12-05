package tv.mooncast.receiver.music;

import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.airplay.TrackProgress;

/**
 * The screen of a session that only plays sound, a phone that plays its music here: when it
 * opens, what it shows, when it closes.
 *
 * <p>An arriving sound waits a moment before requesting a screen: a mirroring session may open
 * its sound first, then send pictures. Closure or pictures during that delay cancel the request.
 * It does not open over a photo, which keeps the screen while music plays under it, nor over the
 * video its own sender hands over, until the screen is given back. It closes when the session ends
 * or pictures come after all. A sound that closes with nothing after it leaves its track paused
 * ({@link SaidTrack#holdClosedStream}). A seen music video's natural end may return the music
 * screen before sound reopens; that screen closes after three seconds without sound or a known
 * declared pause. Eligibility ends ten seconds after the video, independently of screen closure.
 *
 * <p>Home leaves music in its card; Back ends the session. {@link MusicPresentation} owns
 * that card and the evidence of a presentation. Only an explicit app opening or the first
 * request of a new sender session may dismiss the screensaver; automatic returns never do.
 *
 * <p>Used from the main thread only. {@code A} is the cover as the screen draws it.
 */
public final class NowPlaying<A> {
    /**
     * Delay for a new sound's request, cancelled by closure or pictures. A timely arrival
     * retains its return eligibility through this delay; an already returned screen need not wait.
     */
    public static final long OPEN_DELAY_MS = 1_000;
    /** How long the screen outlives a sound without a known, declared pause. */
    public static final long CLOSE_DELAY_MS = 3_000;
    /** How long the screen or the card says that the viewer turned the sound on again. */
    public static final long RESTORED_SAID_MS = 4_000;

    /** A picture presentation which keeps this session's music underneath it. */
    public interface Holder extends MusicScreenHolder { }

    /** The screen, while it is up; or the card, while it is laid. */
    public interface Screen extends MusicScreen {}

    private final MusicHost host;
    private final Holder holder;
    private final MusicScreenAttachment screen = new MusicScreenAttachment();
    private final MusicPresentation presentation;
    private boolean inSession;
    private boolean soundOpen;
    /** The session showed pictures: it mirrors a screen, and its sound is that of the picture. */
    private boolean pictures;
    /** The viewer left: music stays in its card until the app opens or briefly after a video. */
    private boolean left;
    /** Music is requested, shown or waits under its covering presentation, until it ends. */
    private boolean shown;
    /**
     * What stands in front of the card. The sender's video also keeps the music screen from
     * opening over it; the app's home screen gives the music its own screen instead of a card.
     */
    private final CardCover cover;
    /** Counts what happens to the sound, so that a delay that ends late does nothing. */
    private int turn;
    private final SaidTrack<A> said;
    private final MusicClosure closure;
    private final SongScreenWait songWait;
    /** The silence the viewer lays on the sound with play/pause. */
    private final ViewerSilence silence;
    private final ViewerMusicRemote remote;

    public NowPlaying(MusicHost host, Holder holder) {
        this.host = host;
        this.holder = holder;
        cover = new CardCover(host::later, () -> {
            if (screen.attached == null && !screen.opening) { left = true; settleCard(); }
            return left;
        });
        songWait = new SongScreenWait(host::later, this::end);
        said = new SaidTrack<>(host::later, this::changed, host::audioPosition, host::nanoTime,
                host, () -> inSession && keepsPresentation());
        closure = new MusicClosure(host::later,
                () -> !soundOpen && !knownPaused() && !cover.lent(), this::end,
                () -> { if (!said.holdClosedStream()) end();
                        else if (screenInsteadOfCard()) openOverHome(); else changed(); });
        silence = new ViewerSilence(host, this::changed);
        presentation = new MusicPresentation(host, screen, cover, silence::heardAgain);
        remote = new ViewerMusicRemote(host,
                () -> inSession && (screen.attached != null || presentation.hasCard()),
                silence::silenced, silence::apply,
                command -> said.accepted(command, host.nanoTime()), said.barAim()::abandon);
    }

    /** A session opened, or took over from another one. */
    public void onSessionOpened(String sender) {
        end();
        reset();
        inSession = true;
        screen.newSession();
        said.sender(sender);
    }

    public void onSessionClosed() {
        end();
        reset();
    }

    public void onSoundOpened() {
        songWait.cancel();
        closure.cancel();
        said.soundOpened();
        soundOpen = true;
        int now = ++turn;
        if (!inSession || pictures || (shown && !screenInsteadOfCard())) return;
        CardCover.Arrival arrival = left ? null : cover.arrivalTicket();
        host.later(() -> {
            if (now != turn || !wanted()) return;
            if (cover.arrivalRevoked(arrival)) {
                if (left && !shown) { shown = true; settleCard(); }
                return;
            }
            if (screenInsteadOfCard()) {
                openOverHome();
                return;
            }
            if (shown) return;
            boolean held = cover.lent() || holder.holdsScreen();
            if (!held && cover.claimArrival(arrival)) left = false;
            if (left) {
                // Laid once nothing covers it.
                shown = true;
                settleCard();
                return;
            }
            if (held) return;
            shown = true;
            screen.request(host, screen.requested());
        }, OPEN_DELAY_MS);
    }

    public void onSoundClosed() {
        said.soundClosed();
        soundOpen = false;
        ++turn;
        if (shown && !songWait.waiting()) closure.waitForStream();
    }

    /**
     * The video or the photo of the sender of the session covers it, and has the screen until it
     * gives it back ({@link #onScreenReturned}). A video that fails gives it back while the card
     * of the failure says why ({@link #onOtherCard}). Music paused as its sound closed ends.
     */
    public void onScreenLent() {
        screen.automatic();
        songWait.cancel();
        cover.lent(true);
        if (said.dropClosedStream()) end(); else settleCard();
    }

    /**
     * What covered the music gives its screen back: a hidden screen returns, or one kept from
     * opening is requested. One already visible stays as it is, beneath any card over it.
     * Music previously left in its card returns only after a seen end ({@link CardCover}).
     *
     * <p>A phone closes its sound under a video and reopens it afterwards. A seen music app's
     * natural end may return the music screen while sound is absent: waiting for the new stream
     * would expose the app beneath the closing video. MusicClosure closes this screen after
     * three seconds unless sound opens or a known pause was declared; Home cancels that wait.
     * The ten-second window starts at the video's end, before any wait on its kept screen.
     * A song arriving in that window keeps its eligibility through the ordinary opening delay.
     */
    public void onScreenReturned() {
        boolean seen = cover.seenToItsEnd(left, holder.returnWindow());
        cover.lent(false);
        if (!inSession || pictures) return;
        if (seen) left = false;
        boolean awaitsSong = seen && holder.awaitsSong() && !soundOpen;
        if (!soundOpen && !awaitsSong && !holder.returnsClosedMusic()) {
            end();
            return;
        }
        if (soundOpen && screenInsteadOfCard()) {
            openOverHome(false);
            return;
        }
        if (!shown && (left || !soundOpen && !awaitsSong)) return;
        if (!soundOpen) {
            ++turn;
            if (awaitsSong) songWait.begin();
            closure.waitForSound();
        }
        if (left) {
            settleCard();
            return;
        }
        if (screen.attached == null && screen.opening) return;
        shown = true;
        if (screen.attached == null || screen.hidden) screen.request(host, false);
    }

    /**
     * What shows a video or a photo has something on screen, or nothing any more. The card,
     * a window over every other, goes under it meanwhile, and comes back after it.
     */
    public void onMediaShowing(boolean showing) {
        cover.media(showing);
        // A photo lends nothing: the screen that waited under it is back by itself, not one left.
        if (!showing && !cover.lent() && cover.seenToItsEnd(left, holder.returnWindow()) && left) {
            left = false;
            onScreenReturned();
        } else {
            settleCard();
        }
    }

    /**
     * The sender's video or photo is seen on its screen, or is no longer seen because its
     * viewer left or the device took the screen. Only a seen end brings music back in front.
     * A video merely playing elsewhere must not bring music over the viewer's chosen app.
     */
    public void onMediaSeen(boolean onItsScreen) { cover.seen(onItsScreen); }

    /** Its viewer is leaving that screen, or stays: told before Android stops it, 0.5 s after. */
    public void onMediaLeaving(boolean leaving) { cover.leaving(leaving); }

    /** The device sleeps: the music a video or a photo seen brought back is left again. */
    public void onDeviceAsleep() {
        screen.automatic();
        ++turn;
        if (songWait.waiting()) left = true;
        songWait.expire();
        if (screen.freshOpening()) { left = true; screen.cancelOpening(); settleCard(); }
        cover.asleep();
        if (inSession && !pictures && soundOpen && !shown) {
            left = true;
            shown = true;
            settleCard();
        }
    }

    /** The video of its sender over the music plays on unseen, or is seen: {@link CardCover}. */
    public void onClipUnseen(boolean unseen) {
        if (!inSession || pictures) return;
        if (unseen) {
            cover.seen(false);
            left = true;
            shown = true;
            silence.heardAgain();
        }
        cover.unseen(unseen);
        settleCard();
    }

    /** Play/pause is the music's, but for a video heard alone: {@link CardCover}. */
    public boolean takesPlayPause() { return !cover.unseen(); }

    /**
     * Another card of the app is up, the pairing code or the words of a failure, or none is
     * any more: one card at a time. The card of the music goes meanwhile, and comes back
     * after it; a silence it said stays. The music screen keeps its presentation current
     * underneath the other card.
     */
    public void onOtherCard(boolean up) {
        boolean changed = cover.otherCard() != up;
        cover.otherCard(up);
        if (changed && screen.attached != null) screen.attached.onOtherCard(up);
        settleCard();
    }

    /** Opens the session over the app's home screen when {@link OverHome} permits it. */
    public boolean onAppOpened() { return onAppOpened(true); }

    /** A rebuilt home screen keeps its presentation without inheriting a wake request. */
    public boolean onAppOpened(boolean requested) {
        screen.homeOpened(requested && inSession && (soundOpen || shown));
        if (songWait.cancel()) closure.waitForSound();
        cover.appOpened();
        boolean up = screen.attached != null;
        if (!OverHome.screenAsOpened(wanted(), cover.lent(), holder.holdsScreen(), left,
                screen.opening, up)) {
            if (cover.lent() && holder.holdsScreen()) left = false;
            cover.home(true);
            settleCard();
            presentation.heardUnlessSaid(left, shown);
            return false;
        }
        // The home screen gives way to it: it is no longer in front. A screen up is not
        // attached anew.
        left = false;
        shown = true;
        screen.opening = !up;
        settleCard();
        screen.request(host, requested);
        return true;
    }

    /**
     * The viewer hid the card that held the remote: it goes, and the music plays on with
     * nothing laid over the apps, until {@link CardCover} says. A silence only the card said is
     * heard again. The card of a clip heard alone is not hidden: MoonCast opened again did not
     * bring the video back to its screen on a Philips television (20 November 2026), and
     * hidden it would play on with no way back to it.
     */
    public void onViewerHidTheCard() {
        if (!presentation.hasCard() || cover.unseen()) return;
        cover.hide();
        settleCard();
        presentation.heardUnlessSaid(left, shown);
    }

    /** The home screen of the app is no longer in front: the card may come over what is. */
    public void onHomeLeft() { onHomeLeft(true); }

    /** A rebuild or an internal covering screen does not turn a pending song into a card. */
    public void onHomeLeft(boolean viewerLeft) {
        screen.homeLeft();
        if (viewerLeft && cover.home() && inSession && !pictures && soundOpen && !shown
                && !cover.lent() && !holder.holdsScreen()) {
            left = true;
            cover.revokeArrival();
        }
        cover.home(false);
        settleCard();
    }

    /**
     * The viewer left the video or photo covering the music. Home also leaves its hidden
     * or pending music screen; the card follows when the covering player releases it.
     * Internal screens opened with NO_USER_ACTION do not supply this hint. A music screen
     * already returning in front is also protected from an older media window's stop.
     *
     * @param underTheClip Home on the kept screen also leaves the pending music underneath
     */
    public void onViewerWentElsewhere(boolean underTheClip) {
        if (!inSession || pictures) return;
        if (!underTheClip && screen.returningInFront()) return;
        if (songWait.cancel()) closure.waitForStream();
        cover.revokeArrival();
        screen.cancelOpening();
        left = true;
        if (soundOpen) shown = true;
        Screen hidden = screen.attached;
        screen.attached = null;
        if (hidden != null) hidden.onMusicEnded();
        settleCard();
        presentation.heardUnlessSaid(left, shown);
    }

    /**
     * The viewer left for elsewhere, as Home does, the card of a code or of a failure: the
     * screen of the music it lay over goes with it ({@link CardDeparture}).
     */
    public void onCardLeftForElsewhere() {
        Screen under = screen.attached;
        if (!CardDeparture.leftTheScreen(under != null, under != null && under.uncovered())) {
            return;
        }
        detach(under, true);
        under.onMusicEnded();
    }

    /** The session has pictures to show: the mirror screen is the one it needs. */
    public void onPictures() {
        said.barAim().abandon();
        pictures = true;
        turn++;
        end();
    }

    /**
     * A screen is up and asks for the music.
     *
     * @return false when none was asked for, or what it was asked for is over meanwhile: it
     *         then has no reason to stay
     */
    public boolean attach(Screen up) {
        return presentation.attach(up, inSession && !pictures, shown, left);
    }

    /** A delayed Android instance may only attach to the request that created it. */
    public boolean attach(Screen up, long request) { return screen.matches(request) && attach(up); }

    /** Android rebuilds this screen; its replacement keeps the same presentation. */
    public void recreating(Screen gone, boolean viewerLeft) { screen.recreate(gone, viewerLeft); }

    /** The screen is shown again, after something hid it ({@link #onScreenHidden}). */
    public void onScreenSeen(Screen seen) { screen.seen(seen); }

    /**
     * The screen is no longer shown. Only a viewer leaves it: by closing it, or by
     * bringing something else to the front, as Home does. Anything else that hides it, a television
     * that goes to sleep or its screensaver, leaves it the screen of the music: it is still told
     * what changes and when the music ends, and shows the track again when it is seen again.
     *
     * @param closing the screen is being closed
     * @param viewerWentElsewhere the viewer brought something else to the front
     * @return true when the screen has nothing to wait for and is to go: the viewer left
     *         it, or it is not the screen of the music any more; false when it is only
     *         hidden, and stays
     */
    public boolean onScreenHidden(Screen hidden, boolean closing, boolean viewerWentElsewhere) {
        if (!screen.hide(hidden, closing || viewerWentElsewhere)) return false;
        detach(hidden, true);
        return true;
    }

    /**
     * A screen is gone.
     *
     * @param viewerLeft the viewer left it, as opposed to the screen closing by itself; the
     *        sound then goes on in the card, until the app is opened again
     */
    public void detach(Screen gone, boolean viewerLeft) {
        if (screen.attached != gone) return;
        if (viewerLeft) said.barAim().cancelSilence("left");
        screen.attached = null;
        if (viewerLeft && inSession) {
            if (songWait.cancel()) closure.waitForStream();
            cover.revokeArrival();
            left = true;
        } else {
            if (cover.leftOnceGone()) left = true;
            shown = false;
        }
        if (wanted() && screenInsteadOfCard()) {
            openOverHome();
            return;
        }
        settleCard();
        presentation.heardUnlessSaid(left, shown);
    }

    public void onTrackInfo(TrackInfo told) { onTrackInfo(told, System.nanoTime()); }

    public void onTrackInfo(TrackInfo told, long nowNs) {
        if (!inSession) return;
        said.track(told, nowNs);
        changed();
    }

    /** {@code cover} is null when the track has none. */
    public void onArtwork(A cover) {
        if (!inSession) return;
        said.artwork(cover);
        changed();
    }
    public void onPlaybackState(TrackPlaybackState state, long nowNs) {
        if (!inSession || pictures) return;
        if (said.state(state, nowNs, soundOpen) && shown && !soundOpen && !songWait.waiting())
            closure.waitForStream();
        changed();
    }

    public void onProgress(TrackProgress told, long nowNs) { onProgress(told, nowNs, null); }
    public void onProgress(TrackProgress told, long nowNs, tv.mooncast.receiver.playback.SeekOutputGain.Anchor anchor) {
        if (inSession) said.progress(told, nowNs, anchor);
    }

    /** An explicit transport order keeps its meaning independently of the remote key. */
    public void onViewerCommand(MusicCommand command) { remote.command(command); }

    /** Routes media, card and OK key codes without predicting the sender's state or position. */
    public void onViewerKey(int keyCode) {
        if (tv.mooncast.receiver.keys.OkPress.isOk(keyCode)) said.barAim().cancelSilence("ok");
        remote.key(keyCode, said.toggle(closure.awaitsStream(), host.nanoTime()));
    }

    /** Advances local clip time; streamed music follows its played output samples. */
    public void tick(long nowNs, boolean sound) { said.tick(nowNs, sound && soundOpen); }

    public boolean timesShown() { return said.timesShown(); }
    public boolean timesExpected() { return said.timesExpected(); }
    public void onVideoStarted(boolean follows) { said.videoStarted(follows); }

    /** One gesture target shared by the screen and card. */
    public BarAim barAim() { return said.barAim(); }

    /** Where the track is, or -1 when the sender never said: {@link TrackClock}. */
    public long positionMs() { return said.clock().positionMs(); }

    /** The length of the track; 0 when unknown. */
    public long durationMs() { return said.clock().durationMs(); }

    /** The report underlying this position; a future anchor waits until its sound plays. */
    public TrackProgress progressReport() { return said.clock().report(); }

    /** Never null; empty texts when the sender said nothing of its track. */
    public TrackInfo track() { return said.track(); }

    public A artwork() { return said.artwork(); }

    /** The missing cover still has time to arrive; words and playback are already current. */
    public boolean artworkWaiting() { return said.artworkWaiting(); }

    /**
     * Lets go of the cover when nothing will show it: the session mirrors a screen. The screen or
     * the card may show it again for as long as the music goes on. For a host that runs short of
     * memory. The cover of the next track is kept again when its sender gives it.
     *
     * @return the cover that was let go, or null when none was, or the one there is may
     *         still be shown
     */
    public A forgetUnseenArtwork() { return pictures ? said.forgetArtwork() : null; }

    public String senderName() { return said.senderName(); }
    public boolean silenced() { return silence.silenced(); }

    /** Whether the viewer turned the sound on again a moment ago. */
    public boolean restored() { return silence.restored(); }

    public boolean soundOpen() { return soundOpen; }

    /** An identified track is explicitly paused in this session, rather than mirroring. */
    public boolean knownPaused() { return inSession && !pictures && said.knownPaused(); }

    /** A presentation retains focus while shown, or waiting under its temporary cover. */
    public boolean keepsPresentation() {
        return presentation.kept(inSession && !pictures, shown, left);
    }

    /** A declared pause can wait for its first screen until the original arrival ends. */
    public boolean awaitsPresentation() {
        return inSession && !pictures && shown && screen.opening && said.pauseSaid();
    }

    private boolean wanted() {
        return inSession && !pictures && (soundOpen || (shown && knownPaused()));
    }

    /** The rule of {@link OverHome}, read from what this knows now. */
    private boolean screenInsteadOfCard() {
        return OverHome.screenInsteadOfCard(left, cover.home(), cover.lent(), holder.holdsScreen());
    }

    /** Asks for the screen of the music over the home screen of the app. */
    private void openOverHome() { openOverHome(screen.requested()); }

    private void openOverHome(boolean requested) {
        left = false;
        shown = true;
        screen.request(host, requested);
    }

    /** Wake permission of the request the host is delivering now, not a stored user action. */
    public boolean screenWakeRequested() { return screen.wakeRequested(); }

    /** Identity carried by Android across creation, reconstruction and a delayed binding. */
    public long screenRequestId() { return screen.requestId(); }

    public void onScreenRequestAsleep(long request) {
        if (screen.matches(request)) onDeviceAsleep();
    }

    /** A Home received before binding still leaves this request, never a later one. */
    public void onScreenRequestLeft(long request) {
        if (!inSession || pictures || !screen.leaveRequest(request)) return;
        shown = true;
        onViewerWentElsewhere(true);
        if (!soundOpen) closure.waitForStream();
    }

    private void changed() {
        closure.changed(knownPaused(), shown && !soundOpen);
        presentation.changed();
    }

    /** Updates the screen or card's presence and the audio focus it retains. */
    private void settleCard() { presentation.settle(inSession && !pictures, shown, left); }

    private void end() {
        songWait.cancel();
        if (cover.leftOnceGone()) left = true;
        closure.cancel();
        cover.somethingElseBegins();
        screen.cancelOpening();
        shown = false;
        presentation.ended();
        Screen ending = screen.attached;
        screen.attached = null;
        if (ending != null) ending.onMusicEnded();
        settleCard();
        silence.heardAgain();
    }

    private void reset() {
        screen.forgetRequest();
        remote.forget();
        closure.forget();
        turn++;
        inSession = false;
        soundOpen = false;
        pictures = false;
        left = false;
        shown = false;
        cover.forget();
        screen.cancelOpening();
        silence.forget();
        said.forget();
        silence.heardAgain();
    }
}
