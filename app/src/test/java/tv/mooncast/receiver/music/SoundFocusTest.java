package tv.mooncast.receiver.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.media.HandRunThread;
import tv.mooncast.receiver.media.MainThread;

public final class SoundFocusTest implements SoundFocus.Platform, SoundFocus.Sound {
    private final List<String> events = new ArrayList<>();
    private boolean granted = true;
    private final SoundFocus focus = new SoundFocus(this, this);

    @Override public boolean request() {
        events.add("request");
        return granted;
    }

    @Override public void abandon() { events.add("abandon"); }
    @Override public void silence(boolean silenced) { events.add(silenced ? "silent" : "heard"); }
    @Override public void end() { events.add("end"); }

    @Test public void theFocusIsAskedForWhenTheSoundOpensAndGivenBackWhenItCloses() {
        focus.onSoundOpened();
        assertTrue(focus.held());
        focus.onSoundClosed();

        assertEquals(List.of("request", "abandon"), events);
        assertFalse(focus.held());
    }

    @Test public void aSoundThatOpensAgainWhileTheFocusIsHeldAsksOnce() {
        focus.onSoundOpened();
        focus.onSoundOpened();

        assertEquals(List.of("request"), events);
    }

    @Test public void aRefusedRequestSilencesTheOpenStreamAndGivesNothingBack() {
        granted = false;

        focus.onSoundOpened();
        assertEquals(List.of("request", "silent"), events);
        focus.onSoundClosed();

        assertFalse(events.contains("abandon"));
    }

    @Test public void aFocusRefusedIsAskedForAgainByTheNextSound() {
        granted = false;
        focus.onSoundOpened();
        focus.onSoundClosed();
        granted = true;

        focus.onSoundOpened();

        assertTrue(focus.held());
    }

    @Test public void theSoundIsSilencedWhileAnotherAppHasTheFocusForAMoment() {
        focus.onSoundOpened();

        focus.onLostForAMoment();
        focus.onRegained();

        assertEquals(List.of("request", "silent", "heard"), events);
    }

    @Test public void theSessionEndsWhenAnotherAppTakesTheFocusForGood() {
        focus.onSoundOpened();

        focus.onLost();
        // What ending the session brings back here.
        focus.onSoundClosed();

        assertEquals(List.of("request", "silent", "end", "heard"), events);
        assertFalse(focus.held());
    }

    @Test public void aSoundClosedWhileSilencedIsHeardAgainWhenTheNextOpens() {
        focus.onSoundOpened();
        focus.onLostForAMoment();

        focus.onSoundClosed();
        focus.onSoundOpened();

        assertEquals(List.of("request", "silent", "abandon", "heard", "request"), events);
    }

    @Test public void aRefusedArrivalKeepsSoundSilentWithoutHoldingItsShare() {
        for (boolean temporaryFirst : new boolean[] {false, true}) {
            events.clear();
            granted = true;
            SharedFocus shared = new SharedFocus(this, new HandRunThread());
            SharedFocus.Part part = shared.part();
            SoundFocus sound = new SoundFocus(part, this);
            part.tell(sound);
            part.beginArrival();
            sound.onSoundOpened();
            if (temporaryFirst) shared.onLostForAMoment();
            shared.onLost();
            granted = false;
            part.arrived();
            assertFalse(sound.held());
            List<String> after = List.of("request", "silent", "request");
            assertEquals("refusal neither ends sound nor retries immediately", after, events);
            shared.onLostForAMoment();
            shared.onLost();
            assertEquals("a refused share receives no further focus news", after, events);
            granted = true;
            sound.onSoundOpened();
            assertTrue(sound.held());
            assertEquals(List.of("request", "heard"), events.subList(after.size(), events.size()));
            sound.onSoundClosed();
            assertEquals("abandon", events.get(events.size() - 1));
        }
    }

