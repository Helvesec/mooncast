package tv.mooncast.receiver.media;

import java.text.NumberFormat;
import java.util.List;
import java.util.Locale;

/** Speeds offered for a video that can change its playback rate. */
public final class VideoSpeeds {
    public static final List<Float> OPTIONS = List.of(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f);

    private VideoSpeeds() {}

    public static String label(float rate, Locale locale, String normal) {
        return rate == 1f ? normal : NumberFormat.getNumberInstance(locale).format(rate) + "×";
    }
}
