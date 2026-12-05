package tv.mooncast.receiver;

/**
 * One card of the app on screen at a time. The card of the music floats over every other
 * screen in a window of its own, and nothing told it of the card of a pairing code or of a
 * failure: it lay over them, and hid the sentence of the code and the button of the failure.
 * So did the card of a sound handed over by its address, laid the same way. Each goes while
 * either is up, and comes back
 * after them.
 *
 * <p>A code asked for while the card of a failure says why ends those words: the card of
 * the code came over that card, which was read under its veil until its eight seconds were
 * over (C17). The code is what the viewer has to read now.
 *
 * <p>Used from the main thread only.
 */
final class OneCardAtATime {
    /** What goes under another card and comes back after it: the card of the music, of a sound. */
    interface Under {
        void onOtherCard(boolean up);
    }

    private final Under[] under;
    private final Runnable endFailure;
    private boolean code;
    private boolean failure;
    /** What each of {@link #under} was told last. */
    private boolean told;

    OneCardAtATime(Runnable endFailure, Under... under) {
        this.endFailure = endFailure;
        this.under = under.clone();
    }

    /** A pairing code is shown, or none is any more. */
    void onCode(boolean shown) {
        code = shown;
        if (shown && failure) endFailure.run();
        tell();
    }

    /** The card of a failure says why, or no longer. */
    void onFailure(boolean said) {
        failure = said;
        tell();
    }

    private void tell() {
        boolean up = code || failure;
        if (up == told) return;
        told = up;
        for (Under card : under) card.onOtherCard(up);
    }
}
