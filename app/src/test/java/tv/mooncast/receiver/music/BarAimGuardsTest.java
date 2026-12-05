package tv.mooncast.receiver.music;

import static org.junit.Assert.*;

import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;

/** Each scenario distinguishes an independent lifecycle guard of the shared aim. */
public final class BarAimGuardsTest {
    @Test public void aPausedFailureDoesNotAddToAnEarlierPlayingFailure() {
        MeasuredBarSender rig = oneFailure();
        rig.pause(true);
        rig.tap(3_000, true);
        rig.at(10_000);
        rig.pause(false);
        rig.report(rig.positionMs());
        rig.at(15_000);
        assertEquals(BarAim.AppState.UNKNOWN, rig.aim.appState());
        assertEquals(rig.positionMs(), rig.aim.shownPositionMs());
        assertTrue(rig.accepted.isEmpty());
    }

    @Test public void aClosedTransportExpiresAtItsReplyAndSpacesTheNextAttempt() {
        refusal(MusicCommand.Result.CLOSED);
    }

    @Test public void aRejectedTransportExpiresAtItsReplyAndSpacesTheNextAttempt() {
        refusal(MusicCommand.Result.REJECTED);
    }

    @Test public void anUnavailableTransportCountsFailuresAndSpacesTheNextAttempt() {
        refusal(MusicCommand.Result.UNAVAILABLE);
    }

    @Test public void aTimedOutTransportCountsFailuresAndSpacesTheNextAttempt() {
        refusal(MusicCommand.Result.TIMED_OUT);
    }

    private static void refusal(MusicCommand.Result result) {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.delayedRefusal = result;
        rig.refusedAfterMs = 500;
        rig.tap(0, true);
        rig.at(499);
        assertTrue(rig.aim.shownPositionMs() > rig.positionMs());
        rig.at(500);
        assertEquals(rig.positionMs(), rig.aim.shownPositionMs());
        String reason = "Bar aim expiration reason=transport_"
                + result.name().toLowerCase(java.util.Locale.ROOT);
        assertTrue(rig.journal.stream().anyMatch(line -> line.startsWith(reason)));
        rig.delayedRefusal = result;
        rig.tap(600, true);
        rig.at(1_199);
        assertEquals(1, rig.attempts.size());
        rig.at(1_200);
        assertEquals(2, rig.attempts.size());
        assertEquals(700, rig.attempts.get(1) - 500);
        rig.at(1_700);
        assertEquals(rig.positionMs(), rig.aim.shownPositionMs());
        assertEquals(BarAim.AppState.IMMOBILE, rig.aim.appState());
        assertTrue(rig.accepted.isEmpty());
    }

    @Test public void anImmobileDelayedStartAccumulatesAllStepsOfItsGesture() {
        MeasuredBarSender rig = oneFailure();
        rig.acknowledges = false;
        rig.tap(3_000, true);
        rig.at(4_000);
        assertEquals(BarAim.AppState.IMMOBILE, rig.aim.appState());
        rig.tap(4_100, true);
        rig.tap(4_215, true);
        rig.at(4_300);
        rig.orders.get(1).completion().accept(MusicCommand.Result.ACKNOWLEDGED);
        rig.at(5_000);
        assertEquals(3, rig.orders.size());
        assertEquals(85_000, rig.orders.get(2).targetMs());
        assertEquals(rig.positionMs(), rig.aim.shownPositionMs());
    }

    @Test public void finishingKeepsAQueuedStartWhenAnEarlierFailureMakesTheAppImmobile() {
        MeasuredBarSender rig = oneFailure();
        rig.acknowledges = false;
        rig.tap(3_000, true);
        rig.tap(3_500, true);
        rig.at(4_000);
        assertEquals(BarAim.AppState.IMMOBILE, rig.aim.appState());
        rig.at(4_100);
        rig.orders.get(1).completion().accept(MusicCommand.Result.ACKNOWLEDGED);
        rig.at(4_800);
        assertEquals("the queued start survives the transition to IMMOBILE",
                3, rig.orders.size());
        assertEquals(84_800, rig.orders.get(2).targetMs());
    }

    @Test public void becomingImmobileDropsAnAlreadyQueuedEnd() {
        MeasuredBarSender rig = oneFailure();
        rig.acknowledges = false;
        rig.tap(3_000, true);
        rig.tap(3_100, true);
        rig.at(4_000);
        assertEquals(BarAim.AppState.IMMOBILE, rig.aim.appState());
        rig.at(4_100);
        rig.orders.get(1).completion().accept(MusicCommand.Result.ACKNOWLEDGED);
        rig.at(4_800);
        assertEquals("an IMMOBILE gesture keeps only its start", 2, rig.orders.size());
    }

