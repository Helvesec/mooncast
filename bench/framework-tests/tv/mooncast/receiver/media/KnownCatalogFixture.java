package tv.mooncast.receiver.media;

import java.util.List;

/** A catalog that arrives through the current player's reporting boundary. */
public final class KnownCatalogFixture {
    public final TelevisionTracks tracks = new TelevisionTracks(() -> {});
    private final TelevisionTracks.Backend backend = () -> {};

    public KnownCatalogFixture() { tracks.attach(backend); }

    public void empty(TelevisionTracks.Kind kind) {
        tracks.catalog(backend, kind, List.of(), null);
        tracks.changed();
    }

    public void nextVideo() { tracks.nextVideo(); }
    public void detach() { tracks.detach(backend); }
}
