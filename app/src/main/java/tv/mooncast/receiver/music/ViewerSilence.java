package tv.mooncast.receiver.music;

import tv.mooncast.receiver.airplay.MusicCommand;

/**
 * The silence the viewer lays on the sound of this device with play/pause, for
 * {@link NowPlaying}: whether the sound is off, and the moment during which it is said that
 * the sound is back. Used from the main thread only.
 */
final class ViewerSilence {
    private final MusicHost host;
    /** Tells what shows the music that what it says changed. */
    private final Runnable changed;
    private boolean silenced;
    /** The viewer turned the sound on again a moment ago, and that is said. */
    private boolean restored;
    /** Counts the times the sound was turned on again, so that a late delay does nothing. */
    private int restoredTurn;

    ViewerSilence(MusicHost host, Runnable changed) {
        this.host = host;
        this.changed = changed;
    }

    /** A toggle follows local silence; explicit play and pause remain idempotent. */
    boolean apply(MusicCommand command) {
        if (command != null && silenced == (command == MusicCommand.PAUSE)) return false;
        toggle();
        return true;
    }

    /** Turns the sound of this device off, or back on and says so for a moment. */
    void toggle() {
        silenced = !silenced;
        restored = !silenced;
        int now = ++restoredTurn;
        host.onViewerSilenced(silenced);
        if (restored) {
            host.later(() -> {
                if (now != restoredTurn) return;
                restored = false;
                changed.run();
            }, NowPlaying.RESTORED_SAID_MS);
        }
        changed.run();
    }

    /** A sound silenced by the viewer is heard again once no screen says it is silenced. */
    void heardAgain() {
        if (!silenced) return;
        silenced = false;
        host.onViewerSilenced(false);
    }

    /** The session is over: a sound turned on again is no longer said. */
    void forget() {
        restored = false;
        restoredTurn++;
    }

    boolean silenced() { return silenced; }

    boolean restored() { return restored; }
}
