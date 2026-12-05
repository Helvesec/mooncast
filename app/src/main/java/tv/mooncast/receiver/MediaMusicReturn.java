package tv.mooncast.receiver;

import java.util.function.BooleanSupplier;

/** A closing media screen may still receive Back while its music screen takes over. */
final class MediaMusicReturn {
    private long scene;
    private long returnedScene = -1;
    private boolean showing;

    void showing(boolean now) {
        showing = now;
        if (now) {
            ++scene;
            returnedScene = -1;
        }
    }

    /** A real request for the music screen after the media gave its screen back. */
    void musicAsked() {
        if (!showing) returnedScene = scene;
    }

    /** The screen's scene and session must both still be those which are returning. */
    BooleanSupplier capture(BooleanSupplier sameSession) {
        long attachedScene = scene;
        boolean attachedToMedia = showing;
        return () -> attachedToMedia && !showing && scene == attachedScene
                && returnedScene == attachedScene && sameSession.getAsBoolean();
    }
}
