package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.Test;
import tv.mooncast.receiver.media.HandRunThread;
import tv.mooncast.receiver.music.SharedFocus;
import tv.mooncast.receiver.music.SoundFocus;

/** Window ordering is driven independently from sound requests and lifecycle callbacks. */
public class ReceiverFocusTest {
    private final List<String> events = new ArrayList<>();
    private final SharedFocus shared = new SharedFocus(new SoundFocus.Platform() {
        @Override public boolean request() { events.add("request"); return true; }

        @Override public void abandon() { events.add("abandon"); }
    }, new HandRunThread());
    private final PlaybackWindows.Front front = new PlaybackWindows.Front();
    private final ReceiverFocus receiver = new ReceiverFocus(front, shared);
    private final SharedFocus.Part sound = shared.part();

    {
        sound.tell(new SharedFocus.Listener() {
            @Override public void onLost() { events.add("lost"); }

            @Override public void onLostForAMoment() { events.add("moment"); }

            @Override public void onRegained() { events.add("regained"); }
        });
    }

    @Test public void aCreatedOrStartedWindowDoesNotCompleteArrivalWithoutFocus() {
        Object screen = new Object();
        Window window = new Window();
        sound.beginArrival();
        sound.request();
        front.watch(screen, window);
        front.refresh(screen);
        shared.onLost();
        assertEquals(List.of("request"), events);
        window.focus(true);
        assertEquals(List.of("request", "request"), events);
        shared.onLost();
        assertEquals(List.of("request", "request", "lost"), events);
    }

    @Test public void anAlreadyFocusedWindowCountsBeforeAnAudioRequest() {
        Window window = new Window();
        window.focused = true;
        front.watch(new Object(), window);
        sound.beginArrival();
        sound.request();
        shared.onLost();
        assertEquals(List.of("request", "lost"), events);
    }

    @Test public void windowFocusBeforeObservationCompletesThePendingArrival() {
        sound.beginArrival();
        sound.request();
        shared.onLost();
        Window window = new Window();
        window.focused = true;
        front.watch(new Object(), window);
        assertEquals(List.of("request", "request"), events);
    }

    @Test public void aNewWindowCanGainFocusBeforeTheOldOneLosesIt() {
        Window old = new Window();
        Window next = new Window();
        front.watch(new Object(), old);
        front.watch(new Object(), next);
        old.focus(true);
        next.focus(true);
        old.focus(false);
        sound.beginArrival();
        sound.request();
        shared.onLost();
        assertEquals(List.of("request", "lost"), events);
    }

    @Test public void destroyingAnOldWindowDoesNotForgetTheNewOneInFront() {
        Object oldScreen = new Object();
        Window old = new Window();
        Window next = new Window();
        front.watch(oldScreen, old);
        front.watch(new Object(), next);
        old.focus(true);
        next.focus(true);
        front.forget(oldScreen);
        sound.beginArrival();
        sound.request();
        shared.onLost();
        assertEquals(List.of("request", "lost"), events);
        assertEquals(1, old.stops);
    }

    @Test public void aStartedWindowRefreshesItsObserverAndCurrentFocus() {
        Object screen = new Object();
        Window window = new Window();
        front.watch(screen, window);
        sound.beginArrival();
        sound.request();
        shared.onLost();
        // The view tree changed before its new observer delivered a focus event.
        window.focused = true;
        front.refresh(screen);
        assertEquals(1, window.refreshes);
        assertEquals(List.of("request", "request"), events);
    }

    @Test public void aDestroyedWindowCannotReclaimFocusThroughALateCallback() {
        Object screen = new Object();
        Window window = new Window();
        front.watch(screen, window);
        Consumer<Boolean> late = window.changed;
        sound.beginArrival();
        sound.request();
        shared.onLost();
        front.forget(screen);
        late.accept(true);
        assertEquals(List.of("request"), events);
        assertEquals(1, window.stops);
    }

    @Test public void closingUnregistersEveryWindowAndRejectsLateOrNewOnes() {
        Window one = new Window();
        Window two = new Window();
        front.watch(new Object(), one);
        front.watch(new Object(), two);
        Consumer<Boolean> late = one.changed;
        sound.beginArrival();
        sound.request();
        shared.onLost();
        front.close();
        front.close();
        late.accept(true);
        Window never = new Window();
        never.focused = true;
        front.watch(new Object(), never);
        assertEquals(List.of("request"), events);
        assertEquals(1, one.stops);
        assertEquals(1, two.stops);
        assertEquals(0, never.watches);
    }

    @Test public void onlyTheAppHomeAndPlaybackScreensCompleteArrival() {
        assertTrue(PlaybackWindows.playbackWindow(MainActivity.class));
        assertTrue(PlaybackWindows.playbackWindow(MediaActivity.class));
        assertTrue(PlaybackWindows.playbackWindow(MusicActivity.class));
        assertTrue(PlaybackWindows.playbackWindow(MirrorActivity.class));
        assertFalse(PlaybackWindows.playbackWindow(PairingCodeActivity.class));
        assertFalse(PlaybackWindows.playbackWindow(FailureCardActivity.class));
    }

    @Test public void aServiceStartedAfterTheWindowReceivesItsExistingFocus() {
        receiver.close();
        Window window = new Window();
        window.focused = true;
        front.watch(new Object(), window);
        shared.screenInFront(false);
        ReceiverFocus restarted = new ReceiverFocus(front, shared);
        sound.beginArrival();
        sound.request();
        shared.onLost();
        assertEquals(List.of("request", "lost"), events);
        restarted.close();
    }

    @Test public void aClosedServiceDoesNotReclaimFocusWhenAWindowLaterComes() {
        Window window = new Window();
        front.watch(new Object(), window);
        sound.beginArrival();
        sound.request();
        shared.onLost();
        receiver.close();
        receiver.close();
        window.focus(true);
        assertEquals(List.of("request"), events);
    }

    private static final class Window implements PlaybackWindows.Window {
        boolean focused;
        int watches;
        int refreshes;
        int stops;
        Consumer<Boolean> changed;

        @Override public boolean focused() { return focused; }

        @Override public void watch(Consumer<Boolean> listener) {
            watches++;
            changed = listener;
        }

        @Override public void refresh() { refreshes++; }

        @Override public void stopWatching() { stops++; changed = null; }

        void focus(boolean value) {
            focused = value;
            if (changed != null) changed.accept(value);
        }
    }
}
