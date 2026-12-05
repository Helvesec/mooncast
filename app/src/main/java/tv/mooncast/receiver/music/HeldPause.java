package tv.mooncast.receiver.music;

import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.TrackPlaybackState;

/**
 * A pause that answers the viewer's accepted order, kept against the state its sender
 * contradicts it with. An iPhone playing Spotify answers an accepted DACP pause with
 * "paused" about a third of a second later, then "playing" 15 to 84 ms after it, and closes
 * its stream two seconds later without playing again. Taken at its word, the music looked
 * resumed: its screen closed with the stream and the next OK no longer reached the music.
 * YouTube Music answers with "paused" alone, and "playing" after an accepted play.
 *
 * <p>The sender's "paused" that comes within {@link #BURST_MS} of an accepted PAUSE, or of an
 * accepted PLAY_PAUSE, holds the pause. While it is held, "playing" is not taken within
 * {@link #BURST_MS} of that answer, nor while no stream is open. An accepted PLAY or
 * PLAY_PAUSE, a new stream, or "playing" said later over the open stream (the phone resumed
 * on its own) lets it go; a move of the track changes nothing of it. The state stays the
 * sender's: nothing here pauses or resumes it.
 *
 * <p>Knows nothing of Android; used from the main thread only.
 */
final class HeldPause {
    /**
     * How long after an accepted order the sender's "paused" answers it, and how long after
     * that answer a contradicting "playing" belongs to the same burst.
     */
    static final long BURST_MS = 1_000;
    private static final long BURST_NS = BURST_MS * 1_000_000L;

    /** An accepted order that may pause awaits the sender's answer. */
    private boolean awaited;
    /** When that order was accepted. */
    private long acceptedNs;
    private boolean held;
    /** When the sender's answer started the hold. */
    private long answeredNs;

    /**
     * The sender accepted the viewer's order; a newer order replaces an awaited one. A move of
     * the track ({@link MusicCommand#movesPosition}) neither awaits nor lets go a pause.
     */
    void accepted(MusicCommand command, long nowNs) {
        if (command.movesPosition()) return;
        awaited = command == MusicCommand.PAUSE || command == MusicCommand.PLAY_PAUSE;
        acceptedNs = nowNs;
        if (command == MusicCommand.PLAY || command == MusicCommand.PLAY_PAUSE) held = false;
    }

    /** Whether the sender's state is taken: false for "playing" against a held pause. */
    boolean takes(TrackPlaybackState state, long nowNs, boolean soundOpen) {
        boolean answer = awaited && within(acceptedNs, nowNs);
        awaited = false;
        if (state != TrackPlaybackState.PLAYING) {
            if (answer) {
                held = true;
                answeredNs = nowNs;
            }
            return true;
        }
        if (!held) return true;
        if (!soundOpen || within(answeredNs, nowNs)) return false;
        held = false;
        return true;
    }

    /** A new stream: what it says is its own. */
    void soundOpened() { held = false; }

    void forget() {
        awaited = false;
        held = false;
    }

    private static boolean within(long sinceNs, long nowNs) {
        long elapsed = nowNs - sinceNs;
        return elapsed >= 0 && elapsed < BURST_NS;
    }
}
