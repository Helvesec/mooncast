package tv.mooncast.receiver.playback;

import tv.mooncast.receiver.airplay.SenderClock;

/** The screen stream can no longer be shown; the session it belongs to must end. */
public final class VideoPlaybackException extends Exception {
    private final SenderClock sessionClock;

    public VideoPlaybackException(String message, Throwable cause) {
        this(message, cause, null);
    }

    private VideoPlaybackException(String message, Throwable cause, SenderClock sessionClock) {
        super(message, cause);
        this.sessionClock = sessionClock;
    }

    /** Binds the failure to its session before the renderer releases its lock. */
    public static VideoPlaybackException forSession(Throwable failure, SenderClock sessionClock) {
        return failure instanceof VideoPlaybackException
                ? new VideoPlaybackException(failure.getMessage(), failure.getCause(), sessionClock)
                : new VideoPlaybackException("The video decoder failed", failure, sessionClock);
    }

    /** The session that failed, even if another session has opened before notification. */
    public SenderClock sessionClock() { return sessionClock; }
}
