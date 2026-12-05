package tv.mooncast.receiver.airplay;

import static org.junit.Assert.*;
import java.util.Map;
import org.junit.Test;

public final class PlaylistVideoTest {
    @Test public void onlyAddressesAcceptedForPlayMayBeInserted() {
        for (String location : new String[] {"file:///private/movie", "content://media/one",
                "http://127.0.0.1/movie", "", "mailto:a@example.test"})
            assertNull(location, PlaylistVideo.read(Map.of("Content-Location", location), true));
        assertNull(PlaylistVideo.read(Map.of(), true));
        assertNull(PlaylistVideo.read(Map.of("Content-Location", 7), true));
        assertNull(PlaylistVideo.read(Map.of("Content-Location", "mlhls://localhost/master"), false));
        assertNotNull(PlaylistVideo.read(Map.of("Content-Location", "mlhls://localhost/master"), true));
    }

    @Test public void theItemKeepsItsIdentityAndClampsThePlayNumbers() {
        PlaybackRequest request = PlaylistVideo.read(Map.of("Content-Location",
                "https://media.example/clip", "uuid", "new", "clientBundleID", "music.app",
                "rate", Double.NaN, "Start-Position", 4, "Start-Position-Seconds", -2), false);
        assertEquals("new", request.parameters.get("uuid"));
        assertEquals("music.app", request.parameters.get("clientBundleID"));
        assertEquals(1, request.rate, 0);
        assertEquals(1, request.startFraction, 0);
        assertTrue(Double.isNaN(request.startSeconds));
    }
}
