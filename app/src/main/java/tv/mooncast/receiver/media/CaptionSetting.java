package tv.mooncast.receiver.media;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * What the caption setting of Android asks of a video, as far as the choice of a track
 * goes: captions or none, and in which languages. The app has no setting of its own for
 * this. How captions look is the app's own setting ({@link SubtitleStyle}).
 */
final class CaptionSetting {
    /** The viewer asked for captions. */
    final boolean on;
    /**
     * The languages the viewer reads, the most wanted first: the one the setting names,
     * when it names one, then those of the device.
     */
    final List<String> languages;

    CaptionSetting(boolean on, List<String> languages) {
        this.on = on;
        this.languages = Collections.unmodifiableList(new ArrayList<>(languages));
    }

    /**
     * @param named the language the setting names, or null when it leaves it to the
     *        device
     * @param ofDevice the languages of the device, the first one first
     */
    static CaptionSetting of(boolean on, String named, List<String> ofDevice) {
        List<String> languages = new ArrayList<>();
        if (named != null && !named.trim().isEmpty()) languages.add(named.trim());
        for (String language : ofDevice) {
            if (!languages.contains(language)) languages.add(language);
        }
        return new CaptionSetting(on, languages);
    }

    @Override public boolean equals(Object other) {
        return other instanceof CaptionSetting && on == ((CaptionSetting) other).on
                && languages.equals(((CaptionSetting) other).languages);
    }

    @Override public int hashCode() { return languages.hashCode() * 2 + (on ? 1 : 0); }

    @Override public String toString() {
        return "captions " + (on ? "on" : "off") + ", languages " + languages;
    }
}
