package tv.mooncast.receiver;

import android.content.Context;
import android.content.SharedPreferences;
import tv.mooncast.receiver.media.SubtitleStyle;

/**
 * The look of subtitles the viewer chose, kept in the app's own preferences across
 * restarts: what the side panel of the subtitles saves and every caption on the screen
 * reads, at once and for every later video. The caption setting of Android has no say in
 * it. Used on the main thread.
 */
final class SubtitleStyles {
    static final String FILE = "mooncast";
    static final String KEY = "subtitle.style";

    private final SharedPreferences preferences;
    /** Held here: the preferences keep their listeners only weakly. */
    private SharedPreferences.OnSharedPreferenceChangeListener listener;

    SubtitleStyles(Context context) {
        preferences = context.getApplicationContext().getSharedPreferences(FILE,
                Context.MODE_PRIVATE);
    }

    SubtitleStyle now() { return SubtitleStyle.decode(preferences.getString(KEY, null)); }

    void save(SubtitleStyle style) {
        if (style.equals(now())) return;
        preferences.edit().putString(KEY, style.encode()).apply();
    }

    /** Calls {@code changed} each time the style is saved anew, until {@link #close}. */
    void watch(Runnable changed) {
        close();
        listener = (saved, key) -> {
            if (KEY.equals(key)) changed.run();
        };
        preferences.registerOnSharedPreferenceChangeListener(listener);
    }

    void close() {
        if (listener != null) preferences.unregisterOnSharedPreferenceChangeListener(listener);
        listener = null;
    }
}
