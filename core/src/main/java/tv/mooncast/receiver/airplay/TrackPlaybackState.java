package tv.mooncast.receiver.airplay;

/** The sender's player states carried by the one-byte DMAP item {@code caps}. */
public enum TrackPlaybackState {
    STOPPED, PAUSED, PLAYING;

    /**
     * iPhone state-only and full track metadata report 1 while playing and 2 on pause,
     * including pause/resume updates without a FLUSH. Both describe the track's player,
     * not all sound sent by other apps in the same audio stream.
     * Dmap.ControlPlayState also defines stopped = 2, paused = 3, playing = 4:
     * https://lazka.github.io/pgi-docs/Dmap-4.0/enums.html#Dmap.ControlPlayState.
     * Unknown values say nothing about whether sound should stop.
     */
    static TrackPlaybackState fromCaps(int value) {
        switch (value) {
            case 1: return PLAYING;
            case 2: return STOPPED;
            case 3: return PAUSED;
            case 4: return PLAYING;
            default: return null;
        }
    }
}
