package tv.mooncast.receiver.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.media.HandRunThread;

/** The sender's arrival, before its playback window has taken the place of the old app. */
public class SharedFocusArrivalTest implements SoundFocus.Platform {
    private final List<String> events = new ArrayList<>();
    private final SharedFocus shared = new SharedFocus(this, new HandRunThread());
    private final SharedFocus.Part session = part("session");
    private final SharedFocus.Part video = part("video");
    private boolean granted = true;

    @Override public boolean request() {
        events.add("request");
        return granted;
    }

    @Override public void abandon() { events.add("abandon"); }

    private SharedFocus.Part part(String name) {
        SharedFocus.Part made = shared.part();
        made.tell(new SharedFocus.Listener() {
            @Override public void onLost() { events.add(name + " lost"); }

            @Override public void onLostForAMoment() { events.add(name + " moment"); }

            @Override public void onRegained() { events.add(name + " regained"); }

            @Override public void onRequestRefused() { events.add(name + " refused"); }
        });
        return made;
    }

    @Test public void aPermanentLossDuringArrivalIsReclaimedOnceWhenTheScreenComes() {
        video.beginArrival();
        assertTrue(video.request());
        shared.onLost();
        shared.onLost();
        assertEquals(List.of("request"), events);

        shared.screenInFront(true);
        shared.screenInFront(true);
        video.arrived();
        assertEquals(List.of("request", "request"), events);

        shared.onLost();
        shared.onRegained();
        assertEquals(List.of("request", "request", "video lost"), events);
    }

    @Test public void aScreenAlreadyInFrontMakesALossDuringLoadingPermanent() {
        shared.screenInFront(true);
        video.beginArrival();
        video.request();
        shared.onLost();
        shared.screenInFront(true);
        assertEquals(List.of("request", "video lost"), events);
    }

    @Test public void aPlaybackArrivalSurvivesTheFocusOfItsLoadingWindow() {
        video.beginPlaybackArrival();
        video.request();
        shared.onLost();
        shared.screenInFront(true);
        shared.onLost();
        assertEquals(List.of("request"), events);
        video.arrived();
        video.arrived();
        assertEquals(List.of("request", "request"), events);
        shared.onLost();
        assertEquals(List.of("request", "request", "video lost"), events);
    }

    @Test public void aPlaybackInAnExistingWindowYieldsWithTheSession() {
        session.beginArrival();
        session.request();
        shared.screenInFront(true);
        video.beginPlaybackArrival();
        video.request();
        shared.onLost();
        shared.screenInFront(true);
        assertEquals(List.of("request", "session lost", "video lost"), events);
        video.arrived();
        assertEquals(List.of("request", "session lost", "video lost"), events);
    }

    @Test public void readinessKeepsArrivalThroughATemporaryPauseUntilPresentation() {
        video.beginPlaybackArrival();
        video.request();
        shared.onLostForAMoment();
        video.readyToPlay(true);
        assertEquals(List.of("request", "video moment"), events);
        shared.onLost();
        assertEquals(List.of("request", "video moment", "request", "video regained"), events);
        video.arrived();
        shared.onLost();
        assertEquals(List.of("request", "video moment", "request", "video regained",
                "video lost"), events);
    }

    @Test public void withdrawnReadinessWaitsForDataBeforeReclaiming() {
        video.beginPlaybackArrival();
        video.request();
        video.readyToPlay(true);
        video.readyToPlay(false);
        shared.onLost();
        assertEquals(List.of("request"), events);
        video.readyToPlay(true);
        assertEquals(List.of("request", "request"), events);
    }

    @Test public void aNewPlaybackArrivalDoesNotKeepItsFormerReadiness() {
        video.beginPlaybackArrival();
        video.request();
        video.readyToPlay(true);
        video.beginPlaybackArrival();
        shared.onLost();
        assertEquals(List.of("request"), events);
        video.arrived();
        assertEquals(List.of("request", "request"), events);
    }

