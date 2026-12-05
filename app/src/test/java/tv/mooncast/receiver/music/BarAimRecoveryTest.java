package tv.mooncast.receiver.music;

import static org.junit.Assert.*;

import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;

public final class BarAimRecoveryTest {
    @Test public void aSilentSenderGetsTheBarBackAfterTwoSeconds() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.tap(0, true);
        rig.at(1_999);
        assertEquals(71_999, rig.aim.shownPositionMs());
        rig.at(2_000);
        assertEquals(rig.positionMs(), rig.aim.shownPositionMs());
        assertEquals(BarAim.AppState.UNKNOWN, rig.aim.appState());
        rig.tap(3_000, true);
        assertEquals(73_000, rig.targets().get(1).longValue());
    }

    @Test public void twoUnconfirmedOrdersMakeTheApplicationImmobile() {
        MeasuredBarSender rig = immobile();
        assertEquals(BarAim.AppState.IMMOBILE, rig.aim.appState());
        rig.hold(6_000, 3_000, true);
        assertEquals(rig.positionMs(), rig.aim.shownPositionMs());
        rig.at(9_500);
        assertEquals(3, rig.orders.size());
        assertEquals(rig.positionMs(), rig.aim.shownPositionMs());
    }

    @Test public void anImmobileApplicationNeverShowsAnAimEvenWhilePressed() {
        MeasuredBarSender rig = immobile();
        rig.down(6_000, false, 0);
        assertEquals(rig.positionMs(), rig.aim.shownPositionMs());
        rig.down(6_400, false, 1);
        assertEquals(rig.positionMs(), rig.aim.shownPositionMs());
        rig.up(6_500, false);
        rig.at(7_000);
        assertEquals(3, rig.orders.size());
    }

    @Test public void aNewStreamReturnsAnImmobileApplicationToUnknown() {
        MeasuredBarSender rig = immobile();
        rig.closeStream();
        rig.reopenStream();
        assertEquals(BarAim.AppState.UNKNOWN, rig.aim.appState());
        rig.down(6_000, true, 0);
        assertTrue(rig.aim.shownPositionMs() > rig.positionMs());
    }

    @Test public void aNewTrackReturnsAnImmobileApplicationToUnknown() {
        MeasuredBarSender rig = immobile();
        rig.aim.track(String.valueOf(1), rig.duration);
        assertEquals(BarAim.AppState.UNKNOWN, rig.aim.appState());
        rig.down(6_000, true, 0);
        assertTrue(rig.aim.shownPositionMs() > rig.positionMs());
    }

    @Test public void aMissingAckRestoresTheClockAfterOneSecondWithoutFreeingTransport() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.reports = false;
        rig.acknowledges = false;
        rig.tap(0, true);
        rig.at(999);
        assertEquals(70_999, rig.aim.shownPositionMs());
        rig.at(1_000);
        assertEquals(rig.positionMs(), rig.aim.shownPositionMs());
        assertFalse(rig.journal.isEmpty());
        assertTrue(rig.accepted.isEmpty());
        // The same request still receives its late answer; no fabricated completion exists.
        rig.orders.get(0).completion().accept(MusicCommand.Result.ACKNOWLEDGED);
        assertEquals(1, rig.orders.size());
        assertTrue(rig.accepted.isEmpty());
    }

    @Test public void aBusyFallbackDoesNotLoseThePress() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.busyUntil = 250;
        rig.tap(0, true);
        assertTrue(rig.orders.isEmpty());
        assertEquals(70_040, rig.aim.shownPositionMs());
        rig.at(1_000);
        assertEquals(1, rig.orders.size());
        assertEquals(350, rig.orders.get(0).atMs());
        assertEquals(70_000 + rig.orders.get(0).atMs(), rig.orders.get(0).targetMs());
    }

    @Test public void aSupersededSubmissionDoesNotLoseThePress() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.supersedeCount = 1;
        rig.tap(0, true);
        assertTrue(rig.orders.isEmpty());
        rig.at(1_000);
        assertEquals(1, rig.orders.size());
        assertEquals(70_000 + rig.orders.get(0).atMs(), rig.orders.get(0).targetMs());
        assertTrue(rig.attempts.size() > 1);
        assertEquals(BarAim.RETRY_MS, rig.orders.get(0).atMs());
    }

    @Test public void anAckWithoutMovementHasNoAcceptedMovementEffect() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.tap(0, true);
        assertTrue(rig.accepted.isEmpty());
        rig.at(2_000);
        assertTrue(rig.accepted.isEmpty());
    }

    @Test public void anAckCanHaveMovementEffectsOnlyAfterAConfirmedJump() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.tap(0, true);
        rig.at(130);
        assertEquals(1, rig.accepted.size());
        rig.reports = false;
        rig.tap(800, false);
        rig.at(850);
        assertEquals(2, rig.accepted.size());
    }

    @Test public void aPausedJumpWaitsForTheFirstReportAfterResume() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.pause(true);
        rig.tap(0, true);
        rig.tap(800, true);
        rig.at(10_000);
        assertEquals(80_000, rig.aim.shownPositionMs());
        assertEquals(BarAim.AppState.UNKNOWN, rig.aim.appState());
        assertTrue(rig.accepted.isEmpty());
        rig.pause(false);
        rig.at(11_000);
        assertEquals(81_000, rig.aim.shownPositionMs());
        rig.report(80_015);
        assertEquals(BarAim.AppState.MOVING, rig.aim.appState());
        assertEquals(rig.positionMs(), rig.aim.shownPositionMs());
        assertEquals(1, rig.accepted.size());
    }

    @Test public void unconfirmedPausedOrdersNeverMakeAnApplicationImmobile() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.pause(true);
        rig.tap(0, true);
        rig.tap(800, true);
        rig.at(10_000);
        rig.pause(false);
        rig.report(60_000);
        rig.at(15_000);
        assertEquals(BarAim.AppState.UNKNOWN, rig.aim.appState());
    }

    @Test public void elapsedPauseTimeIsNotAddedToTheAim() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.reports = false;
        rig.tap(0, true);
        rig.at(500);
        rig.pause(true);
        rig.at(10_000);
        assertEquals(70_500, rig.aim.shownPositionMs());
        rig.pause(false);
        rig.at(10_250);
        assertEquals(70_750, rig.aim.shownPositionMs());
    }

    @Test public void oneOrderInFlightTheNewestWaits() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.acknowledges = false;
        rig.reports = false;
        rig.tap(0, true);
        rig.tap(115, true);
        rig.tap(500, true);
        rig.tap(615, true);
        rig.at(950);
        assertEquals(1, rig.orders.size());
        assertEquals(100_950, rig.aim.shownPositionMs());
        rig.orders.get(0).completion().accept(MusicCommand.Result.ACKNOWLEDGED);
        assertEquals(1, rig.orders.size());
        rig.at(1_650);
        assertEquals(2, rig.orders.size());
        assertEquals(101_650, rig.orders.get(1).targetMs());
        assertTrue(rig.orders.get(1).atMs() - rig.orders.get(0).atMs() >= 700);
    }

    @Test public void aPausedAimWithoutAnAckStillWaitsForAResumeReport() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.acknowledges = false;
        rig.reports = false;
        rig.pause(true);
        rig.tap(0, true);
        rig.at(10_000);
        assertEquals(70_000, rig.aim.shownPositionMs());
        assertEquals(BarAim.AppState.UNKNOWN, rig.aim.appState());
        rig.pause(false);
        rig.at(11_000);
        assertEquals(71_000, rig.aim.shownPositionMs());
        rig.report(70_015);
        assertEquals(BarAim.AppState.MOVING, rig.aim.appState());
    }

    @Test public void aMissingAckRestoresTheClockEvenWithATrailingOrderWaiting() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.acknowledges = false;
        rig.reports = false;
        rig.tap(0, true);
        rig.tap(100, true);
        rig.at(999);
        assertEquals(80_999, rig.aim.shownPositionMs());
        rig.at(1_000);
        assertEquals(rig.positionMs(), rig.aim.shownPositionMs());
        assertTrue(rig.journal.contains("Bar aim clock reason=no_ack pending=true"));
        rig.at(1_400);
        rig.orders.get(0).completion().accept(MusicCommand.Result.ACKNOWLEDGED);
        rig.at(2_100);
        assertEquals(2, rig.orders.size());
        assertEquals(82_100, rig.orders.get(1).targetMs());
    }

    @Test public void aLateBusyOrSupersededResultPreservesTheUnsentPress() {
        for (MusicCommand.Result result : new MusicCommand.Result[] {
                MusicCommand.Result.BUSY, MusicCommand.Result.SUPERSEDED}) {
            MeasuredBarSender rig = new MeasuredBarSender();
            rig.refusedAfterMs = 1_400;
            rig.delayedRefusal = result;
            rig.tap(0, true);
            rig.at(1_000);
            assertEquals(rig.positionMs(), rig.aim.shownPositionMs());
            assertTrue(rig.orders.isEmpty());
            rig.at(1_500);
            assertEquals(1, rig.orders.size());
            assertEquals(70_000 + rig.orders.get(0).atMs(), rig.orders.get(0).targetMs());
        }
    }

    @Test public void aLateAckStillLeavesSevenHundredMillisecondsBeforeTheNextOrder() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.ackDelayMs = 650;
        rig.reports = false;
        rig.tap(0, true);
        rig.tap(115, true);
        rig.at(1_349);
        assertEquals(1, rig.orders.size());
        rig.at(1_350);
        assertEquals(2, rig.orders.size());
        assertEquals(81_350, rig.orders.get(1).targetMs());
    }

    @Test public void naturalPlaybackCannotConfirmAnExpiredAim() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.tap(0, true);
        rig.at(10_000);
        rig.report(70_000);
        assertEquals(BarAim.AppState.UNKNOWN, rig.aim.appState());
        assertTrue(rig.accepted.isEmpty());

        rig = immobile();
        rig.at(13_000);
        rig.report(73_000);
        assertEquals(BarAim.AppState.IMMOBILE, rig.aim.appState());
        assertTrue(rig.accepted.isEmpty());
    }

    @Test public void abandoningAnAimKeepsItsTransportSlotUntilTheReply() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.acknowledges = false;
        rig.reports = false;
        rig.tap(0, true);
        rig.tap(100, true);
        rig.at(200);
        rig.aim.abandon();
        rig.tap(500, false);
        assertEquals(1, rig.orders.size());
        rig.at(800);
        rig.orders.get(0).completion().accept(MusicCommand.Result.ACKNOWLEDGED);
        assertTrue(rig.accepted.isEmpty());
        rig.at(1_499);
        assertEquals(1, rig.orders.size());
        rig.at(1_500);
        assertEquals(2, rig.orders.size());
        assertEquals(51_500, rig.orders.get(1).targetMs());
    }

    @Test public void twoLateBusyResultsDoNotCountAsTwoUnconfirmedOrders() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.reports = false;
        rig.refusedAfterMs = 1_400;
        rig.delayedRefusal = MusicCommand.Result.BUSY;
        rig.tap(0, true);
        rig.at(1_401);
        rig.delayedRefusal = MusicCommand.Result.BUSY;
        rig.at(2_900);
        assertEquals(0, rig.orders.size());
        rig.at(2_950);
        assertEquals(1, rig.orders.size());
        assertEquals(BarAim.AppState.UNKNOWN, rig.aim.appState());
        assertEquals(72_950, rig.aim.shownPositionMs());
    }

    private static MeasuredBarSender immobile() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.tap(0, true);
        rig.tap(3_000, true);
        rig.at(5_000);
        assertEquals(BarAim.AppState.IMMOBILE, rig.aim.appState());
        return rig;
    }
}
