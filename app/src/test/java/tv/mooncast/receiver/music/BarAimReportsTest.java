package tv.mooncast.receiver.music;

import static org.junit.Assert.*;

import java.util.List;
import org.junit.Test;

public final class BarAimReportsTest {
    @Test public void aReportOfAnOlderOrderMovesNeitherTheBarNorTheBase() {
        MeasuredBarSender rig = new MeasuredBarSender(-230, 3_382_543);
        rig.reports = false;
        // Measured orders #18, #19, #20 and #21, relative to the first key event.
        rig.down(0, false, 0);
        rig.up(40, false);
        rig.down(224, false, 0);
        rig.up(264, false);
        rig.down(334, false, 0);
        rig.up(374, false);
        rig.down(438, false, 0);
        rig.up(478, false);
        rig.at(498);
        rig.report(3_372_560);
        assertEquals(3_343_041, rig.aim.shownPositionMs());
        // The output snapshot advanced by only 2 ms between the report and key #22.
        rig.sampleMs -= 61;
        rig.down(561, false, 0);
        assertEquals(3_372_792, rig.positionMs());
        assertEquals(3_333_104, rig.aim.shownPositionMs());
        rig.up(601, false);
        rig.at(901);
        assertEquals(3_333_444, rig.targets().get(1).longValue());
    }

    @Test public void theConfirmingReportHandsTheBarToTheSenderClock() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.reportDelayMs = 656;
        rig.tap(0, true);
        rig.at(655);
        long before = rig.aim.shownPositionMs();
        rig.at(656);
        assertEquals(BarAim.AppState.MOVING, rig.aim.appState());
        assertEquals(rig.positionMs(), rig.aim.shownPositionMs());
        assertTrue(Math.abs(before - rig.aim.shownPositionMs()) <= 500);
        assertEquals(1, rig.accepted.size());
    }

    @Test public void aConfirmationAt684MsIsStillRecognized() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.reportDelayMs = 684;
        rig.tap(0, true);
        rig.at(684);
        assertEquals(BarAim.AppState.MOVING, rig.aim.appState());
        assertEquals(List.of(684L), rig.reportTimes);
        assertEquals(1, rig.accepted.size());
    }

    @Test public void progressDuringAGestureDoesNotReplaceItsAim() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.down(0, true, 0);
        rig.down(115, true, 0);
        rig.at(130);
        assertEquals(BarAim.AppState.MOVING, rig.aim.appState());
        assertEquals(80_130, rig.aim.shownPositionMs());
        assertEquals(70_245, rig.positionMs());
    }

    @Test public void bothStreamAnchorModelsKeepTheGestureBase() {
        for (long anchor : new long[] {-230, 2_000}) {
            MeasuredBarSender rig = new MeasuredBarSender(anchor, 60_000);
            rig.tap(0, true);
            rig.tap(115, true);
            rig.tap(230, false);
            assertEquals(70_270, rig.aim.shownPositionMs());
            rig.at(1_000);
            assertEquals(1, rig.orders.size());
            if (anchor < 0) assertEquals(rig.positionMs(), rig.aim.shownPositionMs());
            else {
                assertEquals(71_000, rig.aim.shownPositionMs());
                rig.at(2_200);
                assertEquals(rig.positionMs(), rig.aim.shownPositionMs());
            }
        }
    }

    @Test public void aLateConfirmationOnAReopenedStreamCounts() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.reports = false;
        rig.tap(0, false);
        rig.at(300);
        rig.closeStream();
        rig.at(510);
        rig.reopenStream();
        rig.at(1_015);
        rig.report(50_594);
        assertEquals(BarAim.AppState.MOVING, rig.aim.appState());
        assertEquals(1, rig.accepted.size());
        assertEquals(rig.positionMs(), rig.aim.shownPositionMs());
    }

    @Test public void aSeekingSenderKeepsTheAimThroughThreeAndAHalfSilentSeconds() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.tap(0, true);
        rig.at(800);
        assertEquals(BarAim.AppState.MOVING, rig.aim.appState());
        rig.quietUntil = 4_315;
        rig.tap(800, false);
        long target = rig.targets().get(1);
        rig.at(4_300);
        assertEquals(target + 3_500, rig.aim.shownPositionMs());
        assertEquals(BarAim.AppState.MOVING, rig.aim.appState());
        rig.at(4_315);
        assertEquals(rig.positionMs(), rig.aim.shownPositionMs());
        assertEquals(2, rig.accepted.size());
    }

    @Test public void sameTrackInformationDoesNotDiscardAPendingAim() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.tap(0, true);
        rig.at(124);
        rig.aim.track("", rig.duration + 1_000);
        assertEquals(70_124, rig.aim.shownPositionMs());
        rig.at(130);
        assertEquals(BarAim.AppState.MOVING, rig.aim.appState());
        assertEquals(1, rig.accepted.size());
    }

    @Test public void aLengthChangeDropsTheAimAndTheTrailingOrder() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.tap(0, true);
        rig.tap(100, true);
        rig.at(300);
        rig.aim.track("", rig.duration + 1_001);
        rig.at(1_500);
        assertEquals(1, rig.orders.size());
        assertEquals(rig.positionMs(), rig.aim.shownPositionMs());
        assertEquals(BarAim.AppState.UNKNOWN, rig.aim.appState());
    }

    @Test public void aTrackIdentityChangeDropsTheAimAndTheTrailingOrder() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.tap(0, true);
        rig.tap(100, true);
        rig.at(300);
        rig.aim.track(String.valueOf(1), rig.duration);
        rig.at(1_500);
        assertEquals(1, rig.orders.size());
        assertEquals(rig.positionMs(), rig.aim.shownPositionMs());
        assertEquals(BarAim.AppState.UNKNOWN, rig.aim.appState());
    }

    @Test public void theSessionEndDropsEverythingIncludingLateReplies() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.reports = false;
        rig.acknowledges = false;
        rig.tap(0, true);
        rig.tap(100, true);
        rig.aim.forget();
        rig.orders.get(0).completion().accept(
                tv.mooncast.receiver.airplay.MusicCommand.Result.ACKNOWLEDGED);
        rig.at(5_000);
        assertEquals(1, rig.orders.size());
        assertEquals(rig.positionMs(), rig.aim.shownPositionMs());
        assertTrue(rig.accepted.isEmpty());
    }

    @Test public void theMeasuredSenderCoalescesReportsToTheLastExecutedOrder() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.send(tv.mooncast.receiver.airplay.MusicCommand.position(70_000), result -> { });
        rig.at(140);
        rig.send(tv.mooncast.receiver.airplay.MusicCommand.position(80_000), result -> { });
        rig.at(280);
        rig.send(tv.mooncast.receiver.airplay.MusicCommand.position(90_000), result -> { });
        rig.at(630);
        assertEquals(List.of(130L, 630L), rig.reportTimes);
        assertEquals(90_015, rig.clock.report().positionMs);
    }
    @Test public void confirmationUsesTheInclusivePositionWindowRatherThanArrivalOrder() {
        for (long offset : new long[] {-301, -300, 800, 801}) {
            MeasuredBarSender rig = new MeasuredBarSender();
            rig.reports = false;
            rig.tap(0, true);
            rig.at(500);
            rig.report(70_000 + offset);
            boolean confirms = offset == -300 || offset == 800;
            assertEquals(confirms ? BarAim.AppState.MOVING : BarAim.AppState.UNKNOWN,
                    rig.aim.appState());
            if (!confirms) assertEquals(70_500, rig.aim.shownPositionMs());
        }
    }

}
