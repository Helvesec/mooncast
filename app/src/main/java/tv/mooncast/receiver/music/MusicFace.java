package tv.mooncast.receiver.music;

import tv.mooncast.receiver.airplay.TrackInfo;

/**
 * What the card of the music says, on its screen and laid over the other apps, as the
 * design writes it (states 34 to 36, 31 for a sender that says nothing
 * of its track): the device it comes from, the title, the artist, the album on the screen
 * only, the line of the track and its times when its length is known, one line of state,
 * and the round sign at the right.
 *
 * <p>The sign is no button: the card takes no focus (the non-focusable card rule). It says what
 * the sound does: two bars while it plays, as on the button of the design, the triangle
 * while its sender paused, the struck loudspeaker while the viewer turned it off here, and
 * the loudspeaker for a moment once the viewer turned it on again (state 36, "après appui").
 *
 * <p>While the card laid over the other apps holds the remote, its line says what Back does
 * there, on every stop, and what OK does on the frame: Back hides it, and the sound turned off here comes back as it hides, which
 * the line says first. The card of a clip heard alone, which Back does not hide, says none of
 * it.
 */
public final class MusicFace {
    /** The one line under the track, or none. */
    public enum State {
        NONE,
        /** "Diffusion audio": the sound has no reliable track identity. */
        STREAMING,
        /** "En pause": the sound is paused, even when frames keep arriving. */
        PAUSED,
        /** "Son coupé sur la TV": the viewer turned the sound of this device off. */
        SILENCED,
        /** "Son rétabli sur la TV": the viewer turned it on again a moment ago. */
        RESTORED,
        /** "OK : agrandir · Retour : cacher": the card holds the remote, on its frame. */
        HELD_FRAME,
        /** "Retour : cacher": the card holds the remote, on its bar or its button. */
        HELD,
        /** "Son coupé · Retour : cacher, son rétabli": the card holds it, the sound off here. */
        HELD_SILENCED
    }

    /** The pictogram in the round at the right. */
    public enum Sign { PAUSE, PLAY, MUTE, VOLUME }

    /** The title, or empty: the card then says it is the audio of the device. */
    public final String title;
    public final String artist;
    public final String album;
    /** The name the sender gave, or empty: the card then says "AirPlay" alone. */
    public final String sender;
    public final State state;
    public final Sign sign;
    /** Whether the line of the track and its two times are shown. */
    public final boolean progress;
    /** Neither a title nor an artist identifies the sound; no cover or track line belongs here. */
    public final boolean unknown;

    private MusicFace(String title, String artist, String album, String sender, State state,
            Sign sign, boolean progress) {
        this.title = title;
        this.artist = artist;
        this.album = album;
        this.sender = sender;
        this.state = state;
        this.sign = sign;
        this.progress = progress;
        unknown = title.isEmpty() && artist.isEmpty();
    }

    /**
     * What the card says now.
     *
     * @param playing sound plays or is awaited, excluding an explicit sender pause
     * @param restored the viewer turned the sound of this device on again a moment ago
     * @param positionMs where the track is, -1 when its sender never said
     * @param durationMs its length, 0 when unknown
     */
    public static MusicFace of(TrackInfo track, String sender, boolean playing,
            boolean silenced, boolean restored, long positionMs, long durationMs) {
        return of(track, sender, playing, silenced, restored, positionMs, durationMs, null,
                false);
    }

    /**
     * What the card says now, holding the remote on the stop {@code marked}, or not for null.
     *
     * @param clip the card is that of a clip heard alone, which Back does not hide: it says
     *        nothing of the remote it holds
     */
    public static MusicFace of(TrackInfo track, String sender, boolean playing,
            boolean silenced, boolean restored, long positionMs, long durationMs,
            CardRemote.Stop marked, boolean clip) {
        CardRemote.Stop held = clip ? null : marked;
        boolean untold = track.title.isEmpty() && track.artist.isEmpty();
        State state;
        if (silenced) {
            state = held != null ? State.HELD_SILENCED : State.SILENCED;
        } else if (restored) {
            state = State.RESTORED;
        } else if (held != null) {
            state = held == CardRemote.Stop.FRAME ? State.HELD_FRAME : State.HELD;
        } else if (!playing) {
            state = State.PAUSED;
        } else if (untold) {
            state = State.STREAMING;
        } else {
            state = State.NONE;
        }
        Sign sign = silenced ? Sign.MUTE
                : restored ? Sign.VOLUME
                : playing ? Sign.PAUSE : Sign.PLAY;
        return new MusicFace(track.title, track.artist, untold ? "" : track.album, sender, state,
                sign, !untold && positionMs >= 0 && durationMs > 0);
    }
}
