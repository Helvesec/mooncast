package tv.mooncast.receiver.music;

import static org.junit.Assert.*;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;

public final class BarAimPlayedBudgetTest {
    @Test public void resumingKeepsOnlyTheUnspentConfirmationBudget() {
        MeasuredBarSender rig = pausedAfterPlaying();
        rig.at(10_499);
        assertTrue(rig.aim.shownPositionMs() > rig.positionMs());
        rig.at(10_500);
        assertEquals(rig.positionMs(), rig.aim.shownPositionMs());
        assertTrue(rig.accepted.isEmpty());
        assertEquals(BarAim.AppState.UNKNOWN, rig.aim.appState());
    }

    @Test public void anotherPauseCannotConfirmAnOrderPastItsPlayedBudget() {
        MeasuredBarSender rig = pausedAfterPlaying();
        rig.at(11_000);
        rig.pause(true);
        rig.at(60_000);
        rig.report(70_015);
        assertEquals(BarAim.AppState.UNKNOWN, rig.aim.appState());
        assertTrue(rig.accepted.isEmpty());
        assertFalse(rig.journal.stream().anyMatch(s -> s.contains("verdict=confirmation")));
    }

    @Test public void aReportBeforeADelayedTimerExpiresEvenDuringAnotherPause() {
        MeasuredBarSender rig = pausedAfterPlaying();
        // The main-thread report and pause can be handled before overdue delayed tasks.
        rig.now = 11_000;
        rig.pause(true);
        rig.now = 60_000;
        rig.report(70_015);
        assertEquals(BarAim.AppState.UNKNOWN, rig.aim.appState());
        assertTrue(rig.accepted.isEmpty());
        assertTrue(rig.journal.stream().anyMatch(s -> s.startsWith("Bar aim expiration reason=resume_report ")));
        assertFalse(rig.journal.stream().anyMatch(s -> s.contains("verdict=confirmation")));
    }

    @Test public void aPausedReversalStillNeedsMovementWhileReopenedSoundIsPending() {
        BarAimMusicRig rig = new BarAimMusicRig();
        rig.open(60_000);
        rig.state(true);
        long from = rig.music.positionMs();
        rig.tap(true);
        rig.replyLast(MusicCommand.Result.ACKNOWLEDGED);
        rig.advance(1_000);
        rig.tap(false);
        rig.replyLast(MusicCommand.Result.ACKNOWLEDGED);
        rig.advance(1_000);
        rig.closeStream();
        rig.music.onViewerCommand(MusicCommand.PLAY);
        rig.replyLast(MusicCommand.Result.ACCEPTED);
        rig.reopenStream();
        rig.state(false);
        rig.playing = false;
        rig.advance(1_200);
        rig.report(from + 1_200, BarAimMusicRig.LENGTH, 0);
        assertEquals(BarAim.AppState.UNKNOWN, rig.music.barAim().appState());
        assertTrue(rig.confirmed.isEmpty());
        assertTrue(rig.journal.stream().anyMatch(s -> s.contains("verdict=older")));
    }

    @Test public void aPreviousOrderPastItsPlayedBudgetCannotProveMovement() {
        MeasuredBarSender rig = pausedAfterPlaying();
        rig.tap(10_400, false);
        rig.now = 11_000;
        rig.pause(true);
        rig.now = 60_000;
        rig.report(70_015);
        assertEquals(BarAim.AppState.UNKNOWN, rig.aim.appState());
        assertTrue(rig.accepted.isEmpty());
        assertTrue(rig.journal.stream().anyMatch(s -> s.startsWith("Bar aim expiration reason=resume_report ")));
    }

    private static MeasuredBarSender pausedAfterPlaying() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.tap(0, true);
        rig.at(1_500);
        rig.pause(true);
        rig.at(10_000);
        rig.pause(false);
        return rig;
    }
}
