package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

/**
 * The cards the service lays over the other apps speak the language of the app, asked of
 * Android each time one is laid ({@link AppLanguage}): at the bench, a French app laid a card
 * saying "Playing audio", and "Sound off on la TV". Read from the sources, as Android alone
 * runs them.
 */
public class AppLanguageTest {
    private static String source(String name) throws Exception {
        return new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/" + name + ".java").toPath()),
                StandardCharsets.UTF_8).replaceAll("\\s+", " ");
    }

    private static String build() throws Exception {
        return new String(Files.readAllBytes(new File("build.gradle").toPath()),
                StandardCharsets.UTF_8).replaceAll("\\s+", " ");
    }

    /** An app may have a language of its own from Android 13 (Tiramisu) on. */
    @Test public void anAppHasALanguageOfItsOwnFromAndroid13() {
        assertEquals(33, AppLanguage.FIRST_APP_LANGUAGE_SDK);
    }

    /** Google Play must install every language before the app can select one at runtime. */
    @Test public void theAppBundleKeepsEveryLanguageInTheBaseInstall() throws Exception {
        assertTrue(build().matches(".*bundle \\{ language \\{ enableSplit = false } }.*"));
    }

    private static List<String> tags(String... tags) {
        return Arrays.asList(tags);
    }

    /** An app without a language of its own leaves the context as it is. */
    @Test public void anAppWithoutALanguageLeavesTheContext() {
        assertNull(AppLanguage.asked(Collections.emptyList(), tags("en-US")));
        assertNull(AppLanguage.asked(Collections.emptyList(), tags("fr-FR", "en-US")));
    }

    /**
     * A context that speaks the language of the app already is given a context of its own all
     * the same, which keeps it once the service goes back to the language of the device.
     */
    @Test public void aContextThatSpeaksTheLanguageIsGivenItAgain() {
        assertEquals(tags("fr-FR"), AppLanguage.asked(tags("fr-FR"), tags("fr-FR")));
        assertEquals(tags("fr-FR", "de-DE"),
                AppLanguage.asked(tags("fr-FR", "de-DE"), tags("fr-FR", "de-DE")));
    }

    /**
     * The language of the app followed by those of the device is how Android gives the service
     * its languages until its configuration changes: a card drawn in the service itself then
     * wrote "Sound off on la TV" in a French app.
     * Such a context is given its own context, in the same languages.
     */
    @Test public void theLanguageOfTheAppFollowedByTheDeviceIsGivenItsOwnContext() {
        assertEquals(tags("fr-FR", "en-US"),
                AppLanguage.asked(tags("fr-FR"), tags("fr-FR", "en-US")));
    }

    /**
     * A context that went back to the language of the device, as the service does when its
     * configuration changes (at the bench: "Playing audio" in a French app), is given the
     * language of the app first, and keeps its own after it.
     */
    @Test public void aContextInAnotherLanguageIsGivenTheLanguageOfTheApp() {
        assertEquals(tags("fr-FR", "en-US"), AppLanguage.asked(tags("fr-FR"), tags("en-US")));
        assertEquals(tags("fr-FR"), AppLanguage.asked(tags("fr-FR"), Collections.emptyList()));
        assertEquals(tags("fr-FR", "en-US"),
                AppLanguage.asked(tags("fr-FR"), tags("en-US", "fr-FR")));
        assertEquals(tags("fr-FR", "de-DE", "en-US"),
                AppLanguage.asked(tags("fr-FR", "de-DE"), tags("fr-FR", "en-US")));
    }

    /**
     * The language is asked at each card, of LocaleManager reached by its name behind this
     * boundary's version check, and a card is drawn in a context that speaks it.
     */
    @Test public void theLanguageIsTheOneGivenToTheApp() throws Exception {
        String language = source("AppLanguage");
        assertTrue(language.contains(
                "if (Build.VERSION.SDK_INT < FIRST_APP_LANGUAGE_SDK) return null;"));
        assertTrue(language.contains("context.getSystemService(Context.LOCALE_SERVICE)"));
        assertTrue(language.contains("getMethod(\"getApplicationLocales\")"));
        assertTrue(language.contains(
                "List<String> asked = asked(tags(app), tags(now.getLocales()));"));
        assertTrue(language.contains("if (asked == null) return context;"));
        // The language alone is overridden: a copy of the whole configuration held the card to
        // the screen it was laid on.
        assertTrue(language.contains("Configuration spoken = new Configuration();"));
        assertFalse(language.contains("new Configuration(now)"));
        assertTrue(language.contains(
                "spoken.setLocales(LocaleList.forLanguageTags(String.join(\",\", asked)));"));
        assertTrue(language.contains("return context.createConfigurationContext(spoken);"));
        assertFalse(language.contains("import android.app.LocaleManager"));
        assertFalse(language.contains("LocaleManager.class"));
    }

    /** The boundary notes distinguish reflection from locally guarded direct references. */
    @Test public void theBoundaryNotesDescribeTheCurrentApiCheck() throws Exception {
        String language = source("AppLanguage").split("public final class", 2)[0]
                .replace(" * ", " ");
        assertTrue(language.contains("direct references and their local version guards"));
        assertTrue(language.contains("reflection is outside that check"));
        assertFalse(language.contains("refuses any call"));

        String blur = source("card/WindowBlur").split("public final class", 2)[0]
                .replace(" * ", " ");
        assertTrue(blur.contains("reflection is outside the build's API check"));
        assertTrue(blur.contains("direct calls with local version guards"));
        assertTrue(blur.contains("MusicWindowBlurApi31"));
        assertFalse(blur.contains("a call behind a test of the version included"));
    }

    /**
     * Each window of a card over the other apps builds the context it draws in when it lays
     * the card, not once with the service: its words and the device it names come from it.
     */
    @Test public void eachCardOverTheAppsIsDrawnInTheLanguageOfTheApp() throws Exception {
        for (String window : new String[] {"MusicCardWindow", "SoundCardWindow"}) {
            String text = source(window);
            assertTrue(window, text.contains("Context drawn = new ContextThemeWrapper("
                    + "AppLanguage.of(context), R.style.ReceiverTheme);"));
            assertTrue(window, text.contains("(MusicCard) LayoutInflater.from(drawn)"));
            assertTrue(window, text.contains("Resources resources = drawn.getResources();"));
            assertTrue(window, text.contains("CardWindow.overApps(drawn, card,"));
            assertFalse(window, text.contains("this.context = new ContextThemeWrapper("));
        }
        assertTrue(source("MusicCardWindow").contains(
                "card.follow(music, keys::refreshPlayback, false, DeviceWord.of(drawn));"));
    }

    @Test public void thePlacementStartUsesTheLanguageOfTheApp() throws Exception {
        String notice = source("ServiceNotice");
        int start = notice.indexOf("static Notification placementStart(Service service) {");
        String placement = notice.substring(start, notice.indexOf(".build();", start));
        assertTrue(placement.contains(
                ".setContentTitle(AppLanguage.of(service).getString(R.string.app_name))"));
    }

    /**
     * The notification of the service, its alert of a stream not shown and the toast of that
     * alert speak the language of the app too, asked each time they are written: at the bench,
     * a French app said "Ready to receive" and "Stream from … not shown" once the configuration
     * of the service had changed.
     */
    @Test public void whatTheServiceWritesSpeaksTheLanguageOfTheApp() throws Exception {
        String notice = source("ServiceNotice");
        assertTrue(notice.contains(
                "AppLanguage.of(service).getString(R.string.notification_channel)"));
        int written = notice.indexOf("private Notification notification(Readiness now) {");
        assertTrue(written > 0);
        String notification = notice.substring(written);
        assertTrue(notification.contains("Context words = AppLanguage.of(service);"));
        assertTrue(notification.contains(".setContentText(words.getString(notifiedText))"));
        assertTrue(notification.contains("ScreenOpenAction.of(words, open)"));
        String alerts = source("ScreenAlerts");
        int told = alerts.indexOf("@Override public void tell(Unshown unshown) {");
        assertTrue(told > 0);
        String tell = alerts.substring(told, alerts.indexOf("@Override public void takeBack()"));
        assertTrue(tell.contains("Context words = AppLanguage.of(service);"));
        assertTrue(tell.contains("words.getString(R.string.alert_channel)"));
        assertTrue(tell.contains("UnshownWords.Texts texts = words::getString;"));
        assertTrue(tell.contains("ScreenOpenAction.of(words, home)"));
        assertTrue(alerts.contains("UnshownWords.Texts texts = AppLanguage.of(service)::getString;"
                + " Toast.makeText(service, UnshownWords.toast(texts, unshown),"));
        for (String text : new String[] {notice, alerts}) {
            assertFalse(text.contains("service.getString("));
            assertFalse(text.contains("service::getString"));
        }
    }
}
