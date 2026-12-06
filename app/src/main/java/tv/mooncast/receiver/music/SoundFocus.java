package tv.mooncast.receiver.music;

/**
 * The audio focus of the device, for the sound of a session: asked for when the sound opens
 * and kept while its music presentation waits for another stream, including an announced
 * pause. Giving back that presentation releases its retained share.
 *
 * <p>The focus is asked for as one that will be given back, which is what makes the other
 * app wait for it instead of stopping for good. When another app takes it for a moment, a
 * voice that speaks, the sound of the session is silenced until it comes back; when another
 * app takes it for good, it plays instead of the sender, and the session ends: its sender
 * then sees that this device no longer plays for it.
 *
 * <p>Used from the main thread only.
 */
public final class SoundFocus implements SharedFocus.Listener {
    /** The audio focus as the platform gives it. */
    public interface Platform {
        /** A new playback is to bring its screen in front, or choose to play without one. */
        default void beginArrival() {}

        /** A player is not presented until it is prepared with a screen, or heard without one. */
        default void beginPlaybackArrival() { beginArrival(); }

        /** A sound can start if focus returns, or must wait for its data or presentation. */
        default void readyToPlay(boolean ready) {}

        /** Its presentation is ready, including a sound deliberately shown without a screen. */
        default void arrived() {}

        /** That presentation was cancelled: it must never take the focus back later. */
        default void cancelArrival() {}

        /** Whether the original arrival can still retain a waiting presentation. */
        default boolean awaitingArrival() { return false; }

        /** @return true when the request is held or pending and can still be cancelled */
        boolean request();

        /** An accepted share may still be waiting for a grant or for the focus to return. */
        default boolean canPlaySound() { return true; }

        void abandon();
    }

    /** The sound of the session. */
    public interface Sound {
        void silence(boolean silenced);

        /** Ends the session that plays. */
        void end();
    }

    private final Platform platform;
    private final Sound sound;
    private boolean playing;
    private boolean held;
    private boolean presented;
    private boolean pending;
    private boolean yielded;
    private boolean silenced;

    public SoundFocus(Platform platform, Sound sound) {
        this.platform = platform;
        this.sound = sound;
    }

    /** The sound is heard only after the session's focus is granted. */
    public void onSoundOpened() {
        playing = true;
        yielded = false;
        pending = false;
        if (!held) ask();
    }

    private void ask() {
        held = platform.request();
        silence(!held || !platform.canPlaySound());
    }

    /** Playback yielded before the core closes its stream: give back focus, but stay silent. */
    public void onPlaybackTaken() { release(true); }

    /** The session itself is gone: a retained loss must not end its replacement. */
    public void onSessionClosed() { release(false); }

    private void release(boolean keepSilent) {
        boolean abandon = held;
        held = false;
        playing = false;
        presented = false;
        pending = false;
        yielded = true;
        silence(keepSilent);
        if (abandon) platform.abandon();
    }

    /** The session ended, or there is no presentation left to retain its focus. */
    public void onSoundClosed() { onSoundClosed(false); }

    /** A closed stream leaves its share with the music that stays. */
    public void onSoundClosed(boolean presentationStays) {
        onSoundClosed(presentationStays, false);
    }

    public void onSoundClosed(boolean presentationStays, boolean awaitingScreen) {
        playing = false;
        yielded = false;
        keepPresentation(presentationStays, awaitingScreen);
    }

    public void keepPresentation(boolean presentationStays) {
        keepPresentation(presentationStays, false);
    }

    /** A presentation shown again asks once, without beginning another protected arrival. */
    public void keepPresentation(boolean presentationStays, boolean awaitingScreen) {
        boolean appeared = presentationStays && !presented;
        presented = presentationStays;
        pending = awaitingScreen;
        if (pending) pending = platform.awaitingArrival();
        if (appeared && !playing && !held && !yielded) {
            platform.cancelArrival();
            if (yielded) return;
            ask();
        }
        settle();
    }

    /** A dropped screen request cannot retain the share after its original arrival. */
    @Override public void onArrivalEnded() {
        pending = false;
        settle();
    }

    @Override public void onArrivedAfterRefusal() {
        if (playing && !held && !yielded) ask();
    }

    private void settle() {
        if (playing || presented || pending) return;
        boolean abandon = held;
        held = false;
        if (abandon) platform.abandon();
        if (!yielded) silence(false);
    }

    /** Another app took the focus for a moment. */
    @Override public void onLostForAMoment() {
        if (!yielded && (playing || presented || pending)) silence(true);
    }

    @Override public void onWaitingForFocus() { onLostForAMoment(); }
    @Override public void onFocusReclaimed() { onRegained(); }

    /** The focus came back. */
    @Override public void onRegained() {
        if (!yielded && held && (playing || presented || pending)) silence(false);
    }

    /** Another app took the focus for good: it is heard now, and the session ends. */
    @Override public void onLost() {
        if (!held) return;
        held = false;
        boolean active = playing || presented || pending;
        presented = false;
        pending = false;
        if (!active) return;
        yieldToOtherApp();
    }

    /** The stream closed before presentation: the loss still belongs to its session. */
    @Override public void onAbandonedWithLoss() {
        if (!yielded) yieldToOtherApp();
    }

    private void yieldToOtherApp() {
        held = false;
        presented = false;
        pending = false;
        yielded = true;
        silence(true);
        sound.end();
    }

    /** A refused arrival leaves the sound silent, with no focus to give back. */
    @Override public void onRequestRefused() {
        held = false;
        pending = false;
        silence(true);
    }

    public boolean held() { return held; }
    public boolean canPlaySound() {
        return playing && held && !silenced && platform.canPlaySound();
    }

    private void silence(boolean value) {
        if (silenced == value) return;
        silenced = value;
        sound.silence(value);
    }
}
