package tv.mooncast.receiver;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.Configuration;
import android.os.Build;
import android.os.LocaleList;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The language of the app, for what the service draws or writes itself: the cards it lays
 * over the other apps, its notifications and its toasts. From Android 13 a person may give
 * the app a language of its own (the "app languages" of the settings). The screens of the
 * app always speak it; the service, though, goes back to the language of the device once
 * its configuration changes under it (the screen of a television that settles, a density
 * set at the bench), and a card laid then said "Playing audio" in a French app, or "Sound
 * off on la TV" when the line came later than the card (step 8 of the cards, at the bench);
 * its notification said "Ready to receive". A card is
 * therefore drawn, and a notification or a toast written, in a context that carries the
 * language of the app, asked of Android each time.
 *
 * <p>LocaleManager is reached by its name on Android 13 and later only. The build's API
 * check (bench/api-level.py) examines direct references and their local version guards;
 * reflection is outside that check, so this boundary checks the version itself.
 */
public final class AppLanguage {
    /** The first Android where an app may have a language of its own (Tiramisu). */
    static final int FIRST_APP_LANGUAGE_SDK = 33;

    private AppLanguage() {}

    /**
     * {@code context} when the app has no language of its own, or else a context like it that
     * speaks the language of the app, made anew even when {@code context} speaks it already
     * ({@link #asked}).
     */
    @SuppressLint("AppBundleLocaleChanges") // Language splits are disabled in app/build.gradle.
    public static Context of(Context context) {
        LocaleList app = locales(context);
        Configuration now = context.getResources().getConfiguration();
        List<String> asked = asked(tags(app), tags(now.getLocales()));
        if (asked == null) return context;
        // The language alone: a copy of the whole configuration would hold the context to the
        // screen as it was, and a card laid then kept its size when a telephone turned.
        Configuration spoken = new Configuration();
        spoken.setLocales(LocaleList.forLanguageTags(String.join(",", asked)));
        return context.createConfigurationContext(spoken);
    }

    /**
     * The languages a context that speaks {@code spoken} is to be given, as language tags in
     * their order, for an app given {@code app}; null when it is to be left as it is, only when
     * the app has no language of its own. Otherwise those of the app, then those of the context
     * it does not name, even when the context speaks them first already: a card keeps its
     * context while it is laid, the service goes back to the language of the device at its next
     * change of configuration, and a card drawn in the context of the service itself then wrote
     * "Sound off on la TV" in a French app.
     */
    static List<String> asked(List<String> app, List<String> spoken) {
        if (app.isEmpty()) return null;
        List<String> asked = new ArrayList<>(app);
        for (String language : spoken) {
            if (!asked.contains(language)) asked.add(language);
        }
        return asked;
    }

    /** The tags of {@code locales} in their order; none for null. */
    private static List<String> tags(LocaleList locales) {
        if (locales == null || locales.isEmpty()) return new ArrayList<>();
        return new ArrayList<>(Arrays.asList(locales.toLanguageTags().split(",")));
    }

    /** The languages given to the app, or null when it has none or Android cannot say. */
    private static LocaleList locales(Context context) {
        if (Build.VERSION.SDK_INT < FIRST_APP_LANGUAGE_SDK) return null;
        try {
            Object manager = context.getSystemService(Context.LOCALE_SERVICE);
            if (manager == null) return null;
            Method asked = manager.getClass().getMethod("getApplicationLocales");
            Object locales = asked.invoke(manager);
            return locales instanceof LocaleList ? (LocaleList) locales : null;
        } catch (ReflectiveOperationException | RuntimeException absent) {
            return null;
        }
    }
}
