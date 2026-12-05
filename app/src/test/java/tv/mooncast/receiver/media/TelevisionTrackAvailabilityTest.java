package tv.mooncast.receiver.media;

import static org.junit.Assert.*;
import java.util.List;
import org.junit.Test;

/** Availability is the real catalog, not the synthetic Auto or Off entry. */
public final class TelevisionTrackAvailabilityTest {
    @Test public void onlyTheCurrentPlayerCanOfferAKnownTrackType() {
        TelevisionTracks tracks = new TelevisionTracks(() -> {});
        TelevisionTracks.Backend player = () -> {};
        tracks.attach(player);
        for (TelevisionTracks.Kind kind : TelevisionTracks.Kind.values()) {
            assertFalse(tracks.hasChoices(kind));
            assertFalse(tracks.catalogKnown(kind));
            tracks.catalog(player, kind, List.of(), null);
            assertTrue(tracks.catalogKnown(kind));
            assertFalse(tracks.hasChoices(kind));
            tracks.catalog(player, kind, List.of(new TelevisionTracks.Choice(kind,
                    "one", 720, "en", null, false, false, tracks.video())), "one");
            assertTrue(tracks.hasChoices(kind));
        }
        tracks.nextVideo();
        for (TelevisionTracks.Kind kind : TelevisionTracks.Kind.values()) {
            assertFalse(tracks.hasChoices(kind));
            assertFalse(tracks.catalogKnown(kind));
        }
        tracks.catalog(player, TelevisionTracks.Kind.AUDIO, List.of(new TelevisionTracks.Choice(
                TelevisionTracks.Kind.AUDIO, "two", 0, "fr", null, false, false,
                tracks.video())), "two");
        assertTrue(tracks.hasChoices(TelevisionTracks.Kind.AUDIO));
        tracks.detach(player);
        assertFalse(tracks.hasChoices(TelevisionTracks.Kind.AUDIO));
        for (TelevisionTracks.Kind kind : TelevisionTracks.Kind.values()) {
            assertFalse(tracks.catalogKnown(kind));
            tracks.catalog(player, kind, List.of(), null);
            assertFalse(tracks.catalogKnown(kind));
        }
    }
    @Test public void knowledgeIsPerTypeAndOnlyTheAttachedPlayerCanChangeIt() {
        TelevisionTracks tracks = new TelevisionTracks(() -> {});
        TelevisionTracks.Backend player = () -> {};
        TelevisionTracks.Backend retired = () -> {};
        tracks.attach(player);
        tracks.catalog(retired, TelevisionTracks.Kind.QUALITY, List.of(), null);
        assertFalse(tracks.catalogKnown(TelevisionTracks.Kind.QUALITY));
        tracks.catalog(player, TelevisionTracks.Kind.SUBTITLES, List.of(), null);
        assertTrue(tracks.catalogKnown(TelevisionTracks.Kind.SUBTITLES));
        assertFalse(tracks.catalogKnown(TelevisionTracks.Kind.QUALITY));
        assertFalse(tracks.catalogKnown(TelevisionTracks.Kind.AUDIO));
        tracks.detach(retired);
        assertTrue(tracks.catalogKnown(TelevisionTracks.Kind.SUBTITLES));
    }
}
