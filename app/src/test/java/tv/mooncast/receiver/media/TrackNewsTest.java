package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.Test;

/**
 * What the sound and the subtitles of a player tell of its tracks reaches whoever hears its
 * reports as one {@link HudTracks}, once for each change.
 */
public class TrackNewsTest {
    private static final Locale EN = Locale.ENGLISH;

    private static final class Heard implements PlatformPlayer.Reports {
        final List<HudTracks> tracks = new ArrayList<>();

        @Override public void onLoaded(long durationMs, int width, int height) {}

        @Override public void onMoved() {}

        @Override public void onNews(PlayerNews news, String said) {}

        @Override public void onBuffered(int percent) {}

        @Override public void onPictureSize(int width, int height) {}

        @Override public void onTitle(String title) {}

        @Override public void onTracks(HudTracks played) { tracks.add(played); }

        @Override public void onEnd() {}

        @Override public void onError(FailureCause cause, String said) {}
    }

    private final Heard heard = new Heard();
    private final TrackNews news = new TrackNews(heard);

    @Test public void theSoundAndTheSubtitlesAreToldTogether() {
        news.sound(new SoundTrack("fr", "Français", true));
        news.captions(new CaptionTrack("en", "English", false, true, false, false, true));
        assertEquals(2, heard.tracks.size());
        HudTracks last = heard.tracks.get(1);
        assertEquals("French", last.sound(EN));
        assertEquals("English", last.captions(EN, "Off", "Forced"));

        news.captions(null);
        assertEquals("French", heard.tracks.get(2).sound(EN));
        assertEquals("Off", heard.tracks.get(2).captions(EN, "Off", "Forced"));
    }

    /** Forced subtitles read alone reach the HUD as forced ones, not as full subtitles. */
    @Test public void forcedSubtitlesAreToldAsForced() {
        news.captions(new CaptionTrack("fr", null, true, false, false, false, true));
        assertEquals("French · Forced", heard.tracks.get(0).captions(EN, "Off", "Forced"));
        news.captions(new CaptionTrack("fr", null, false, false, false, false, true));
        assertEquals("the same language unforced is a change", 2, heard.tracks.size());
        assertEquals("French", heard.tracks.get(1).captions(EN, "Off", "Forced"));
    }

    @Test public void whatIsToldAgainUnchangedIsNotReported() {
        news.sound(new SoundTrack("fr", "Français", true));
        news.sound(new SoundTrack("fr", "Français", true));
        news.captions(null);
        news.captions(null);
        assertEquals(2, heard.tracks.size());
        // Nothing known of the sound is a change too: nothing more is said of it.
        news.sound(null);
        assertEquals(3, heard.tracks.size());
        assertEquals(null, heard.tracks.get(2).sound(EN));
    }
}
