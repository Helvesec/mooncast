package tv.mooncast.receiver;

import tv.mooncast.receiver.media.FailureCause;

/**
 * The screens of a session the service brings back, its mirror and its music, and the card
 * that says why a video failed over them. A video that fails closes its screen at once and
 * the card is asked for; the screen the video covered comes back when the receiver core gives
 * its session back, which is often after the card: it is brought in front under the card,
 * which follows it in front again ({@link FailureBoard#under}). What is shown next, or a stop,
 * takes the card away. Used from the main thread only.
 */
final class ScreensUnderCard {
    /** What opens a screen of the session for its sender. */
    interface Door {
        boolean open(Class<?> screen, String name);
    }

    private final FailureBoard failures;
    private final Door door;

    ScreensUnderCard(FailureBoard failures, Door door) {
        this.failures = failures;
        this.door = door;
    }

    /** Shows the mirror screen of the session, under the card while one says why. */
    void openMirror() {
        failures.under(() -> door.open(MirrorActivity.class, "mirror"));
    }

    /** Shows the music screen of the session, under the card while one says why. */
    void openMusic() {
        failures.under(() -> door.open(MusicActivity.class, "music"));
    }

    /** A video failed for {@code cause}: a card says why over what its screen covered. */
    void sayFailure(FailureCause cause) {
        failures.say(cause);
    }

    /** Something else is shown, or stopped: the card of the last failure goes. */
    void endFailure() {
        failures.over();
    }
}
