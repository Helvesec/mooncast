package tv.mooncast.receiver;

import java.util.Locale;

/**
 * The words the viewer is told of an {@link Unshown} in, out of the texts of the app: what
 * could not be shown, what makes the next one show, both in the one line of a toast, and
 * the card of the home screen.
 */
final class UnshownWords {
    /**
     * The texts of the app in the language of the device, each as it is written:
     * {@code Context.getString(int)}. It takes the text alone, so that nothing binds it to
     * the reading of the system that takes arguments: that one reads every text as a
     * format, one asked without arguments as well, and a "%" a translation writes in a
     * sentence then ends the process the moment the viewer is to be told.
     */
    interface Texts {
        String of(int id);
    }

    private UnshownWords() {}

    /**
     * What could not be shown, short (design, state 38): the title of the notification,
     * and the start of the toast.
     */
    static String what(Texts texts, Unshown unshown) {
        switch (unshown.what) {
            case CODE:
                return texts.of(R.string.unshown_code);
            case SESSION_FROM:
                return format(texts.of(R.string.unshown_session_from), unshown.sender);
            default:
                return texts.of(R.string.unshown_session);
        }
    }

    /**
     * What makes the next one show: the text of the notification. It says what is (the
     * the restart wording): what could not be shown is gone, and has to be started again.
     */
    static String remedy(Texts texts, Unshown unshown) {
        return texts.of(unshown.remedy == Unshown.Remedy.OPEN_FIRST
                ? R.string.unshown_open_first : R.string.unshown_allow);
    }

    /**
     * The line of a toast, which cannot be pressed and stays a few seconds (design,
     * state 39): what could not be shown, then to open the app, whose home screen says the
     * rest.
     */
    static String toast(Texts texts, Unshown unshown) {
        return format(texts.of(R.string.unshown_toast), what(texts, unshown));
    }

    /**
     * The title of the card of the home screen (design, state 12): what could not be
     * shown, without the name of the sender, which a title has no room for.
     */
    static String cardTitle(Texts texts, Unshown unshown) {
        return texts.of(unshown.what == Unshown.What.CODE ? R.string.unshown_code
                : R.string.unshown_session);
    }

    /**
     * The sentence of that card: to start again what is gone (the restart wording), from
     * the sender that gave its name.
     */
    static String cardSentence(Texts texts, Unshown unshown) {
        switch (unshown.what) {
            case CODE:
                return texts.of(R.string.home_unshown_code_again);
            case SESSION_FROM:
                return format(texts.of(R.string.home_unshown_again_from), unshown.sender);
            default:
                return texts.of(R.string.home_unshown_again);
        }
    }

    /**
     * A text that is a format, put together as the system does; {@code value}, a name a
     * sender gave or a text of the app, is not read as a format itself.
     */
    private static String format(String text, String value) {
        return String.format(Locale.ROOT, text, value);
    }
}
