package tv.mooncast.receiver;

/**
 * Where the card of the music laid over the other apps ({@link MusicCardWindow}) and the
 * service of accessibility that hears the keys of the remote meet, both on the main thread of
 * the app. The service is told whether a card is laid, and asks Android for the keys only
 * then. The opening OK duplicate can be kept through its release after the card goes. A card
 * that goes, or a service that stops or dies,
 * leaves the remote to the app in front: the card gives it back. A card that goes is out of
 * the link at once, and the service gives up the keys as it goes: the release of a key the
 * card kept and that is still down then goes to the app in front, unless it was that duplicate
 * ({@link tv.mooncast.receiver.music.CardRemote}). The viewer never turned the service on,
 * nothing ever connects, and the card never holds the remote.
 *
 * <p>Used from the main thread only.
 */
final class CardRemoteLink {
    /** The one of the app. */
    static final CardRemoteLink ON_MAIN = new CardRemoteLink();

    /** The card laid, as the service sees it. */
    interface Card {
        /** Whether the card holds the remote. */
        boolean holds();

        /** The card takes the remote. */
        void take();

        /** The card gives the remote back. */
        void release();

        /**
         * A key the service heard: whether the card keeps it from the app in front.
         *
         * @param code its code, one of {@code KeyEvent}'s
         * @param down it went down or repeats; false for its release
         * @param repeats how often it repeated since it went down
         * @param atMs when, on the clock of the uptime
         */
        boolean key(int code, boolean down, int repeats, long atMs);
    }

    /** The service, as the card sees it. */
    interface Service {
        /** A card is laid now, or none is any more. */
        void cardLaid(boolean laid);
    }

    private Card card;
    private Service service;

    /** A card is laid; one laid before it, if any, holds nothing any more. */
    void laid(Card laid) {
        Card before = card;
        card = laid;
        if (before != null) {
            before.release();
        } else if (service != null) {
            service.cardLaid(true);
        }
    }

    /** {@code lifted} is taken away; nothing if another card took its place. */
    void lifted(Card lifted) {
        if (card != lifted) return;
        card = null;
        lifted.release();
        if (service != null) service.cardLaid(false);
    }

    /** The card laid, or null. */
    Card card() {
        return card;
    }

    /** The service is on; it is told at once whether a card is laid. */
    void connected(Service on) {
        service = on;
        on.cardLaid(card != null);
    }

    /** The service stops: the card laid gives the remote back. */
    void disconnected(Service off) {
        if (service != off) return;
        service = null;
        if (card != null) card.release();
    }
}
