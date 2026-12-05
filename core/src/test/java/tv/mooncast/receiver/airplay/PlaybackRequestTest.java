package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import java.util.List;
import java.util.Map;
import org.junit.Test;

public class PlaybackRequestTest {
    @Test public void associatingASessionPreservesTheRequestWithoutPuttingItInItsLog() {
        PlaybackRequest original = new PlaybackRequest("https://example.test/clip.mp4",
                .25, 12, .5, Map.of("clientBundleID", "com.google.ios.youtubemusic"));
        assertNull(original.senderSession);

        PlaybackRequest associated = original.withSenderSession("opaque-test-session").withSenderDevice("0x02005e10abc1");
        assertEquals("opaque-test-session", associated.senderSession);
        assertEquals("02005e10abc1", associated.senderDevice);
        assertNull(original.senderDevice);
        assertEquals(original.location, associated.location);
        assertEquals(original.startFraction, associated.startFraction, 0);
        assertEquals(original.startSeconds, associated.startSeconds, 0);
        assertEquals(original.rate, associated.rate, 0);
        assertEquals(original.parameters, associated.parameters);
        assertSame(original.selection, associated.selection);
        assertEquals(original.toString(), associated.toString());
        assertFalse(associated.parameters.containsKey("senderSession"));
        assertNull("association does not change the caller's request", original.senderSession);
    }

    @Test public void trackAndMuteCopiesKeepTheProtocolSession() {
        PlaybackRequest request = new PlaybackRequest("https://example.test/clip.mp4",
                .25, 12, 1, Map.of("clientBundleID", "com.google.ios.youtubemusic"))
                .withSenderSession("opaque-test-session").withSenderDevice("0x02005e10abc1");
        MediaSelection chosen = new MediaSelection(List.of(new MediaSelection.Group(
                MediaSelection.SOUND, false, MediaSelection.Option.of("fr", "French"))));

        for (PlaybackRequest copy : List.of(request.selected(chosen).muted(true),
                request.muted(true).selected(chosen))) {
            assertEquals(request.senderSession, copy.senderSession);
            assertEquals("02005e10abc1", copy.senderDevice);
            assertFalse(copy.toString().contains(copy.senderDevice));
            assertEquals(request.location, copy.location);
            assertEquals(request.startFraction, copy.startFraction, 0);
            assertEquals(request.startSeconds, copy.startSeconds, 0);
            assertEquals(request.rate, copy.rate, 0);
            assertEquals("com.google.ios.youtubemusic", copy.parameters.get("clientBundleID"));
            assertEquals(true, copy.parameters.get("muted"));
            assertEquals(chosen, copy.selection);
            assertFalse(copy.toString().contains("opaque-test-session"));
        }
    }

    @Test public void nonTextClientIdentifiersAreNotWebPages() {
        for (Object client : List.of(17L, true, new byte[] {1, 2},
                List.of("com.apple.WebKit.GPU"), Map.of("name", "com.apple.WebKit.GPU"))) {
            PlaybackRequest request = new PlaybackRequest("https://example.test/clip.mp4",
                    0, 0, 1, Map.of("clientBundleID", client));
            assertFalse("a " + client.getClass().getSimpleName() + " is no process name",
                    request.fromAWebPage());
        }
    }
}
