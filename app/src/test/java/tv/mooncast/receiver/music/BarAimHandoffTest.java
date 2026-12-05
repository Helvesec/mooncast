package tv.mooncast.receiver.music;

import static org.junit.Assert.*;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;

public final class BarAimHandoffTest {
    @Test public void anOldReportWithTheSamePositionDoesNotCompleteTheHandoff() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.at(10_000);
        rig.closeStream();
        rig.reopenStream();
        rig.down(10_000, false, 0);
        rig.up(10_000, false);
        rig.outputAvailable = false;
        rig.report(60_000);
        rig.aim.endGesture();
        assertTrue(rig.aim.shownPositionMs() < 61_000);
    }

    @Test public void confirmationWithoutReopenedOutputKeepsTheAimAndNextBase() {
        BarAimMusicRig rig = new BarAimMusicRig();
        rig.open(60_000);
        rig.tap(true);
        rig.replyLast(MusicCommand.Result.ACKNOWLEDGED);
        rig.advance(400);
        rig.closeStream();
        rig.reopenStream();
        rig.playing = false;
        assertNull(rig.audioPosition());
        long before = rig.music.barAim().shownPositionMs();
        rig.report(rig.targets().get(0) + 15, BarAimMusicRig.LENGTH, -230);
        assertTrue(Math.abs(before - rig.music.barAim().shownPositionMs()) <= 500);
        rig.tap(true);
        assertEquals(before + 10_000, rig.music.barAim().shownPositionMs());
    }

    @Test public void confirmationInPauseWaitsThroughReleaseUntilTheOutputAppliesIt() {
        BarAimMusicRig rig = new BarAimMusicRig();
        rig.open(60_000);
        rig.state(true);
        rig.tap(true);
        rig.replyLast(MusicCommand.Result.ACKNOWLEDGED);
        long target = rig.targets().get(0);
        rig.report(target + 15, BarAimMusicRig.LENGTH, 0);
        rig.advance(10_000);
        assertEquals(target, rig.music.barAim().shownPositionMs());
        rig.tap(true);
        assertEquals(target + 10_000, rig.music.barAim().shownPositionMs());
    }

    @Test public void aConfirmedAimWithoutOutputStillHasABoundedHandoff() {
        BarAimMusicRig rig = new BarAimMusicRig();
        rig.open(60_000);
        rig.tap(true);
        rig.replyLast(MusicCommand.Result.ACKNOWLEDGED);
        rig.closeStream();
        rig.reopenStream();
        rig.playing = false;
        rig.report(rig.targets().get(0) + 15, BarAimMusicRig.LENGTH, 0);
        rig.advance(4_500);
        assertEquals(rig.music.positionMs(), rig.music.barAim().shownPositionMs());
    }

    @Test public void theMeasuredReopenedAnchorHandsOffWithoutALargeBackwardStep() {
        BarAimDisplayTrace trace = reopenedOutput(-975);
        assertTrue(trace.describe("reopened", -975), trace.largestRewindMs() <= 500);
        assertEquals("step at the handoff, without subtracting a 50 ms sampling interval",
                247, trace.largestRewindMs(), 5);
    }

    @Test public void anAnchorOnTheReopenedOutputDocumentsTheRemainingBackwardStep() {
        BarAimDisplayTrace trace = reopenedOutput(0);
        assertTrue(trace.describe("reopened", 0), trace.largestRewindMs() > 500);
    }

    @Test public void aFutureReopenedAnchorDocumentsTheRemainingBackwardStep() {
        BarAimDisplayTrace trace = reopenedOutput(2_000);
        assertTrue(trace.describe("reopened", 2_000), trace.largestRewindMs() > 500);
    }

    private static BarAimDisplayTrace reopenedOutput(long anchorOffsetMs) {
        BarAimMusicRig rig = new BarAimMusicRig();
        rig.open(60_000);
        rig.tap(true);
        rig.replyLast(MusicCommand.Result.ACKNOWLEDGED);
        long target = rig.targets().get(0);
        BarAimDisplayTrace trace = new BarAimDisplayTrace(rig);
        trace.advance(400);
        rig.closeStream();
        rig.reopenStream();
        rig.playing = false;
        assertNull(rig.audioPosition());
        trace.sample();
        trace.advance(615);
        Object oldReport = rig.music.progressReport();
        rig.report(target + 594, BarAimMusicRig.LENGTH, anchorOffsetMs);
        trace.sample();
        assertEquals(BarAim.AppState.MOVING, rig.music.barAim().appState());
        assertSame(oldReport, rig.music.progressReport());
        trace.advance(800);
        assertNull(rig.audioPosition());
        assertSame(oldReport, rig.music.progressReport());
        rig.playing = true;
        // Covers the first output and the future anchor, before the bounded handoff.
        trace.advance(2_500);
        assertNotSame(oldReport, rig.music.progressReport());
        assertEquals(target + 594, rig.music.progressReport().positionMs);
        assertEquals(rig.music.positionMs(), rig.music.barAim().shownPositionMs());
        assertEquals(List.of(MusicCommand.position(target)), rig.confirmed);
        System.out.println(trace.describe("reopened", anchorOffsetMs));
        return trace;
    }

}
