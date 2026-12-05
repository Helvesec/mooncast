package tv.mooncast.receiver.media;

import java.util.List;

/** A reported full/forced pair whose forced entry is already selected by the player. */
public final class ForcedCatalogFixture {
    private ForcedCatalogFixture() {}

    public static TelevisionTracks of(String language, String name) {
        TelevisionTracks tracks = new TelevisionTracks(() -> {});
        TelevisionTracks.Backend backend = () -> {};
        tracks.attach(backend);
        TelevisionTracks.Kind kind = TelevisionTracks.Kind.SUBTITLES;
        tracks.catalog(backend, kind, List.of(
                new TelevisionTracks.Choice(kind, "full", 0, language, name,
                        false, false, false, tracks.video()),
                new TelevisionTracks.Choice(kind, "forced", 0, language, name,
                        false, false, true, tracks.video())), "forced");
        return tracks;
    }
}
