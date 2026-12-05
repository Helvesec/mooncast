package tv.mooncast.receiver;

/**
 * What became of the place the service asks the system for in the foreground, which is
 * what keeps the receiver alive while the app is closed. The system may refuse it to a
 * service it starts from the background, or refuse to start the service there at all.
 * Nothing showed it, the notification of the service not being there either, and a
 * service without that place does not last: the system stops it after a minute with the
 * app closed, and nothing brings it back.
 *
 * <p>Opening the app asks for the place again, from the front, where it is given: by the
 * time the home screen is drawn the refusal is mended. It is remembered until a home
 * screen has told it, in a {@link Memory} that outlives the service and its process: by
 * the time somebody opens the app to see why no device finds the receiver, the service
 * that was refused is long gone. Used from the main thread.
 */
final class ForegroundPlace {
    /** What the home screen says of it. */
    enum Note {
        /** Nothing: the place was never refused, or a home screen already said so. */
        NONE,
        /** The system refused the place, and the service runs without it. */
        REFUSED,
        /** The system refused the place while the app was closed, and has given it since. */
        WAS_REFUSED
    }

    /** Where a refusal that was not told yet is kept, across the starts of the app. */
    interface Memory {
        /** Whether a refusal is kept. */
        boolean refused();

        /** Keeps a refusal, or forgets the one that was kept. */
        void keep(boolean refused);
    }

    private final Memory memory;
    private boolean held;
    /** A refusal no home screen has told and left yet. */
    private boolean refused;

    ForegroundPlace(Memory memory) {
        this.memory = memory;
        refused = memory.refused();
    }

    /** The system gave the place. */
    void onEntered() {
        held = true;
    }

    /** The system refused the place. */
    void onRefused() {
        held = false;
        if (!refused) memory.keep(true);
        refused = true;
    }

    /**
     * The system refused to start the service in the foreground: asked from the
     * background, at boot or after an update, where it then starts nothing, or by the home
     * screen. A service that holds its place keeps it, whatever became of that request.
     */
    void onStartRefused() {
        if (!held) onRefused();
    }

    /** Whether the service runs in the foreground, as far as the system said. */
    boolean held() {
        return held;
    }

    Note note() {
        if (!refused) return Note.NONE;
        return held ? Note.WAS_REFUSED : Note.REFUSED;
    }

    /**
     * A home screen that showed the note is gone. A refusal that was mended is not told
     * again; one that was not is told until it is.
     */
    void onTold() {
        if (!held || !refused) return;
        refused = false;
        memory.keep(false);
    }
}
