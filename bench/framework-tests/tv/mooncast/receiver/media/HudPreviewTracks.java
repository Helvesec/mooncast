package tv.mooncast.receiver.media;

import java.util.ArrayList;
import java.util.List;

/** A multilingual catalog for drawing the real track chooser resources. */
public final class HudPreviewTracks {
    private HudPreviewTracks() {}

    public static TelevisionTracks of() {
        TelevisionTracks tracks = new TelevisionTracks(() -> {});
        TelevisionTracks.Backend backend = () -> {};
        tracks.attach(backend);
        long video = tracks.video();
        TelevisionTracks.Kind q = TelevisionTracks.Kind.QUALITY;
        TelevisionTracks.Kind a = TelevisionTracks.Kind.AUDIO;
        TelevisionTracks.Kind s = TelevisionTracks.Kind.SUBTITLES;
        List<TelevisionTracks.Choice> heights = new ArrayList<>();
        for (int height : new int[] {2160, 1440, 1080, 720, 480, 360, 240}) {
            heights.add(new TelevisionTracks.Choice(q, "height:" + height, height, null, null,
                    false, false, video));
        }
        tracks.catalog(backend, q, heights, "height:1080");
        tracks.catalog(backend, a, List.of(
                new TelevisionTracks.Choice(a, "fr", 0, "fr", "Français", false, false, video),
                new TelevisionTracks.Choice(a, "en", 0, "en", "English", false, false, video),
                new TelevisionTracks.Choice(a, "de", 0, "de", "Deutsch", false, false, video)), "fr");
        tracks.catalog(backend, s, List.of(
                new TelevisionTracks.Choice(s, "fr", 0, "fr", "Français", false, false, video),
                new TelevisionTracks.Choice(s, "en", 0, "en", "English", false, false, video)), null);
        return tracks;
    }
}
