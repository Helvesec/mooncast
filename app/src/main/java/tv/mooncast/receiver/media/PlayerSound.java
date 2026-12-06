package tv.mooncast.receiver.media;

import java.util.Map;
import tv.mooncast.receiver.playback.VolumeGain;

/**
 * How loud a video played from its address is. The sender says in its play request how it
 * starts: Safari sends {@code volume}, 1.0 for full, and {@code muted} for a video the page
 * plays without sound, which must then stay silent on the receiver as well. The silence may
 * be taken off, or put on, at any time afterwards; the volume of the request is then what
 * comes back.
 *
 * <p>Two things say how loud, and multiply: the volume of the request, and the volume the
 * sender sets on its session with the volume keys of its device, full until it sets one.
 * {@code muted} has the last word over both.
 *
 * <p>Not thread-safe: used from the one thread the player lives on.
 */
public final class PlayerSound {
    /** One change of what is heard; it says what the log calls it once it is made. */
    interface Change {
        String on(PlayerSound sound);
    }

    private final float volume;
    private boolean muted;
    private boolean hasFocus = true;
    /** The gain of the volume its sender set on its session; 1 until it sets one. */
    private float session = 1;

    /** @param parameters everything the play request carried, by the sender's names */
    public PlayerSound(Map<String, Object> parameters) {
        volume = volume(parameters.get("volume"));
        muted = Boolean.TRUE.equals(parameters.get("muted"));
    }

    /** The sender silences the video, or gives it its sound back. */
    public void muted(boolean silent) { muted = silent; }

    /**
     * The sender set the volume of its session, in decibels: the scale of the sound of a
     * session ({@link VolumeGain#fromDecibels}), -30 and all that lies below it silent.
     */
    public void session(double decibels) { session = VolumeGain.fromDecibels(decibels); }

    /** The gain to give the player now, from 0 (silent) to 1 (full). */
    public float gain() { return muted || !hasFocus ? 0 : volume * session; }

    static Change focus(boolean granted) {
        return sound -> {
            sound.hasFocus = granted;
            return granted ? "audio focus granted" : "audio focus unavailable";
        };
    }

    /** The sender silences the video, or gives it its sound back. */
    static Change silence(boolean silent) {
        return sound -> {
            sound.muted(silent);
            return silent ? "silenced" : "sound given back";
        };
    }

    /** The sender sets the volume of its session with the volume keys of its device. */
    static Change sessionAt(double decibels) {
        return sound -> {
            sound.session(decibels);
            return "its session is set to " + decibels + " dB";
        };
    }

    private static float volume(Object volume) {
        if (volume instanceof Number) {
            double gain = ((Number) volume).doubleValue();
            // False for NaN: a number that means nothing is taken as absent.
            if (gain >= 0 && gain <= 1) return (float) gain;
        }
        return 1;
    }
}
