package tv.mooncast.receiver.music;

import static org.junit.Assert.*;
import org.junit.Test;

public final class BarAimPauseDeadlineTest {
    @Test public void anOverdueWatchExpiresWhileTheSenderIsPausedAgain() {
        MeasuredBarSender rig = resumed();
        rig.now = 10_503;
        rig.pause(true);
        rig.at(60_000);
        assertEquals(rig.positionMs(), rig.aim.shownPositionMs());
        assertTrue(rig.journal.stream().anyMatch(s -> s.startsWith("Bar aim expiration reason=resume_report ")));
        assertEquals(BarAim.AppState.UNKNOWN, rig.aim.appState());
    }

    @Test public void aReportAtTheExactPlayedBudgetCannotConfirmDuringAnotherPause() {
        MeasuredBarSender rig = resumed();
        rig.now = 10_500;
        rig.pause(true);
        // A report can be handled before the delayed watch on the same main-thread turn.
        rig.report(70_015);
        rig.at(60_000);
        assertTrue(rig.accepted.isEmpty());
        assertEquals(BarAim.AppState.UNKNOWN, rig.aim.appState());
        assertFalse(rig.journal.stream().anyMatch(s -> s.contains("verdict=confirmation")));
    }

    @Test public void theOrdinaryResumeDeadlineKeepsItsNormalReason() {
        MeasuredBarSender rig = resumed();
        rig.at(10_500);
        assertTrue(rig.journal.stream().anyMatch(s -> s.startsWith("Bar aim expiration reason=no_confirmation ")));
    }

    private static MeasuredBarSender resumed() {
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
