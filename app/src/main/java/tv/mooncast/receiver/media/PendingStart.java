package tv.mooncast.receiver.media;

/**
 * Where a video that still loads will start: the position its sender gave with the request,
 * or the one it asked to move to since, which replaces it. The player cannot move before it
 * has loaded the video, so the position waits here.
 *
 * <p>It is also what the sender must read meanwhile. Safari reads the position a few
 * milliseconds after it asked for the video, long before any player has loaded it, and runs
 * its own clock from that reading: told 0, it draws its progress bar at the beginning of a
 * video that will play from the middle.
 */
public final class PendingStart {
    private final double startSeconds;
    private final double startFraction;
    /** The position of a move asked for while the video loads, or -1. */
    private long movedToMs = -1;

    /**
     * @param startSeconds the seconds the sender gave, or NaN when it gave none
     * @param startFraction the share of the duration it gave, from 0 to 1
     */
    public PendingStart(double startSeconds, double startFraction) {
        this.startSeconds = startSeconds;
        this.startFraction = startFraction;
    }

    /** The sender asks for a move before the video is loaded: it will start there instead. */
    public void moveTo(long positionMs) {
        movedToMs = Math.max(0, positionMs);
    }

    /**
     * The position a sender reads while the video loads. No duration is known yet, so a
     * start given only as a share of it reads as the beginning.
     */
    public long whileLoading() {
        return movedToMs >= 0 ? movedToMs
                : StartPosition.millis(startSeconds, startFraction, -1);
    }

    /**
     * The position the player moves to once it has loaded the video.
     *
     * @param durationMs the duration the player found, or 0 or less when it knows none
     */
    public long onceLoaded(long durationMs) {
        if (movedToMs < 0) return StartPosition.millis(startSeconds, startFraction, durationMs);
        return durationMs > 0 ? Math.min(movedToMs, durationMs) : movedToMs;
    }
}
