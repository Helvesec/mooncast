package tv.mooncast.receiver.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.media.HandRunThread;

/** One audio focus of the device for the sound of a session and for a video. */
public final class SharedFocusTest implements SoundFocus.Platform {
    private final List<String> events = new ArrayList<>();
    private boolean granted = true;
    private final SharedFocus shared = new SharedFocus(this, new HandRunThread());
    private final SharedFocus.Part session = part("session");
    private final SharedFocus.Part video = part("video");

    @Override public boolean request() {
        events.add("request");
        return granted;
    }

    @Override public void abandon() { events.add("abandon"); }

    private SharedFocus.Part part(String name) {
        SharedFocus.Part part = shared.part();
        part.tell(new SharedFocus.Listener() {
            @Override public void onLost() { events.add(name + " lost"); }

            @Override public void onLostForAMoment() { events.add(name + " lost for a moment"); }

            @Override public void onRegained() { events.add(name + " regained"); }
        });
        return part;
    }

    @Test public void theDeviceIsAskedByTheFirstAndGivenItsFocusBackByTheLast() {
        assertTrue(session.request());
        assertTrue(video.request());
        assertTrue(video.request());
        video.abandon();
        assertEquals(List.of("request"), events);
        session.abandon();
        assertEquals(List.of("request", "abandon"), events);
        // Given back already: nothing more to give.
        session.abandon();
        video.abandon();
        assertEquals(List.of("request", "abandon"), events);
    }

    /** A sender that mirrors its screen and hands over a video: neither ends the other. */
    @Test public void aVideoThatStartsTakesNothingFromTheSoundOfASession() {
        session.request();
        video.request();
        video.abandon();
        assertEquals(List.of("request"), events);
    }

    @Test public void allThatHoldAShareHearWhatBecomesOfTheFocus() {
        session.request();
        video.request();
        events.clear();
        shared.onLostForAMoment();
        shared.onRegained();
        assertEquals(List.of("session lost for a moment", "video lost for a moment",
                "session regained", "video regained"), events);
    }

    @Test public void aPartWithoutAShareHearsNothing() {
        video.request();
        events.clear();
        shared.onLostForAMoment();
        shared.onRegained();
        shared.onLost();
        assertEquals(List.of("video lost for a moment", "video regained", "video lost"),
                events);
    }

    @Test public void aFocusLostForGoodIsNoLongerHeldAndIsAskedForAnew() {
        session.request();
        video.request();
        events.clear();
        shared.onLost();
        assertEquals(List.of("session lost", "video lost"), events);
        // The device took it back: nothing to give back, and nobody hears of it again.
        events.clear();
        session.abandon();
        shared.onRegained();
        assertEquals(List.of(), events);
        assertTrue(video.request());
        assertEquals(List.of("request"), events);
    }

    @Test public void aFocusRefusedIsHeldByNobodyAndAskedForAgainByTheNext() {
        granted = false;
        assertFalse(session.request());
        session.abandon();
        assertEquals(List.of("request"), events);
        granted = true;
        assertTrue(video.request());
        assertEquals(List.of("request", "request"), events);
    }

    /** As the sound of a session does: it gives its share back on hearing of the loss. */
    @Test public void aPartMayGiveItsShareBackWhileItHearsOfALoss() {
        SharedFocus.Part hasty = shared.part();
        hasty.tell(new SharedFocus.Listener() {
            @Override public void onLost() { hasty.abandon(); }

            @Override public void onLostForAMoment() { hasty.abandon(); }

            @Override public void onRegained() {}
        });
        hasty.request();
        video.request();
        events.clear();
        shared.onLostForAMoment();
        assertEquals(List.of("video lost for a moment"), events);
        shared.onLost();
        assertEquals(List.of("video lost for a moment", "video lost"), events);
    }
}
