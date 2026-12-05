package tv.mooncast.receiver.card;

/**
 * The life of a card in a window of its own ({@link CardWindow}), without Android: where it
 * is, and at each thing asked of it what its windows are to do ({@link Step}). A card is new,
 * then laid and in, then going, hidden under another card of the app, or closed for good.
 * Its windows, once laid, stay laid while it is hidden: they are removed only when it is
 * closed.
 *
 * <p>A going ends in what was asked last that removes the card, else in hiding it: a card
 * that steps aside under another card and is then taken away as it goes is removed at its
 * end. A card called back as it goes comes in again from where it is.
 *
 * <p>Used from the main thread only.
 */
final class CardLife {
    /** What the windows of the card are to do. */
    enum Step {
        /** Nothing. */
        NONE,
        /** Lay the windows, at nothing, and bring the card in once they have drawn. */
        LAY,
        /** Show again the windows of a hidden card, at nothing, and bring it in once drawn. */
        SHOW_AGAIN,
        /** Bring the card in from where it is now. */
        ENTER_FROM_HERE,
        /** Bring the card in from nothing, as a card of its own. */
        ENTER_ANEW,
        /** Take the card away from where it is; {@link #left} says what follows. */
        GO,
        /** Hide the windows at once. */
        HIDE,
        /** Remove the windows at once, then run what follows its removal. */
        REMOVE,
    }

    enum State { NEW, IN, LEAVING, HIDDEN, CLOSED }

    private State state = State.NEW;
    /** Whether its windows were laid, which a hidden card keeps. */
    private boolean laid;
    /** Whether the going under way ends in the removal of the card, else in hiding it. */
    private boolean removes;

    State state() {
        return state;
    }

    /** Whether the card is to be laid now: it never was. */
    boolean laysNow() {
        return state == State.NEW;
    }

    /** Its windows were laid. */
    void laid() {
        laid = true;
        state = State.IN;
    }

    /** The card is taken away: it goes, and is removed at its end. */
    Step leave() {
        switch (state) {
            case IN:
                state = State.LEAVING;
                removes = true;
                return Step.GO;
            case LEAVING:
                removes = true;
                return Step.NONE;
            default:
                // New, hidden or closed: nothing to see go.
                return Step.REMOVE;
        }
    }

    /** The card steps aside under another card of the app: it goes, and is hidden at its end. */
    Step stepAside() {
        switch (state) {
            case IN:
                state = State.LEAVING;
                removes = false;
                return Step.GO;
            case NEW:
            case HIDDEN:
                state = State.HIDDEN;
                return Step.HIDE;
            default:
                // A card that goes goes on as it was asked; a closed card is gone.
                return Step.NONE;
        }
    }

    /** The going of the card ended. */
    Step left() {
        if (state != State.LEAVING) return Step.NONE;
        if (removes) return Step.REMOVE;
        state = State.HIDDEN;
        return Step.HIDE;
    }

    /** The card is hidden at once, without a move. */
    Step hide() {
        if (state == State.CLOSED) return Step.NONE;
        state = State.HIDDEN;
        return Step.HIDE;
    }

    /**
     * The card is called back: going, it turns back from where it is; hidden, it comes in
     * from nothing; never laid, it is laid.
     */
    Step comeBack() {
        switch (state) {
            case NEW:
                return Step.LAY;
            case LEAVING:
                state = State.IN;
                return Step.ENTER_FROM_HERE;
            case HIDDEN:
                if (!laid) {
                    state = State.NEW;
                    return Step.LAY;
                }
                state = State.IN;
                return Step.SHOW_AGAIN;
            default:
                return Step.NONE;
        }
    }

    /**
     * The card comes in as a card of its own, as one that says something new does: from
     * nothing if it is in already, else as {@link #comeBack} says.
     */
    Step comeInAnew() {
        return state == State.IN ? Step.ENTER_ANEW : comeBack();
    }

    /** The card is closed for good; false when it was already. */
    boolean close() {
        if (state == State.CLOSED) return false;
        state = State.CLOSED;
        return true;
    }

    boolean closed() {
        return state == State.CLOSED;
    }

    /**
     * Its windows drew their first frame: whether the card is to come in now. Not when it
     * went or was hidden meanwhile, nor when it moves already.
     */
    boolean comesInOnceDrawn(boolean moving) {
        return state == State.IN && !moving;
    }
}
