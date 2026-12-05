package tv.mooncast.receiver.media;

import java.util.Locale;

/**
 * The times of a video as its viewer reads them on the screen, as the HUD of the reference layout
 * writes them (the reference layout, formatTime): two digits of minutes and two of
 * seconds, "00:19", and the hours in front from an hour on, "1:02:06". Each time is written
 * on its own: "00:07" of "1:30:00".
 *
 * <p>A sound without pictures keeps the times its bar had before the HUD, the screen of a
 * sound being no part of it: the time played in the form of the length, "0:07" of "45:00",
 * "0:00:07" of "1:30:00" ({@link #soundPlayed}, {@link #soundLength}).
 */
public final class ScreenTimes {
    private static final long HOUR_MS = 3_600_000;

    private ScreenTimes() {}

    /**
     * The time played.
     *
     * @param positionMs where the video is; less than 0 reads as 0, and more than a length
     *        that is known reads as that length
     * @param durationMs the length of the video, 0 or less when it has none
     */
    public static String played(long positionMs, long durationMs) {
        long position = Math.max(0, positionMs);
        if (durationMs > 0) position = Math.min(position, durationMs);
        return clock(position);
    }

    /** The length of a video that has one, written as {@link #played} writes a time. */
    public static String length(long durationMs) {
        return clock(Math.max(0, durationMs));
    }

    /** The time played of a sound without pictures, as {@link #played} brings it in. */
    public static String soundPlayed(long positionMs, long durationMs) {
        long position = Math.max(0, positionMs);
        if (durationMs > 0) position = Math.min(position, durationMs);
        return soundClock(position, Math.max(position, durationMs) >= HOUR_MS);
    }

    /** The length of a sound without pictures, in the form {@link #soundPlayed} gives beside it. */
    public static String soundLength(long durationMs) {
        return soundClock(Math.max(0, durationMs), durationMs >= HOUR_MS);
    }

    /**
     * How far the video is, in thousandths of its length; 0 for a video without a length.
     */
    public static int thousandths(long positionMs, long durationMs) {
        if (durationMs <= 0) return 0;
        return (int) (Math.max(0, Math.min(positionMs, durationMs)) * 1000 / durationMs);
    }

    /** Whole seconds, the ones begun not counted: a clock never shows a second early. */
    private static String clock(long millis) {
        long seconds = millis / 1000;
        long minutes = seconds / 60;
        if (millis < HOUR_MS) {
            return String.format(Locale.ROOT, "%02d:%02d", minutes, seconds % 60);
        }
        return String.format(Locale.ROOT, "%d:%02d:%02d", minutes / 60, minutes % 60,
                seconds % 60);
    }

    /** As {@link #clock}, with one digit of minutes at the least, or with the hours. */
    private static String soundClock(long millis, boolean withHours) {
        long seconds = millis / 1000;
        long minutes = seconds / 60;
        if (!withHours) return String.format(Locale.ROOT, "%d:%02d", minutes, seconds % 60);
        return String.format(Locale.ROOT, "%d:%02d:%02d", minutes / 60, minutes % 60,
                seconds % 60);
    }
}
