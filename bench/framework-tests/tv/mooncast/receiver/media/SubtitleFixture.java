package tv.mooncast.receiver.media;

import java.util.ArrayList;
import java.util.List;

/**
 * A video with subtitles, reported through the player's boundary: a subtitle chosen on the
 * television is applied, and the player then reports it shown, as Media3 does.
 */
public final class SubtitleFixture {
    private static final String[] LANGUAGES = {"fr", "en", "de", "es", "it", "pt", "nl",
            "sv", "da", "fi", "pl", "cs", "el", "hu", "ro", "tr"};

    public final TelevisionTracks tracks = new TelevisionTracks(() -> {});
    public int applied;
    private final TelevisionTracks.Backend backend = this::apply;
    private List<TelevisionTracks.Choice> subtitles = List.of();

    public SubtitleFixture(int count) {
        tracks.attach(backend);
        report(count, null);
    }

    /** The player reports {@code count} subtitles, {@code shown} the language shown or null. */
    public void report(int count, String shown) {
        long video = tracks.video();
        TelevisionTracks.Kind s = TelevisionTracks.Kind.SUBTITLES;
        List<TelevisionTracks.Choice> found = new ArrayList<>();
        String playing = null;
        for (int i = 0; i < count; i++) {
            String language = LANGUAGES[i % LANGUAGES.length];
            String key = "SUBTITLES:" + (i + 3) + ":0";
            found.add(new TelevisionTracks.Choice(s, key, 0, language, null, false, false,
                    video));
            if (language.equals(shown) && playing == null) playing = key;
        }
        subtitles = found;
        tracks.catalog(backend, s, found, playing);
        tracks.changed();
    }

    /** The language of the subtitles the player shows now, or "off". */
    public String shown() {
        TelevisionTracks.Menu menu = tracks.menu(TelevisionTracks.Kind.SUBTITLES);
        TelevisionTracks.Choice choice = menu.choices.get(menu.selected);
        return choice.off ? "off" : choice.language;
    }

    /** The next video: its player reports the same languages anew. */
    public void nextVideo(int count) {
        tracks.nextVideo();
        report(count, null);
        apply();
        tracks.changed();
    }

    /** The next video, whose player has not reported its tracks yet. */
    public void nextVideoUnreported() { tracks.nextVideo(); }

    private void apply() {
        applied++;
        TelevisionTracks.Choice wanted = tracks.resolved(TelevisionTracks.Kind.SUBTITLES);
        tracks.catalog(backend, TelevisionTracks.Kind.SUBTITLES, subtitles,
                tracks.captionsOff() || wanted == null ? null : wanted.key);
    }
}
