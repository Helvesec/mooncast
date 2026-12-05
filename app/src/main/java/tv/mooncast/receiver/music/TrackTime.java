package tv.mooncast.receiver.music;

import java.util.Locale;

/** A position or a length of a track as a screen writes it. */
public final class TrackTime {
    private TrackTime() {}

    /** {@code 0:07}, {@code 18:42}, {@code 1:02:03}; an empty text for a time that is unknown. */
    public static String format(long millis) {
        if (millis < 0) return "";
        long seconds = millis / 1000;
        long hours = seconds / 3600;
        long minutes = seconds / 60 % 60;
        return hours > 0
                ? String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds % 60)
                : String.format(Locale.ROOT, "%d:%02d", minutes, seconds % 60);
    }
}