    @Test public void aSessionArrivalDoesNotKeepTheFormerPlaybackReadiness() {
        video.beginPlaybackArrival();
        video.request();
        video.readyToPlay(true);
        video.beginArrival();
        shared.onLost();
        assertEquals(List.of("request"), events);
        shared.screenInFront(true);
        assertEquals(List.of("request", "request"), events);
    }

    @Test public void abandonedReadinessDoesNotSurviveAReopenedShare() {
        video.beginPlaybackArrival();
        video.request();
        video.readyToPlay(true);
        video.abandon();
        video.request();
        shared.onLost();
        assertEquals(List.of("request", "abandon", "request"), events);
        video.arrived();
        assertEquals(List.of("request", "abandon", "request", "request"), events);
    }

    @Test public void cancellingAReadyPlaybackLeavesNothingToReclaim() {
        video.beginPlaybackArrival();
        video.request();
        video.readyToPlay(true);
        video.cancelArrival();
        shared.onLost();
        video.readyToPlay(true);
        assertEquals(List.of("request", "video lost"), events);
    }

    @Test public void refusedReadinessDoesNotSurviveAReopenedShare() {
        video.beginPlaybackArrival();
        video.request();
        video.readyToPlay(true);
        granted = false;
        shared.onLost();
        granted = true;
        video.request();
        shared.onLost();
        assertEquals(List.of("request", "request", "video refused", "request"), events);
        video.arrived();
        assertEquals(List.of("request", "request", "video refused", "request", "request"), events);
    }

    @Test public void aWindowForAnUnheldPartDoesNotCompleteAPlaybackArrival() {
        session.beginArrival();
        video.beginPlaybackArrival();
        video.request();
        shared.onLost();
        shared.screenInFront(true);
        assertEquals(List.of("request"), events);
        video.arrived();
        assertEquals(List.of("request", "request"), events);
    }

    @Test public void aSessionWindowAndAPreparedPlayerCompleteTheirOwnArrivals() {
        session.beginArrival();
        session.request();
        video.beginPlaybackArrival();
        video.request();
        shared.onLost();
        shared.screenInFront(true);
        assertEquals(List.of("request", "request"), events);
        shared.onLost();
        assertEquals("the player still awaits presentation",
                List.of("request", "request"), events);
        video.arrived();
        assertEquals(List.of("request", "request", "request"), events);
        shared.onLost();
        assertEquals(List.of("request", "request", "request", "session lost", "video lost"),
                events);
    }

    @Test public void leavingTheScreenDoesNotArmAnotherArrival() {
        session.beginArrival();
        session.request();
        shared.screenInFront(true);
        shared.screenInFront(false);
        shared.onLost();
        shared.screenInFront(true);
        assertEquals(List.of("request", "session lost"), events);
    }

    @Test public void twoArrivingPartsReclaimTheOnePhysicalFocusTogether() {
        session.beginArrival();
        video.beginArrival();
        session.request();
        video.request();
        shared.onLost();
        shared.screenInFront(true);
        assertEquals(List.of("request", "request"), events);
        session.abandon();
        video.abandon();
        assertEquals(List.of("request", "request", "abandon"), events);
    }

    @Test public void aMomentaryLossIsNotReclaimedWhenTheScreenArrives() {
        video.beginArrival();
        video.request();
        shared.onLostForAMoment();
        shared.screenInFront(true);
        assertEquals(List.of("request", "video moment"), events);
        shared.onRegained();
        assertEquals(List.of("request", "video moment", "video regained"), events);
    }

    @Test public void aMomentaryLossBeforeThePermanentOneIsReleasedAtArrival() {
        session.beginArrival();
        video.beginArrival();
        session.request();
        video.request();
        shared.onLostForAMoment();
        shared.onLost();
        shared.screenInFront(true);
        assertEquals(List.of("request", "session moment", "video moment", "request",
                "session regained", "video regained"), events);
    }

    @Test public void aRefusedReclaimKeepsPlaybackAndReleasesItsMomentarySilence() {
        session.beginArrival();
        session.request();
        shared.onLostForAMoment();
        shared.onLost();
        granted = false;
        session.arrived();
        shared.screenInFront(true);
        session.abandon();
        assertEquals(List.of("request", "session moment", "request", "session regained",
                "session refused"), events);
    }

