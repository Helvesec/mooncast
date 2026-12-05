package tv.mooncast.receiver.music;

import static org.junit.Assert.assertEquals;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.media.HandRunThread;
import tv.mooncast.receiver.media.MainThread;

/** The arrival deadline belongs to a request, even if main-thread news arrives late. */
public class SharedFocusDeadlineTest {
    private static final class Fixture implements SoundFocus.Platform {
        final List<String> events = new ArrayList<>();
        final SharedFocus focus;
        Runnable whenLost;
        boolean granted = true;

        Fixture(MainThread main) { focus = new SharedFocus(this, main); }
        @Override public boolean request() { events.add("request"); return granted; }
        @Override public void abandon() { events.add("abandon"); }
        SharedFocus.Part part(String name) {
            SharedFocus.Part part = focus.part();
            part.tell(new SharedFocus.Listener() {
                @Override public void onLost() {
                    events.add(name + " lost");
                    if (whenLost != null) {
                        Runnable then = whenLost;
                        whenLost = null;
                        then.run();
                    }
                }
                @Override public void onLostForAMoment() { events.add(name + " moment"); }
                @Override public void onRegained() { events.add(name + " gained"); }
            });
            return part;
        }
    }

    /** Keeps dequeued callbacks to exercise expiry after a suspension or cancellation. */
    private static final class DelayedThread implements MainThread {
        final List<Runnable> callbacks = new ArrayList<>();
        long now;
        @Override public void post(Runnable work) { callbacks.add(work); }
        @Override public void postDelayed(Runnable work, long delayMs) { callbacks.add(work); }
        @Override public void removeCallbacks(Runnable work) {}
        @Override public long nowMs() { return now; }
    }

    @Test public void lateReadinessPresentationWindowAndLossCannotExtendTheDeadline() {
        for (String news : List.of("ready", "presented", "window", "loss")) {
            DelayedThread main = new DelayedThread();
            Fixture f = new Fixture(main);
            SharedFocus.Part part = f.part("sound");
            if (news.equals("window")) part.beginArrival();
            else part.beginPlaybackArrival();
            part.request();
            main.now = 563;
            if (!news.equals("loss")) f.focus.onLost();
            main.now = 3_000;
            switch (news) {
                case "ready" -> part.readyToPlay(true);
                case "presented" -> part.arrived();
                case "window" -> f.focus.screenInFront(true);
                case "loss" -> f.focus.onLost();
                default -> throw new AssertionError(news);
            }
            assertEquals(news, List.of("request", "sound lost"), f.events);
            main.callbacks.get(0).run();
            assertEquals("a late timer cannot deliver the loss twice",
                    List.of("request", "sound lost"), f.events);
        }
    }

    @Test public void aDequeuedOldTimerCannotExpireANewerRequest() {
        DelayedThread main = new DelayedThread();
        Fixture f = new Fixture(main);
        SharedFocus.Part part = f.part("sound");
        part.beginPlaybackArrival();
        part.request();
        Runnable old = main.callbacks.get(0);
        main.now = 2_500;
        part.beginPlaybackArrival();
        f.focus.onLost();
        main.now = 3_000;
        old.run();
        assertEquals(List.of("request"), f.events);
        part.arrived();
        assertEquals(List.of("request", "request"), f.events);
    }

    @Test public void aGainBeforeALateTimerAlsoRestoresThePhysicalFocusShare() {
        DelayedThread main = new DelayedThread();
        Fixture f = new Fixture(main);
        SharedFocus.Part part = f.part("sound");
        part.beginPlaybackArrival();
        part.request();
        f.focus.onLost();
        main.now = 2_500;
        f.focus.onRegained();
        main.now = 4_000;
        main.callbacks.get(0).run();
        part.abandon();
        assertEquals(List.of("request", "sound gained", "abandon"), f.events);
    }

    @Test public void aLateGainCannotEraseAPermanentLossWhoseDeadlineAlreadyPassed() {
        for (boolean permanent : new boolean[] {false, true}) {
            DelayedThread main = new DelayedThread();
            Fixture f = new Fixture(main);
            SharedFocus.Part part = f.part("sound");
            part.beginPlaybackArrival();
            part.request();
            main.now = 800;
            f.focus.onLostForAMoment();
            main.now = 2_000;
            if (permanent) f.focus.onLost();
            main.now = 4_000;
            f.focus.onRegained();
            main.callbacks.get(0).run();
            assertEquals(permanent
                    ? List.of("request", "sound moment", "sound lost")
                    : List.of("request", "sound moment", "sound gained"), f.events);
        }
    }

    @Test public void sharedLossWaitsOnlyForTheOtherPartsOwnDeadline() {
        HandRunThread main = new HandRunThread();
        Fixture f = new Fixture(main);
        SharedFocus.Part session = f.part("session");
        SharedFocus.Part video = f.part("video");
        session.beginArrival();
        session.request();
        main.pass(1_000);
        video.beginPlaybackArrival();
        video.request();
        main.pass(1_000);
        f.focus.onLost();
        main.pass(1_999);
        assertEquals(List.of("request"), f.events);
        main.pass(1);
        assertEquals(List.of("request", "session lost", "video lost"), f.events);
    }

    @Test public void aSessionsFirstFocusRequestStartsItsDeadlineEvenWhenRefused() {
        for (boolean refused : new boolean[] {false, true}) {
            HandRunThread main = new HandRunThread();
            Fixture f = new Fixture(main);
            SharedFocus.Part part = f.part("session");
            part.beginArrival();
            main.pass(3_600);
            assertEquals("a connection alone has no focus deadline", 0, main.pendingTasks());
            f.granted = !refused;
            part.request();
            assertEquals(1, main.pendingTasks());
            main.pass(2_400);
            f.granted = true;
            part.request();
            f.focus.onLost();
            main.pass(599);
            assertEquals(refused ? List.of("request", "request") : List.of("request"), f.events);
            main.pass(1);
            assertEquals(refused ? List.of("request", "request", "session lost")
                    : List.of("request", "session lost"), f.events);
        }
    }

