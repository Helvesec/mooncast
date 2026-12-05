package tv.mooncast.receiver.media;

import java.util.Set;
import java.util.function.LongSupplier;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.music.ScreenReturnWindow;

/** Which music presentation may follow the current video, independently of clip playback. */
final class MusicReturnPolicy {
    private static final Set<String> SONG_APPS = Set.of(
            "com.spotify.client", "com.google.ios.youtubemusic");
    boolean returnsClosed = true;
    boolean waitsForSong;
    private boolean songApp;
    private boolean ended;
    ScreenReturnWindow returnWindow;

    void start(PlaybackRequest request) {
        returnsClosed = MusicClips.returnsClosedMusic(request);
        waitsForSong = MusicClips.waitsForSong(request);
        Object client = request.parameters.get("clientBundleID");
        songApp = client instanceof String && SONG_APPS.contains(client);
        ended = false;
        returnWindow = null;
    }

    void photo() {
        returnsClosed = true;
        songApp = ended = false;
        returnWindow = null;
    }

    void ended(boolean naturally, LongSupplier nowMs) {
        ended = naturally;
        if (naturally) finished(nowMs);
    }

    /** A later withdrawal of an already-ended video cannot renew the deadline. */
    void finished(LongSupplier nowMs) {
        if (returnWindow == null) returnWindow = new ScreenReturnWindow(nowMs);
    }

    boolean awaitsSong() { return ended && songApp; }
}