    @Test public void aNewPartRetriesAfterARefusedReclaimAndSharesOnlyAGrantedFocus() {
        session.beginArrival();
        session.request();
        shared.onLost();
        granted = false;
        session.arrived();
        assertFalse(video.request());
        assertEquals(List.of("request", "request", "session refused", "request"), events);
        session.abandon();
        shared.onLost();
        assertEquals("a refused part has no share to lose",
                List.of("request", "request", "session refused", "request"), events);
        granted = true;
        assertTrue(video.request());
        assertEquals(List.of("request", "request", "session refused", "request", "request"), events);
    }

    @Test public void anExistingPartCanRetryTheFocusAfterARefusedReclaim() {
        session.beginArrival();
        session.request();
        shared.onLost();
        granted = false;
        session.arrived();
        assertFalse(session.request());
        granted = true;
        assertTrue(session.request());
        assertEquals(List.of("request", "request", "session refused", "request", "request"), events);
        session.abandon();
        assertEquals("abandon", events.get(events.size() - 1));
    }

    @Test public void anotherPartSharesThePendingArrivalWithoutAnEarlyReclaim() {
        session.beginArrival();
        session.request();
        shared.onLost();
        assertTrue(video.request());
        assertTrue(session.request());
        assertEquals(List.of("request"), events);
        shared.screenInFront(true);
        assertEquals(List.of("request", "request"), events);
        shared.onLost();
        assertEquals(List.of("request", "request", "session lost", "video lost"), events);
    }

    @Test public void aCardCompletesArrivalWithoutAnyActivity() {
        session.beginArrival();
        session.request();
        shared.onLost();
        session.arrived();
        session.arrived();
        shared.onLost();
        assertEquals(List.of("request", "request", "session lost"), events);
    }

    @Test public void aCancelledArrivalNeverTakesTheFocusBack() {
        video.beginArrival();
        video.request();
        shared.onLost();
        video.abandon();
        video.cancelArrival();
        shared.screenInFront(true);
        assertEquals(List.of("request", "video lost"), events);
    }

    @Test public void abandoningTheArrivingPartDeliversTheLossToTheStablePart() {
        session.request();
        video.beginArrival();
        video.request();
        shared.onLost();
        video.abandon();
        video.cancelArrival();
        shared.screenInFront(true);
        assertEquals(List.of("request", "session lost"), events);
    }

    @Test public void cancellingTheLastArrivalDeliversTheLossWithoutReclaiming() {
        session.request();
        video.beginArrival();
        video.request();
        shared.onLost();
        video.cancelArrival();
        shared.screenInFront(true);
        assertEquals(List.of("request", "session lost", "video lost"), events);
    }

    @Test public void aPartWithoutAFocusShareDoesNotProtectAnotherPart() {
        session.beginArrival();
        video.request();
        shared.onLost();
        session.arrived();
        assertEquals(List.of("request", "video lost"), events);
    }

    @Test public void aPartWithoutAFocusShareCannotCompleteAnotherArrival() {
        session.beginArrival();
        video.beginArrival();
        video.request();
        shared.onLost();
        session.arrived();
        assertEquals(List.of("request"), events);
        video.arrived();
        assertEquals(List.of("request", "request"), events);
    }

    @Test public void closingAndReopeningSoundBeforePresentationKeepsItsArrival() {
        session.beginArrival();
        session.request();
        session.abandon();
        session.request();
        shared.onLost();
        shared.screenInFront(true);
        assertEquals(List.of("request", "abandon", "request", "request"), events);
    }

    @Test public void anArrivalBeforeSoundStillFinishesWhenItsScreenComes() {
        session.beginArrival();
        shared.screenInFront(true);
        shared.screenInFront(false);
        session.request();
        shared.onLost();
        assertEquals(List.of("request", "session lost"), events);
    }

    @Test public void aRefusedInitialRequestDoesNotKeepALogicalShare() {
        video.beginArrival();
        granted = false;
        assertFalse(video.request());
        shared.onLost();
        shared.screenInFront(true);
        video.abandon();
        assertEquals(List.of("request"), events);
    }
}