    @Test public void aDelayedEndIsDroppedWhenTheStartHasAlreadyReachedTheTrackBoundary() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.duration = 74_000;
        rig.ackDelayMs = 2_000;
        rig.tap(0, true);
        rig.tap(100, true);
        rig.at(2_699);
        assertEquals(1, rig.orders.size());
        rig.at(2_700);
        assertEquals("the final target adds no remaining gain", 1, rig.orders.size());
        assertTrue(rig.journal.contains("Bar aim clock reason=no_final_gain"));
    }

    @Test public void aLateBusyReplyRemovesTheFailureThatMadeTheAppImmobile() {
        MeasuredBarSender rig = oneFailure();
        rig.refusedAfterMs = 1_400;
        rig.delayedRefusal = MusicCommand.Result.BUSY;
        rig.tap(3_000, true);
        rig.at(4_000);
        assertEquals(BarAim.AppState.IMMOBILE, rig.aim.appState());
        rig.at(4_400);
        assertEquals(BarAim.AppState.UNKNOWN, rig.aim.appState());
    }

    @Test public void forgettingReleasesThePreviousSessionsSlotAndSpacingDeadline() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.acknowledges = false;
        rig.tap(0, true);
        rig.at(100);
        rig.aim.forget();
        rig.tap(200, true);
        assertEquals(2, rig.orders.size());
        assertEquals(200, rig.orders.get(1).atMs());
        assertEquals(70_200, rig.orders.get(1).targetMs());
        rig.orders.get(0).completion().accept(MusicCommand.Result.ACKNOWLEDGED);
        assertEquals(2, rig.orders.size());
        assertTrue(rig.accepted.isEmpty());
    }

    @Test public void trackIdentityNeverAppearsInTheAimJournal() {
        MeasuredBarSender rig = new MeasuredBarSender();
        String first = Long.toHexString(0x5eed1234L);
        String second = Long.toHexString(0x5eed5678L);
        rig.aim.track(first, rig.duration);
        rig.tap(0, true);
        rig.at(500);
        rig.aim.track(second, rig.duration);
        rig.tap(800, false);
        rig.at(3_000);
        assertFalse(rig.journal.stream().filter(line -> line.startsWith("Bar aim"))
                .anyMatch(line -> line.contains(first) || line.contains(second)));
    }

    @Test public void aDefinitivePausedRefusalDoesNotAddToAnEarlierPlayingFailure() {
        for (MusicCommand.Result result : new MusicCommand.Result[] {
                MusicCommand.Result.REJECTED, MusicCommand.Result.CLOSED,
                MusicCommand.Result.UNAVAILABLE}) {
            MeasuredBarSender rig = oneFailure();
            rig.pause(true);
            rig.delayedRefusal = result;
            rig.refusedAfterMs = 10;
            rig.tap(3_000, true);
            rig.at(3_100);
            assertEquals(result.name(), BarAim.AppState.UNKNOWN, rig.aim.appState());
            rig.pause(false);
            rig.at(5_000);
            assertEquals(result.name(), BarAim.AppState.UNKNOWN, rig.aim.appState());
            assertTrue(rig.accepted.isEmpty());
        }
    }

    @Test public void pauseTimeCannotWidenTheUpperConfirmationWindow() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.pause(true);
        rig.tap(0, false);
        rig.at(10_000);
        rig.pause(false);
        rig.report(55_000);
        assertEquals(BarAim.AppState.UNKNOWN, rig.aim.appState());
        assertTrue(rig.accepted.isEmpty());
        assertTrue(rig.journal.stream().anyMatch(line -> line.startsWith(
                "Bar aim progress verdict=older position_ms=55000")));
    }

    @Test public void anOriginalWatchCannotExpireTheRemainingBudgetAfterResume() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.tap(0, true);
        rig.at(500);
        rig.pause(true);
        rig.at(1_500);
        rig.pause(false);
        rig.at(2_500);
        rig.report(70_015);
        assertEquals(BarAim.AppState.MOVING, rig.aim.appState());
        assertEquals(1, rig.accepted.size());
        assertEquals(70_000, rig.accepted.get(0).positionMs());
    }

    @Test public void endingAnExpiredHeldOrderRestoresTheNextPressBaseImmediately() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.acknowledges = false;
        rig.down(0, true, 0);
        rig.at(1_100);
        rig.aim.endGesture();
        // Do not read shownPositionMs before the next press: that can itself hand off.
        rig.down(1_200, true, 0);
        assertEquals(rig.positionMs() + 10_000, rig.aim.shownPositionMs());
    }

    private static MeasuredBarSender oneFailure() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.tap(0, true);
        rig.at(2_000);
        assertEquals(BarAim.AppState.UNKNOWN, rig.aim.appState());
        return rig;
    }
}
