package tv.mooncast.receiver.media;

/**
 * Gathers what the two parts of a player that watch its tracks tell, the one of its sound
 * ({@link Media3Sound}) and the one of its subtitles ({@link Media3Captions}), into the
 * {@link HudTracks} it reports ({@link PlatformPlayer.Reports#onTracks}), once for each
 * change.
 *
 * <p>Pure: tested without Android nor a player. Main thread only, as the player.
 */
final class TrackNews {
    private final PlatformPlayer.Reports reports;
    private HudTracks told = HudTracks.UNKNOWN;

    TrackNews(PlatformPlayer.Reports reports) {
        this.reports = reports;
    }

    /** The player plays this track of sound, or none it knows of for null. */
    void sound(SoundTrack playing) {
        tell(told.withSound(playing));
    }

    /** The player shows these subtitles, or none for null. */
    void captions(CaptionTrack shown) {
        tell(shown == null ? told.withoutCaptions() : told.withCaptions(shown));
    }

    private void tell(HudTracks now) {
        if (now.equals(told)) return;
        told = now;
        reports.onTracks(now);
    }
}