    @Test public void newsOfAFocusThatIsNotHeldChangeNothing() {
        focus.onLost();
        focus.onLostForAMoment();
        focus.onRegained();

        assertEquals(List.of(), events);
    }
    @Test public void aKeptPauseRetainsFocusWithoutRequestingOrPlayingAgain() {
        focus.onSoundOpened();
        focus.onSoundClosed(true);
        focus.keepPresentation(true);
        assertTrue(focus.held());
        assertEquals(List.of("request"), events);
        focus.onLost();
        assertFalse(focus.held());
        assertEquals(List.of("request", "silent", "end"), events);
    }

    @Test public void aStreamReopenedDuringATemporaryLossWaitsForItsGain() {
        focus.onSoundOpened();
        focus.onSoundClosed(true);
        focus.onLostForAMoment();
        focus.onSoundOpened();
        assertEquals(List.of("request", "silent"), events);
        focus.onRegained();
        assertEquals(List.of("request", "silent", "heard"), events);
    }

    @Test public void endingTheKeptPresentationReleasesOnlyTheRetainedShare() {
        focus.onSoundOpened();
        focus.keepPresentation(false);
        assertEquals("an open mirrored stream still owns its sound", List.of("request"), events);
        focus.onSoundClosed(true);
        focus.keepPresentation(false);
        focus.keepPresentation(false);
        assertEquals(List.of("request", "abandon"), events);
        focus.onLost();
        assertEquals(List.of("request", "abandon"), events);
    }

    @Test public void aPresentationShownAgainTakesItsShareWithoutOpeningSound() {
        focus.onSoundOpened();
        focus.onSoundClosed();
        focus.keepPresentation(true);
        assertTrue(focus.held());
        assertEquals(List.of("request", "abandon", "request"), events);
        focus.keepPresentation(true);
        assertEquals(List.of("request", "abandon", "request"), events);
        focus.onLost();
        assertEquals(List.of("request", "abandon", "request", "silent", "end"), events);
        focus.keepPresentation(true);
        focus.onRegained();
        assertEquals("a yielded presentation cannot take focus back or become audible",
                List.of("request", "abandon", "request", "silent", "end"), events);
    }

    @Test public void aRefusedReturningPresentationDoesNotRetryOnEachRefresh() {
        focus.onSoundOpened();
        focus.onSoundClosed();
        granted = false;
        focus.keepPresentation(true);
        focus.keepPresentation(true);
        focus.keepPresentation(true);
        assertFalse(focus.held());
        assertEquals(List.of("request", "abandon", "request", "silent"), events);
        focus.keepPresentation(false);
        granted = true;
        focus.keepPresentation(true);
        assertTrue(focus.held());
        assertEquals(List.of("request", "abandon", "request", "silent", "heard",
                "request"), events);
    }

    @Test public void anInitialDenialRemainsSilentUntilPresentationGrantsFocus() {
        SharedFocus shared = new SharedFocus(this, new HandRunThread());
        SharedFocus.Part part = shared.part();
        SoundFocus sound = new SoundFocus(part, this);
        part.tell(sound);
        part.beginArrival();
        granted = false;
        sound.onSoundOpened();
        shared.onRegained();
        assertFalse(sound.held());
        assertEquals(List.of("request", "silent"), events);

        granted = true;
        shared.screenInFront(true);
        assertTrue(sound.held());
        assertEquals(List.of("request", "silent", "request", "heard"), events);
    }

    @Test public void aNewStreamSharingAnInterruptedFocusWaitsForTheActualGain() {
        SharedFocus shared = new SharedFocus(this, new HandRunThread());
        SharedFocus.Part part = shared.part();
        SoundFocus sound = new SoundFocus(part, this);
        part.tell(sound);
        assertTrue(shared.part().request());
        shared.onLostForAMoment();
        sound.onSoundOpened();
        assertEquals(List.of("request", "silent"), events);
        shared.onRegained();
        assertEquals(List.of("request", "silent", "heard"), events);
    }

