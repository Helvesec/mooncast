package tv.mooncast.receiver;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * What the card that offers the remote of the card says: what is gained, then the steps to
 * take on the screen "Ouvrir les réglages" opens, numbered, with the words that screen shows.
 * The complete path is written on the card so the viewer does not have to guess where the
 * service appears in Android's Accessibility screen.
 *
 * <p>The words depend on the screen chosen ({@link RemoteScreens}) and on the general
 * settings of the device: a Philips has its menu "Réglages", whose words were read on one set
 * to French. Between quotes is a word of that screen, or the name of the service, always
 * that of {@code card_remote_name}, which Android shows. The words
 * themselves use short, direct sentences for viewing at television distance, where the card
 * of the music is "l'encadré" / "the box". One is not in the table yet: what leads to the step
 * of the page of the setting ({@code home_remote_lead_page}), for now the exact copy of that
 * of "Paramètres" of another television, which says true there.
 */
final class RemoteWords {
    /** Every text the card may say, for a test that each is in both languages. */
    static final int[] TEXTS = {R.string.home_remote_title, R.string.home_remote_gain,
        R.string.home_remote_lead_page,
        R.string.home_remote_lead_accessibility, R.string.home_remote_lead_android_philips,
        R.string.home_remote_lead_android, R.string.home_remote_lead_settings_philips,
        R.string.home_remote_lead_settings, R.string.home_remote_lead_none_philips,
        R.string.home_remote_lead_none, R.string.home_remote_step_down_to,
        R.string.home_remote_step_enable, R.string.home_remote_step_philips_android,
        R.string.home_remote_step_philips_device, R.string.home_remote_step_android_device,
        R.string.home_remote_step_philips_accessibility,
        R.string.home_remote_step_philips_service, R.string.home_remote_step_philips_on,
        R.string.home_remote_step_look_for, R.string.home_remote_step_choose,
        R.string.home_remote_step_turn_on, R.string.home_remote_warning,
        R.string.home_remote_disclosure_title, R.string.home_remote_disclosure_body,
        R.string.home_remote_detour,
        R.string.home_remote_not_yet_title, R.string.home_remote_again,
        R.string.home_remote_on_title, R.string.home_remote_on_say};

    /**
     * The step on the page of the setting itself: "Activer" and its OK, alone, said in full
     * before the departure, the settings covering the whole screen there.
     */
    private static final int[] PAGE = {R.string.home_remote_step_enable};
    /** The steps on the screen of Accessibility: the service, then "Activer" and its OK. */
    private static final int[] ACCESSIBILITY = {R.string.home_remote_step_down_to,
        R.string.home_remote_step_enable};
    /** The way of a Philips from its menu "Réglages", one line a screen. */
    private static final int[] PHILIPS = {R.string.home_remote_step_philips_android,
        R.string.home_remote_step_philips_device, R.string.home_remote_step_philips_accessibility,
        R.string.home_remote_step_philips_service, R.string.home_remote_step_philips_on};
    /** The way of a Philips from "Paramètres" of Android, the same from its second screen. */
    private static final int[] PHILIPS_ANDROID = {R.string.home_remote_step_android_device,
        R.string.home_remote_step_philips_accessibility,
        R.string.home_remote_step_philips_service, R.string.home_remote_step_philips_on};
    /** The way through the settings of another television, promising no other word. */
    private static final int[] GENERAL = {R.string.home_remote_step_look_for,
        R.string.home_remote_step_choose, R.string.home_remote_step_turn_on};
    /** The steps that name the service. */
    private static final List<Integer> NAMING = Arrays.asList(R.string.home_remote_step_down_to,
            R.string.home_remote_step_philips_service, R.string.home_remote_step_choose);

    /**
     * Between what is gained, or that the screen did not open, and what leads to the steps: an
     * empty line, the clear space the table of the words asks for (20 November 2026, 16 h 23),
     * so that the line before the steps is not read as the end of the sentence.
     */
    static final String APART = "\n\n";

