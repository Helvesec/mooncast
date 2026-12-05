package tv.mooncast.receiver.media;

import android.content.Context;
import android.os.LocaleList;
import android.view.accessibility.CaptioningManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The caption setting of Android, as far as the choice of a track reads it: whether the
 * viewer asked for captions, and in which language. It is read each time it is asked
 * for, and tells when the viewer changes it, on the main thread. A device without such
 * a setting is one where captions were not asked for.
 */
final class SystemCaptions {
    private final Context app;
    private final CaptioningManager setting;
    private CaptioningManager.CaptioningChangeListener listener;

    SystemCaptions(Context app) {
        this.app = app;
        this.setting = app.getSystemService(CaptioningManager.class);
    }

    CaptionSetting now() {
        List<String> ofDevice = new ArrayList<>();
        LocaleList locales = app.getResources().getConfiguration().getLocales();
        for (int i = 0; i < locales.size(); i++) ofDevice.add(locales.get(i).toLanguageTag());
        Locale named = setting == null ? null : setting.getLocale();
        return CaptionSetting.of(setting != null && setting.isEnabled(),
                named == null ? null : named.toLanguageTag(), ofDevice);
    }

    /** Calls {@code changed} each time captions are turned on or off or change language. */
    void watch(Runnable changed) {
        if (setting == null || listener != null) return;
        listener = new CaptioningManager.CaptioningChangeListener() {
            @Override public void onEnabledChanged(boolean enabled) { changed.run(); }

            @Override public void onLocaleChanged(Locale locale) { changed.run(); }
        };
        setting.addCaptioningChangeListener(listener);
    }

    void close() {
        if (listener != null) setting.removeCaptioningChangeListener(listener);
        listener = null;
    }
}