    @Test public void everyEndOfArrivalRetiresAClosedStreamWithOnlyAPendingScreen() {
        for (int ending = 0; ending < 4; ending++) {
            events.clear();
            HandRunThread main = new HandRunThread();
            SharedFocus shared = new SharedFocus(this, main);
            SharedFocus.Part part = shared.part();
            SoundFocus sound = new SoundFocus(part, this);
            part.tell(sound);
            part.beginArrival();
            sound.onSoundOpened();
            sound.onSoundClosed(false, true);
            assertTrue(sound.held());
            switch (ending) {
                case 0: part.arrived(); break;
                case 1: part.cancelArrival(); break;
                case 2: shared.screenInFront(true); break;
                default: main.pass(3_000); break;
            }
            assertFalse(sound.held());
            assertEquals(List.of("request", "abandon"), events);
            assertEquals("a completed arrival leaves no delayed cleanup", 0, main.pendingTasks());
        }
    }

    @Test public void aClosedPauseCannotRetireItsShareBeforeAnOverdueLossIsDelivered() {
        long[] now = {0};
        List<Runnable> waiting = new ArrayList<>();
        MainThread main = new MainThread() {
            @Override public void post(Runnable work) { waiting.add(work); }
            @Override public void postDelayed(Runnable work, long delay) { waiting.add(work); }
            @Override public void removeCallbacks(Runnable work) {}
            @Override public long nowMs() { return now[0]; }
        };
        SharedFocus shared = new SharedFocus(this, main);
        SharedFocus.Part part = shared.part();
        SoundFocus sound = new SoundFocus(part, this);
        part.tell(sound);
        part.beginArrival();
        sound.onSoundOpened();
        now[0] = 560;
        shared.onLost();
        now[0] = 3_100;
        sound.onSoundClosed(false, true);
        assertEquals("querying an overdue arrival must deliver the loss before abandoning",
                List.of("request", "silent", "end"), events);
        assertFalse(sound.held());
        waiting.get(0).run();
        sound.keepPresentation(true);
        assertEquals(List.of("request", "silent", "end"), events);
    }

    @Test public void aRefusedArrivalDoesNotRetryWhenItsPresentedSoundClosesOrRefreshes() {
        SharedFocus shared = new SharedFocus(this, new HandRunThread());
        SharedFocus.Part part = shared.part();
        SoundFocus sound = new SoundFocus(part, this);
        part.tell(sound);
        part.beginArrival();
        sound.onSoundOpened();
        sound.keepPresentation(true);
        shared.onLost();
        granted = false;
        part.arrived();
        assertFalse(sound.held());
        assertEquals(List.of("request", "silent", "request"), events);
        sound.onSoundClosed(true);
        sound.keepPresentation(true);
        sound.keepPresentation(true);
        assertEquals(List.of("request", "silent", "request"), events);
        sound.keepPresentation(false);
        granted = true;
        sound.keepPresentation(true);
        assertTrue(sound.held());
        assertEquals(List.of("request", "silent", "request", "heard", "request"), events);
    }

    @Test public void endingAnOldArrivalMayYieldBeforeAReturningPauseCanRequestFocus() {
        SoundFocus[] sound = new SoundFocus[1];
        sound[0] = new SoundFocus(new SoundFocus.Platform() {
            @Override public boolean request() { events.add("request"); return true; }
            @Override public void abandon() { events.add("abandon"); }
            @Override public void cancelArrival() {
                // Shared focus can now deliver an overdue loss to another held part;
                // yielding that playback also ends this paused session, re-entrantly.
                sound[0].onPlaybackTaken();
            }
        }, this);
        sound[0].onSoundOpened();
        sound[0].onSoundClosed();
        sound[0].keepPresentation(true);
        assertFalse("the ended pause must not reacquire its share", sound[0].held());
        assertEquals(List.of("request", "abandon", "silent"), events);
        sound[0].onRegained();
        sound[0].keepPresentation(true);
        assertEquals(List.of("request", "abandon", "silent"), events);
    }

}
