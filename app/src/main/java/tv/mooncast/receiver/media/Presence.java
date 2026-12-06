package tv.mooncast.receiver.media;

import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.music.SharedFocus;
import tv.mooncast.receiver.music.SoundFocus;

/**
 * What a video or a sound played from its address has on the device beside its screen,
 * for as long as it lasts: a media session, and the audio focus.
 *
 * <p>The session is how the rest of the device knows that something plays here, what and
 * how far, and how it gives it orders without the screen: an assistant told to pause, a
 * remote whose keys reach no window, the screen itself when something of the system is
 * over it. It opens when a video is asked for and closes with its player: a video that
 * failed or was stopped leaves nothing behind that a key could still reach. A
 * music clip in a card keeps the same presence briefly for its successor; permanent
 * focus loss and Stop still end it during that gap. What
 * the session says is the rule of {@link SessionFacts}. The orders it receives are
 * carried out as the keys of the screen are: they are the same {@link ViewerCommand}s.
 *
 * <p>The focus is asked for when the video is asked for, so that another app that plays
 * goes quiet, and given back when the presence ends, after any retained clip gap.
 * A refused request leaves playback silent. A temporary loss pauses the video
 * until the focus comes back, unless its viewer or sender paused it meanwhile. A
 * permanent loss yields the media and its sender session to the app taking the sound. The focus is the receiver's one
 * share of it ({@link SharedFocus}), held together with the sound of a session.
 *
 * <p>It knows nothing of Android, so that what is opened, said, asked for and given back
 * is tested with a session and a focus that only note it. Used from the main thread only.
 */
final class Presence implements SharedFocus.Listener {
    /** The media session of the device, as far as one video uses it. */
    interface Session {
        /** Publishes the first facts before making the session active on the device. */
        void open(SessionFacts initial);

        void say(SessionFacts facts);

        void close();
    }

    /** A presence that is nowhere: for a presenter that was given none. */
    static Presence none(MainThread main) {
        return new Presence(main, new Session() {
            @Override public void open(SessionFacts initial) {}

            @Override public void say(SessionFacts facts) {}

            @Override public void close() {}
        }, new SoundFocus.Platform() {
            @Override public boolean request() { return true; }

            @Override public void abandon() {}
        }, ReceiverLog.NONE, () -> {}, () -> {});
    }

    private final MainThread main;
    private final Session session;
    private final SoundFocus.Platform focus;
    private final ReceiverLog log;
    private final Runnable yieldPlayback;
    private final Runnable yieldReleasedSession;
    /** The player of the video the session is open for, or null. */
    private LinkPlayer player;
    private boolean active;
    private boolean momentaryLoss;
    /** What the session was last told, and when; null when it was told nothing yet. */
    private SessionFacts said;
    private long saidAtMs;
    /** The focus was asked for, granted, and neither given back nor taken for good. */
    private boolean focusHeld;

    Presence(MainThread main, Session session, SoundFocus.Platform focus, ReceiverLog log,
            Runnable yieldPlayback, Runnable yieldReleasedSession) {
        this.main = main;
        this.session = session;
        this.focus = focus;
        this.log = log;
        this.yieldPlayback = yieldPlayback;
        this.yieldReleasedSession = yieldReleasedSession;
    }

    /**
     * A video was asked for: its session opens with the initial loading facts already
     * published, before the focus is asked for or the screen covers another app.
     */
    void opened(LinkPlayer opened) {
        closed();
        player = opened;
        active = true;
        focus.beginPlaybackArrival();
        opened.whenReadyToPlay(focus::readyToPlay);
        opened.whenPresented(focus::arrived);
        said = opened.facts();
        saidAtMs = main.nowMs();
        session.open(said);
        log.info("Media session opened");
        ask();
    }

    /** Keep the session and focus while no clip plays; a permanent loss still yields. */
    void betweenClips() {
        player = null;
        focus.cancelArrival();
        if (!active) return;
        pauseBetweenClips(false);
    }

    void pauseBetweenClips(boolean paused) {
        if (!active) return;
        said = said.waitingForClip(paused);
        saidAtMs = main.nowMs();
        session.say(said);
    }

    /** The held focus already presents this bubble; a new clip is not a new arrival. */
    void followed(LinkPlayer opened) {
        player = opened;
        said = opened.facts();
        saidAtMs = main.nowMs();
        audible(focusHeld && focus.canPlaySound());
        if (momentaryLoss) opened.focus(true);
    }

    /**
     * Something of the video may have changed; nothing is said when nothing has.
     *
     * @param named the track the card of MoonCast that shows the video names, which the
     *        session says as well ({@link SessionFacts#namedAs}); null when the video is
     *        named as it says itself
     * @param sender the name of the sender that card shows, or null for none
     */
    void changed(TrackInfo named, String sender) {
        if (player == null) return;
        SessionFacts now = named == null ? player.facts()
                : player.facts().namedAs(named, sender);
        long nowMs = main.nowMs();
        if (!now.news(said, nowMs - saidAtMs)) return;
        // A refused request may be tried again when playback starts.
        if (now.status == PlaybackStatus.PLAYING && !focusHeld
                && (said == null || said.status != PlaybackStatus.PLAYING)) {
            ask();
        }
        said = now;
        saidAtMs = nowMs;
        session.say(now);
    }

    /** The player of the video is gone, whatever the reason. */
    void closed() {
        if (!active) return;
        active = false;
        player = null;
        momentaryLoss = false;
        said = null;
        session.close();
        log.info("Media session closed");
        if (focusHeld) focus.abandon();
        focusHeld = false;
        focus.cancelArrival();
    }

    private void ask() {
        focusHeld = focus.request();
        audible(focusHeld && focus.canPlaySound());
    }

    private void audible(boolean value) {
        if (player != null) player.heard(PlayerSound.focus(value));
    }

    /** A refused reclaim ends a transient pause with the output still silent. */
    @Override public void onRequestRefused() {
        audible(false);
        if (momentaryLoss && player != null) player.focus(false);
        momentaryLoss = false;
        focusHeld = false;
    }

    @Override public void onWaitingForFocus() { audible(false); }

    @Override public void onFocusReclaimed() { audible(true); }

    /** Closing cleared the player already, but its sender session may still have to yield. */
    @Override public void onAbandonedWithLoss() {
        focusHeld = false;
        yieldReleasedSession.run();
    }

    @Override public void onLost() {
        focusHeld = false;
        if (!active) return;
        audible(false);
        log.info("The audio focus is gone for good: the media and its session end");
        yieldPlayback.run();
    }

    @Override public void onLostForAMoment() {
        momentaryLoss = active;
        audible(false);
        if (player == null) return;
        log.info("The video pauses until the audio focus is back");
        player.focus(true);
    }

    @Override public void onRegained() {
        momentaryLoss = false;
        audible(true);
        if (player != null) player.focus(false);
    }
}
