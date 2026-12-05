package tv.mooncast.receiver.music;

import static org.junit.Assert.*;

import java.util.List;
import org.junit.Test;

public final class BarAimGestureTest {
    @Test public void aPressMovesTheBarAtOnceBeforeAnyReport() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.down(0, true, 0);
        assertEquals(70_000, rig.aim.shownPositionMs());
        assertEquals(60_000, rig.positionMs());
        assertTrue(rig.changes > 0);
        assertTrue(rig.reportTimes.isEmpty());
    }

    @Test public void anIsolatedPressSendsOneOrderAtOnce() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.tap(0, true);
        assertEquals(List.of(70_000L), rig.targets());
        assertEquals(0, rig.orders.get(0).atMs());
        rig.at(1_000);
        assertEquals(1, rig.orders.size());
    }

    @Test public void aHeldSideStepsLikeTheVideoHud() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.down(0, true, 0);
        assertEquals(70_000, rig.aim.shownPositionMs());
        rig.down(400, true, 1);
        assertEquals(80_400, rig.aim.shownPositionMs());
        for (int repeat = 2; repeat <= 4; repeat++) rig.down(350 + repeat * 50, true, repeat);
        assertEquals(80_550, rig.aim.shownPositionMs());
        rig.down(600, true, 5);
        assertEquals(90_600, rig.aim.shownPositionMs());
        rig.down(800, true, 9);
        assertEquals(100_800, rig.aim.shownPositionMs());
        assertEquals(1, rig.orders.size());
    }

    @Test public void aBurstOfDistinctPressesStepsOnEachPressAndIsOneGesture() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.tap(0, true);
        rig.tap(115, true);
        rig.tap(230, true);
        assertEquals(90_270, rig.aim.shownPositionMs());
        assertEquals(1, rig.orders.size());
        rig.at(699);
        assertEquals(1, rig.orders.size());
        rig.at(710);
        assertEquals(List.of(70_000L, 90_710L), rig.targets());
    }

    @Test public void aFourSecondHoldSendsTwoOrders() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.hold(0, 4_000, true);
        assertEquals(1, rig.orders.size());
        assertEquals(714_000, rig.aim.shownPositionMs());
        rig.at(4_299);
        assertEquals(1, rig.orders.size());
        rig.at(4_300);
        assertEquals(List.of(70_000L, 714_300L), rig.targets());
    }

    @Test public void ordersLeaveAtLeast700MsApart() {
        MeasuredBarSender rig = new MeasuredBarSender();
        for (long t = 0; t <= 2_400; t += 400) rig.tap(t, true);
        rig.at(3_500);
        assertTrue(rig.orders.size() > 2);
        for (int i = 1; i < rig.orders.size(); i++)
            assertTrue(rig.orders.get(i).atMs() - rig.orders.get(i - 1).atMs() >= 700);
        assertTrue(rig.targets().get(rig.targets().size() - 1) > 120_000);
    }

    @Test public void theOtherSideContinuesFromTheAim() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.down(0, true, 0);
        rig.down(115, true, 0);
        rig.down(230, false, 0);
        assertEquals(70_230, rig.aim.shownPositionMs());
        rig.up(250, true);
        rig.at(600);
        assertEquals(1, rig.orders.size());
        rig.up(610, false);
        rig.at(910);
        assertEquals(1, rig.orders.size());
    }

    @Test public void aNewGestureUsesTheTrailingOrderThatHasNotLeftYet() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.tap(0, true);
        rig.tap(100, true);
        rig.at(450);
        assertEquals(1, rig.orders.size());
        rig.tap(500, true);
        assertEquals(90_540, rig.aim.shownPositionMs());
        rig.at(710);
        assertEquals(List.of(70_000L, 90_710L), rig.targets());
        rig.at(1_500);
        assertEquals(2, rig.orders.size());
    }

    @Test public void aPressWhileAnOrderAwaitsChainsFromItsTarget() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.reports = false;
        rig.tap(0, true);
        rig.tap(800, true);
        assertEquals(List.of(70_000L, 80_800L), rig.targets());
        assertEquals(80_840, rig.aim.shownPositionMs());
    }

    @Test public void aLostReleaseEndsTheGestureAfter1500Ms() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.down(0, true, 0);
        rig.down(400, true, 1);
        rig.at(1_899);
        assertEquals(1, rig.orders.size());
        rig.at(1_900);
        assertEquals(List.of(70_000L, 81_900L), rig.targets());
    }

    @Test public void leavingTheBarEndsTheGestureAndSendsTheAim() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.down(0, true, 0);
        rig.down(400, true, 1);
        rig.at(800);
        rig.aim.endGesture();
        assertEquals(List.of(70_000L, 80_800L), rig.targets());
    }

    @Test public void abandoningAGestureDoesNotSendItsFinalAim() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.down(0, true, 0);
        rig.down(400, true, 1);
        rig.aim.abandon();
        rig.at(4_000);
        assertEquals(1, rig.orders.size());
        assertEquals(rig.positionMs(), rig.aim.shownPositionMs());
    }

    @Test public void leftAtZeroDoesNothing() {
        MeasuredBarSender rig = new MeasuredBarSender(-230, 0);
        rig.down(0, false, 0);
        rig.at(2_000);
        assertTrue(rig.orders.isEmpty());
    }

    @Test public void leftNearTheStartStopsAtZero() {
        MeasuredBarSender rig = new MeasuredBarSender(-230, 500);
        rig.down(0, false, 0);
        assertEquals(List.of(0L), rig.targets());
        assertEquals(0, rig.aim.shownPositionMs());
    }

    @Test public void rightNearTheEndStopsOneSecondShort() {
        MeasuredBarSender rig = new MeasuredBarSender(-230, 59_000);
        rig.duration = 65_000;
        rig.down(0, true, 0);
        assertEquals(List.of(64_000L), rig.targets());
        assertEquals(64_000, rig.aim.shownPositionMs());
    }

    @Test public void rightGainingUnderOneSecondDoesNothing() {
        MeasuredBarSender rig = new MeasuredBarSender(-230, 63_500);
        rig.duration = 65_000;
        rig.down(0, true, 0);
        assertTrue(rig.orders.isEmpty());
        assertEquals(63_500, rig.aim.shownPositionMs());
    }

    @Test public void theRunningAimNeverPassesTheEndGuard() {
        MeasuredBarSender rig = new MeasuredBarSender(-230, 59_000);
        rig.duration = 65_000;
        rig.down(0, true, 0);
        rig.at(900);
        assertEquals(64_000, rig.aim.shownPositionMs());
    }

    @Test public void unknownDurationOrHiddenTimesDoNothing() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.duration = 0;
        rig.tap(0, true);
        rig.duration = 100_000;
        rig.times = false;
        rig.tap(500, true);
        rig.at(2_000);
        assertTrue(rig.orders.isEmpty());
    }

    @Test public void thePausedAimDoesNotRunAndIsSent() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.pause(true);
        rig.tap(0, true);
        rig.tap(100, true);
        rig.at(710);
        assertEquals(List.of(70_000L, 80_000L), rig.targets());
        rig.at(10_000);
        assertEquals(80_000, rig.aim.shownPositionMs());
        assertEquals(BarAim.AppState.UNKNOWN, rig.aim.appState());
    }
    @Test public void unavailableTimesDiscardATrailingOrderBeforeItLeaves() {
        for (boolean unknownDuration : new boolean[] {true, false}) {
            MeasuredBarSender rig = new MeasuredBarSender();
            rig.tap(0, true);
            rig.tap(100, true);
            rig.at(600);
            if (unknownDuration) rig.duration = 0;
            else rig.times = false;
            rig.at(1_000);
            assertEquals(1, rig.orders.size());
        }
    }

}
