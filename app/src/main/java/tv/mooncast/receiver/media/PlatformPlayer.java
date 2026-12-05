package tv.mooncast.receiver.media;

import android.view.SurfaceHolder;
import java.io.IOException;

/**
 * A player, as far as one video played from its address uses it. It is what
 * {@link LinkPlayer} gives its orders to and hears from; the app gives one of its two
 * players ({@link PlayerEngine}), a test gives one that only notes what it is told, so that an order which no
 * longer reaches the player fails a test and not only a trial on a device.
 *
 * <p>A player reports in the words of the receiver, not in numbers of its own: each
 * one knows what its numbers mean, and the rules that hear the reports are the same
 * whichever player speaks. What the player itself said goes along as text, for the log.
 *
 * <p>Every method may throw a {@link RuntimeException} when the player refuses.
 */
interface PlatformPlayer {
    /** What the player reports, on the main thread. */
    interface Reports {
        /**
         * The video is loaded.
         *
         * @param durationMs its length, or 0 or less when the player knows none
         * @param width the width of its pictures, 0 when it has none or none is known yet
         */
        void onLoaded(long durationMs, int width, int height);

        /** A move that was asked for is done. */
        void onMoved();

        /**
         * A piece of news.
         *
         * @param said how the player itself said it, for the log
         */
        void onNews(PlayerNews news, String said);

        /** How much of the duration is loaded, counted from its beginning. */
        void onBuffered(int percent);

        void onPictureSize(int width, int height);

        /** A video track exists, even when decoding it is deliberately disabled. */
        default void onVideoTrack() { }

        /**
         * What the video or the sound carries as its title, for its screen; null when
         * it carries none after all. Never its address: see {@link MediaTitle}.
         */
        void onTitle(String title);

        /**
         * The tracks the video plays, as far as the player knows them, for its HUD; told
         * when they change. The player of the platform tells none.
         */
        void onTracks(HudTracks played);

        void onEnd();

        /**
         * The player gave the video up.
         *
         * @param cause why, as far as the viewer is told
         * @param said what broke, as the player itself said it, for the log
         */
        void onError(FailureCause cause, String said);
    }

    /** Makes the player of one video. */
    interface Factory {
        PlatformPlayer create(Reports reports);
    }

    /** @param gain from 0 (silent) to 1 (full) */
    void setVolume(float gain);

    /** Starts loading; {@link Reports#onLoaded} follows. */
    void load(String location) throws IOException;

    /**
     * Loads again, from where it stands, the video it gave up
     * ({@link Reports#onError}) after it had loaded it: the news that it has data again
     * follows, or another failure. Nothing it was told before is told again: its
     * volume, its screen, its speed and whether it runs are as they were.
     *
     * @return false when this player cannot, and the video stays given up
     */
    boolean loadAgain();

    /** Gives the screen to draw on, or takes it away with null. */
    void setDisplay(SurfaceHolder holder);

    /**
     * Decodes pictures only when needed. The platform player kept for comparison cannot
     * release its video decoder separately; media3 disables its video track selection.
     */
    default void setPicturesNeeded(boolean needed) { }

    /** Moves to the picture closest to a position; {@link Reports#onMoved} follows. */
    void seekTo(long positionMs);

    void start();

    void pause();

    /** Sets the playback rate with unchanged audio pitch. */
    void setSpeed(float speed);

    /** True when the source still produces new media, even if its current window has a length. */
    default boolean isLive() { return false; }

    long positionMs();

    /**
     * The earliest position a move may go to, counted as {@link #positionMs}: 0 for a
     * file, the first thing a stream that is still being made keeps now. Asked, as
     * {@link #latestMs} and {@link #positionMs} are, of a video that is loaded
     * ({@link Reports#onLoaded}) and of no other: a player has nothing to say before,
     * and the player of the platform takes the question itself for a failure.
     */
    long earliestMs();

    /**
     * The latest position a move may go to: the end of what has one, the place where a
     * stream that is still being made is played live. Less than {@link #earliestMs}
     * when the player knows none.
     */
    long latestMs();

    /**
     * How many pictures it dropped, decoded too late to be shown, that no report said yet
     * ({@link PlayerNews#SLOW}); 0 for a player that does not count them. Asked before it is
     * released, which is when what it would say of them as it stops is no longer heard.
     */
    default int droppedUnsaid() { return 0; }

    void release();
}
