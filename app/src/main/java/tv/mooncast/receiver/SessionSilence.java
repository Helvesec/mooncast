package tv.mooncast.receiver;

import java.util.EnumSet;
import java.util.Set;

/**
 * Why the sound of the session is not heard on this device. Each reason comes and goes by
 * itself, and the sound is heard when none is left.
 *
 * <p>Used from the main thread only.
 */
final class SessionSilence {
    enum Reason {
        /** The viewer turned the sound off on the music screen. */
        VIEWER,
        /** Another app holds the audio focus for a moment. */
        FOCUS,
        /** A video of the sender of the session covers it, and is heard instead. */
        COVER
    }

    private final Set<Reason> reasons = EnumSet.noneOf(Reason.class);

    /** Sets or lifts one reason; returns whether the sound is silenced now. */
    boolean set(Reason reason, boolean silenced) {
        if (silenced) {
            reasons.add(reason);
        } else {
            reasons.remove(reason);
        }
        return !reasons.isEmpty();
    }

    /** Whether the sound is silenced now, for any reason. */
    boolean silenced() {
        return !reasons.isEmpty();
    }
}