    private RemoteWords() {}

    /**
     * The card that offers the remote of the card, "Ouvrir les réglages" opening {@code screen}, at
     * {@code stage} of the way ({@link RemoteTrip}): what is gained, or that the screen
     * before did not open, and the steps from this one; after a visit, the same steps again.
     * Under the steps, however many, a small line says that the television will show a
     * warning of its own as the setting is turned on.
     */
    static HomeCard card(HomeCard.Texts texts, RemoteScreens.Choice screen,
            RemoteTrip.Stage stage) {
        if (stage == RemoteTrip.Stage.DISCLOSURE) {
            return HomeCard.balanced(HomeCard.Icon.AIRPLAY,
                    texts.of(R.string.home_remote_disclosure_title),
                    texts.of(R.string.home_remote_disclosure_body),
                    Arrays.asList(HomeCard.Action.LATER, HomeCard.Action.OPEN_SETTINGS));
        }
        boolean opens = screen.kind != RemoteScreens.Kind.NONE;
        List<HomeCard.Action> actions = opens
                ? Arrays.asList(HomeCard.Action.LATER, HomeCard.Action.CONTINUE)
                : Collections.singletonList(HomeCard.Action.CONTINUE);
        String warning = texts.of(R.string.home_remote_warning);
        if (stage == RemoteTrip.Stage.NOT_YET) {
            return HomeCard.steps(HomeCard.Icon.AIRPLAY,
                    texts.of(R.string.home_remote_not_yet_title),
                    texts.of(R.string.home_remote_again), steps(texts, screen), warning,
                    actions);
        }
        String first = texts.of(stage == RemoteTrip.Stage.DETOUR ? R.string.home_remote_detour
                : R.string.home_remote_gain);
        return HomeCard.steps(HomeCard.Icon.AIRPLAY, texts.of(R.string.home_remote_title),
                first + APART + texts.of(lead(screen)), steps(texts, screen), warning,
                actions);
    }

    /** "Le réglage est activé": the service is on, and what it gives; "Continuer" alone. */
    static HomeCard on(HomeCard.Texts texts) {
        return HomeCard.balanced(HomeCard.Icon.AIRPLAY, texts.of(R.string.home_remote_on_title),
                texts.of(R.string.home_remote_on_say),
                Collections.singletonList(HomeCard.Action.CONTINUE));
    }

    /** What leads to the steps: the screen that will open, or the settings to open. */
    static int lead(RemoteScreens.Choice screen) {
        boolean philips = screen.philips();
        switch (screen.kind) {
            case SERVICE_PAGE:
                return R.string.home_remote_lead_page;
            case ACCESSIBILITY:
                return R.string.home_remote_lead_accessibility;
            case ANDROID_SETTINGS:
                return philips ? R.string.home_remote_lead_android_philips
                        : R.string.home_remote_lead_android;
            case SETTINGS:
                return philips ? R.string.home_remote_lead_settings_philips
                        : R.string.home_remote_lead_settings;
            default:
                return philips ? R.string.home_remote_lead_none_philips
                        : R.string.home_remote_lead_none;
        }
    }

    /** The steps from the screen of {@code screen}, each with the name of the service it says. */
    static List<String> steps(HomeCard.Texts texts, RemoteScreens.Choice screen) {
        String name = texts.of(R.string.card_remote_name);
        List<String> steps = new ArrayList<>();
        for (int step : steps(screen)) {
            String text = texts.of(step);
            steps.add(NAMING.contains(step) ? String.format(Locale.ROOT, text, name) : text);
        }
        return steps;
    }

    private static int[] steps(RemoteScreens.Choice screen) {
        boolean philips = screen.philips();
        switch (screen.kind) {
            case SERVICE_PAGE:
                return PAGE;
            case ACCESSIBILITY:
                return ACCESSIBILITY;
            case ANDROID_SETTINGS:
                return philips ? PHILIPS_ANDROID : GENERAL;
            default:
                return philips ? PHILIPS : GENERAL;
        }
    }
}
