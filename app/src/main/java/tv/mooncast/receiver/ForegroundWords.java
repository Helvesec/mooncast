package tv.mooncast.receiver;

/**
 * The texts of the app the card of the home screen tells a {@link ForegroundPlace.Note} in
 * (design, state 13), short: its title and its sentence. The two notes do not read the
 * same: one says what may happen, the other what happened and that it is over.
 */
final class ForegroundWords {
    private ForegroundWords() {}

    /** The title of {@code note}, as a string resource; 0 when there is nothing to say. */
    static int title(ForegroundPlace.Note note) {
        switch (note) {
            case REFUSED: return R.string.home_refused_title;
            case WAS_REFUSED: return R.string.home_was_refused_title;
            default: return 0;
        }
    }

    /** The sentence of {@code note}, as a string resource; 0 when there is nothing to say. */
    static int sentence(ForegroundPlace.Note note) {
        switch (note) {
            case REFUSED: return R.string.home_refused_say;
            case WAS_REFUSED: return R.string.home_was_refused_say;
            default: return 0;
        }
    }
}
