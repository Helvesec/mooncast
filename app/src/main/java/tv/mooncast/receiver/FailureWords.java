package tv.mooncast.receiver;

import tv.mooncast.receiver.media.FailureCause;

/**
 * What the card of a failure says and offers for each cause a video or a sound failed for,
 * as the design draws it: a sign, a
 * short title, one sentence that says what the viewer can do, and "Close"; for two causes a
 * second button that opens the settings that mend them. A refusal by the server keeps a
 * second line that names what most often causes it (the failure-card wording). The texts are
 * {@code media_failed_*} in the resources, one pair for each cause.
 */
final class FailureWords {
    /** The button that closes the card. */
    static final int CLOSE = R.string.card_close;

    /**
     * The settings a card offers beside "Close", and the button that opens them; the card
     * finds their screen in {@link SettingScreens}. A television that has none shows no
     * button.
     */
    enum Remedy {
        NONE(0),
        /** The network, for a server that cannot be reached. */
        NETWORK(R.string.card_connection),
        /** The date and the time, for a clock that seems wrong. */
        DATE(R.string.failure_date);

        /** The words of its button; 0 for none. */
        final int label;

        Remedy(int label) {
            this.label = label;
        }
    }

    private FailureWords() {}

    /** The title of the card, which names what happened. */
    static int title(FailureCause cause) {
        switch (cause) {
            case UNSUPPORTED: return R.string.media_failed_unsupported;
            case PROTECTED: return R.string.media_failed_protected;
            case REFUSED: return R.string.media_failed_refused;
            case NOT_FOUND: return R.string.media_failed_not_found;
            case UNREACHABLE: return R.string.media_failed_unreachable;
            case CLOCK: return R.string.media_failed_clock;
            case UNTRUSTED: return R.string.media_failed_untrusted;
            default: return R.string.media_failed_other;
        }
    }

    /** The sentence under it. */
    static int hint(FailureCause cause) {
        switch (cause) {
            case UNSUPPORTED: return R.string.media_failed_unsupported_hint;
            case PROTECTED: return R.string.media_failed_protected_hint;
            case REFUSED: return R.string.media_failed_refused_hint;
            case NOT_FOUND: return R.string.media_failed_not_found_hint;
            case UNREACHABLE: return R.string.media_failed_unreachable_hint;
            case CLOCK: return R.string.media_failed_clock_hint;
            case UNTRUSTED: return R.string.media_failed_untrusted_hint;
            default: return R.string.media_failed_other_hint;
        }
    }

    /** A second line under the sentence, or 0 for none. */
    static int more(FailureCause cause) {
        return cause == FailureCause.REFUSED ? R.string.media_failed_refused_more : 0;
    }

    /** The sign above the title. */
    static int icon(FailureCause cause) {
        switch (cause) {
            case PROTECTED:
            case UNTRUSTED:
                return R.drawable.card_lock;
            case UNREACHABLE:
                return R.drawable.card_wifi;
            case CLOCK:
                return R.drawable.card_clock;
            default:
                return R.drawable.card_warning;
        }
    }

    /**
     * Whether the button of {@code label} is the faint one: "Close" is, as the design draws
     * it ("action('Fermer','close',true)", the design), and the remedy beside it is
     * the light one, which does what the card is for.
     */
    static boolean quiet(int label) {
        return label == CLOSE;
    }

    /** What the card offers beside "Close". */
    static Remedy remedy(FailureCause cause) {
        switch (cause) {
            case UNREACHABLE: return Remedy.NETWORK;
            case CLOCK: return Remedy.DATE;
            default: return Remedy.NONE;
        }
    }
}