    @Test public void aTrackGapDoesNotRestartTheFirstSoundsDeadline() {
        HandRunThread main = new HandRunThread();
        Fixture f = new Fixture(main);
        SharedFocus.Part part = f.part("session");
        part.beginArrival();
        part.request();
        main.pass(2_500);
        part.abandon();
        part.request();
        main.pass(500);
        f.focus.onLost();
        assertEquals(List.of("request", "abandon", "request", "session lost"), f.events);
    }

    @Test public void theFirstSessionSoundStartsItsClockEvenWhenFocusIsAlreadyShared() {
        HandRunThread main = new HandRunThread();
        Fixture f = new Fixture(main);
        SharedFocus.Part video = f.part("video");
        SharedFocus.Part session = f.part("session");
        video.request();
        session.beginArrival();
        main.pass(3_600);
        session.request();
        main.pass(560);
        f.focus.onLost();
        main.pass(2_439);
        assertEquals(List.of("request"), f.events);
        main.pass(1);
        assertEquals(List.of("request", "video lost", "session lost"), f.events);
    }

    @Test public void completedArrivalsRemoveTheirTimersAndRepeatedBeginsKeepOnlyOne() {
        for (boolean session : new boolean[] {false, true}) {
            for (String finish : List.of("presented", "cancelled", "deadline", "window")) {
                if (!session && finish.equals("window")) continue;
                HandRunThread main = new HandRunThread();
                Fixture f = new Fixture(main);
                SharedFocus.Part part = f.part("sound");
                for (int i = 0; i < 3; i++) {
                    if (session) {
                        part.beginArrival();
                        assertEquals(0, main.pendingTasks());
                    } else part.beginPlaybackArrival();
                    part.request();
                    assertEquals(1, main.pendingTasks());
                }
                switch (finish) {
                    case "presented" -> part.arrived();
                    case "cancelled" -> part.cancelArrival();
                    case "deadline" -> main.pass(3_000);
                    case "window" -> f.focus.screenInFront(true);
                    default -> throw new AssertionError(finish);
                }
                assertEquals(finish, 0, main.pendingTasks());
            }
        }
    }

    @Test public void aSessionPresentedBeforeItsFirstSoundHasNoDeadline() {
        for (boolean alreadyInFront : new boolean[] {false, true}) {
            HandRunThread main = new HandRunThread();
            Fixture f = new Fixture(main);
            SharedFocus.Part part = f.part("session");
            if (alreadyInFront) f.focus.screenInFront(true);
            part.beginArrival();
            if (!alreadyInFront) f.focus.screenInFront(true);
            main.pass(3_600);
            part.request();
            assertEquals(0, main.pendingTasks());
            f.focus.onLost();
            assertEquals(List.of("request", "session lost"), f.events);
        }
    }

    @Test public void anOldTimerCannotEndANewSessionThatStillAwaitsItsFirstSound() {
        DelayedThread main = new DelayedThread();
        Fixture f = new Fixture(main);
        SharedFocus.Part part = f.part("session");
        part.beginArrival();
        part.request();
        Runnable old = main.callbacks.get(0);
        part.abandon();
        main.now = 2_500;
        part.beginArrival();
        main.now = 3_000;
        old.run();
        main.now = 6_100;
        part.request();
        main.now = 6_660;
        f.focus.onLost();
        main.now = 8_500;
        f.focus.screenInFront(true);
        assertEquals(List.of("request", "abandon", "request", "request"), f.events);
    }

    @Test public void expiryMayReplaceThePlayerWithoutApplyingItsOldReadinessToTheNewOne() {
        for (boolean presented : new boolean[] {false, true}) {
            DelayedThread main = new DelayedThread();
            Fixture f = new Fixture(main);
            SharedFocus.Part part = f.part("sound");
            part.beginPlaybackArrival();
            part.request();
            f.focus.onLost();
            f.whenLost = () -> {
                part.beginPlaybackArrival();
                part.request();
            };
            main.now = 3_000;
            if (presented) part.arrived();
            else part.readyToPlay(true);
            f.focus.onLost();
            assertEquals(List.of("request", "sound lost", "request"), f.events);
            part.arrived();
            assertEquals(List.of("request", "sound lost", "request", "request"), f.events);
        }
    }
    @Test public void anArrivalEndedCallbackCannotRetireAReplacementOpenedByTheLoss() {
        DelayedThread main = new DelayedThread();
        Fixture f = new Fixture(main);
        SharedFocus.Part part = f.focus.part();
        part.tell(new SharedFocus.Listener() {
            @Override public void onLost() {
                f.events.add("lost");
                part.beginArrival();
                part.request();
            }
            @Override public void onLostForAMoment() {}
            @Override public void onRegained() {}
            @Override public void onArrivalEnded() { f.events.add("arrival ended"); }
        });
        part.beginArrival();
        part.request();
        main.now = 560;
        f.focus.onLost();
        main.now = 3_000;
        main.callbacks.get(0).run();
        assertEquals("only the old arrival expired", List.of("request", "lost", "request"),
                f.events);
        main.now = 6_000;
        main.callbacks.get(1).run();
        assertEquals(List.of("request", "lost", "request", "arrival ended"), f.events);
    }

}
