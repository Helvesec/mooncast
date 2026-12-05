package tv.mooncast.receiver.media;

import tv.mooncast.receiver.R;

/**
 * What the card of a sound handed over by its address says, as the design
 * writes it (states 30 to 32): the title the sound carries, or that it is the audio of the
 * device; under it one line, "Lecture audio", "En pause", or "En direct" for a stream without
 * end, which the HUD of a video says too, and "Connexion interrompue" while its network is
 * lost, the words of the message over a video (state 27); the line of the sound and its two
 * times when it has a length; the round sign at the right, two bars while it plays, the
 * triangle while it is paused, and the small thin ring in their place while it waits for
 * data or for its network. A sound that fell silent so kept its line and its bars, and its
 * viewer did not know why. The sign is no button: the card
 * takes no focus (the non-focusable card rule), and play/pause reaches the sound through the media
 * session of the device. The card keeps the device awake unless the sound is paused.
 *
 * <p>Read from what is laid over the sound ({@link Overlay}), whose times are those of a
 * sound. Immutable; knows nothing of Android but the names of its words.
 */
public final class SoundFace {
    /** The one line under the title, and the words it says. */
    public enum Line {
        PLAYING(R.string.sound_card_playing),
        PAUSED(R.string.music_card_paused),
        LIVE(R.string.hud_live),
        NETWORK(R.string.media_network_title);

        /** The words of the line, a string of the app. */
        public final int words;

        Line(int words) {
            this.words = words;
        }
    }

    /** What is in the round at the right. */
    public enum Sign { PAUSE, PLAY, WAIT }

    /** The title the sound carries, or empty: the card then says it is the audio of the device. */
    public final String title;
    public final Line line;
    public final Sign sign;
    /** Whether the line of the sound and its two times are shown: the sound has a length. */
    public final boolean progress;
    /** How far the sound is, from 0 to 1; 0 without a length. */
    public final float share;
    public final String played;
    /** The length, or null for a stream without end. */
    public final String length;
    /** The card keeps the device from sleeping: the sound is not paused. */
    public final boolean keepsAwake;

    private SoundFace(String title, Line line, Sign sign, boolean progress, float share,
            String played, String length) {
        this.title = title;
        this.line = line;
        this.sign = sign;
        this.progress = progress;
        this.share = share;
        this.played = played;
        this.length = length;
        this.keepsAwake = sign != Sign.PLAY;
    }

    /** What the card says of the sound {@code now} lays over it. */
    public static SoundFace of(Overlay now) {
        Line line = now.network ? Line.NETWORK : now.paused ? Line.PAUSED
                : now.live() ? Line.LIVE : Line.PLAYING;
        Sign sign = now.paused ? Sign.PLAY : now.waiting || now.network ? Sign.WAIT
                : Sign.PAUSE;
        return new SoundFace(now.title == null ? "" : now.title, line, sign, !now.live(),
                now.thousandths / 1000f, now.played, now.length);
    }
}
