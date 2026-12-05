package tv.mooncast.receiver;

/**
 * Whether the service of the card's remote, just turned on, brings MoonCast back in front:
 * once the viewer turned it on in the settings "Ouvrir les réglages" opened, nothing brought
 * them back, and they had to find Back alone and press it as many times as there are screens
 * (four on a Philips television); the card "Le réglage est activé" showed only if they
 * came back by themselves. "L'user doit rien faire de compliqué."
 *
 * <p>Once only for each way to the settings: the service connected while the viewer is away
 * there brings the home screen in front, which says "Le réglage est activé"
 * ({@link RemoteTrip}).
 * Never otherwise: a service connected as the television starts, or turned on without the
 * card, brings nothing. One for the process ({@link ReceiverApp}), which the home screen and
 * the service share; nothing of Android here, used from the main thread only.
 *
 * <p>The way ends too as the home screen that opened it is left for anything but those
 * settings, as far as it can tell ({@link #COVERED_WITHIN_MS}), and at the latest
 * {@link #AWAY_AT_MOST_MS} after it began: left by Home, the way
 * stayed open as long as the app lived, and the service turned on later by another way
 * brought MoonCast in front with nothing asked of it. The times are those of {@code SystemClock.elapsedRealtime}, which go on
 * while the device sleeps.
 */
final class RemoteReturn {
    /** Past this time after "Ouvrir les réglages", the service turned on brings nothing back. */
    static final long AWAY_AT_MOST_MS = 10 * 60_000L;
    /**
     * Stopped this soon after "Ouvrir les réglages", the home screen was stopped by the
     * settings coming over it, on a device whose settings hide it whole: Android stops the
     * screen under another once that one is drawn and idle, which it waits ten seconds for at
     * the most. On the emulator the settings never stop it, even under the question of the
     * service, which covers the whole screen: a stop is a departure.
     *
     * <p>Where the settings stop the home screen so, Home pressed on them later is not heard:
     * the home screen, stopped already, stops no more. The way then ends only by
     * {@link #AWAY_AT_MOST_MS}, a screen of a session or MoonCast opened again or closed, and
     * the service turned on by another way within that time still brings MoonCast in front.
     * The window of the home card
     * shown again as the viewer came back from the settings, on a Philips television that
     * morning, makes it likely its settings are of that kind; not seen there yet.
     */
    static final long COVERED_WITHIN_MS = 10_000L;

    private enum State { HOME, AWAY, RETURNING }

    private State state = State.HOME;
    /** When "Ouvrir les réglages" opened the settings: {@link #AWAY_AT_MOST_MS}. */
    private long leftAt;

    /** "Ouvrir les réglages" opened a screen of the settings at {@code now}: the viewer is away. */
    void left(long now) {
        state = State.AWAY;
        leftAt = now;
    }

    /**
     * The home screen that opened the way stopped at {@code now}, neither built again nor put
     * to sleep with the device: the way ends, unless the settings it opened are what covered
     * it. A screen of a session in front ({@code underSession}) is never those settings.
     *
     * @return whether the way ended here
     */
    boolean homeStopped(boolean underSession, long now) {
        if (state != State.AWAY || (!underSession && now - leftAt < COVERED_WITHIN_MS)) {
            return false;
        }
        state = State.HOME;
        return true;
    }

    /**
     * The home screen that opened the way was closed, not to be built again: the way ends.
     *
     * @return whether the way ended here
     */
    boolean homeClosed() {
        if (state != State.AWAY) return false;
        state = State.HOME;
        return true;
    }

    /** The home screen judged the way back ({@link RemoteSetting}): the way is over. */
    void over() {
        state = State.HOME;
    }

    /**
     * The service of the card's remote was connected at {@code now}: whether it brings the
     * home screen back.
     */
    boolean serviceConnected(long now) {
        if (state != State.AWAY) return false;
        if (now - leftAt >= AWAY_AT_MOST_MS) {
            state = State.HOME;
            return false;
        }
        state = State.RETURNING;
        return true;
    }

    /**
     * Whether the service is bringing the home screen back: the request it makes is not an
     * opening of the app, which would ask again what was answered ({@link HomeAnswers}).
     */
    boolean returning() {
        return state == State.RETURNING;
    }
}
