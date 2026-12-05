package tv.mooncast.receiver.airplay;

import java.util.concurrent.TimeUnit;

/** The short handoff from one audio stream's DMAP to a video, under the takeover lock. */
final class VideoMetadataSource {
    /** A recent heading can be used once by the following play request. */
    private static final long HANDOFF_NS = TimeUnit.SECONDS.toNanos(5);

    /** Cleared by the session when the audio stream closes. */
    volatile boolean open = true;
    private TrackInfo pending;
    private long receivedAtNs;
    private TrackInfo musicHeading;
    private TrackInfo previousMusic;
    /** Zero for a heading received in music, otherwise the number of the video it reached. */
    private int receivedDuring;

    record Heading(TrackInfo description, TrackInfo previousMusic) {}

    void rememberForVideo(TrackInfoReader.Reading reading, long now, int video) {
        if (!reading.hasHeadingFields()) return;
        musicHeading = null;
        previousMusic = null;
        remember(reading, now, video);
    }

    void rememberForMusic(TrackInfoReader.Reading reading, long now, TrackInfo music) {
        if (!open || !reading.hasHeadingFields()) {
            // The current music description no longer came from the video candidate.
            if (!open && reading.hasHeadingFields()) pending = null;
            musicHeading = null;
            previousMusic = null;
            return;
        }
        // A new heading may arrive in several packets or be repeated before /play.
        if (musicHeading == null || !recentAt(now) || changesHeading(reading)) {
            previousMusic = music;
            musicHeading = null;
        }
        musicHeading = reading.videoHeadingAfter(musicHeading);
        remember(reading, now, 0);
    }

    private boolean changesHeading(TrackInfoReader.Reading reading) {
        if (!musicHeading.title.isEmpty()) {
            if (reading.hasTitle) return !musicHeading.title.equals(reading.track.title);
            // An artist-only correction can follow a distinct title already being handed over.
            if (previousMusic != null && !musicHeading.title.equals(previousMusic.title))
                return false;
        }
        return reading.hasArtist && !musicHeading.artist.isEmpty()
                && !musicHeading.artist.equals(reading.track.artist);
    }

    private void remember(TrackInfoReader.Reading reading, long now, int video) {
        pending = reading.videoHeadingAfter(recentAt(now) && receivedDuring == video
                ? pending : null);
        receivedAtNs = now;
        receivedDuring = video;
    }

    Heading takeHeading(long now, int replacedVideo) {
        boolean fromThisHandoff = receivedDuring == 0 ? open : receivedDuring == replacedVideo;
        TrackInfo restore = musicHeading != null && !musicHeading.isEmpty() ? previousMusic : null;
        Heading heading = fromThisHandoff && recentAt(now) && !pending.isEmpty()
                ? new Heading(pending, restore) : null;
        pending = null;
        musicHeading = null;
        previousMusic = null;
        return heading;
    }

    private boolean recentAt(long now) {
        return pending != null && now - receivedAtNs <= HANDOFF_NS;
    }
}
