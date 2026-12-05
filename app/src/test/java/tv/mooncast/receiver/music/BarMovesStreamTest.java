package tv.mooncast.receiver.music;

import static org.junit.Assert.*;

import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.TrackInfo;

/** Sample display handoff for past, current and future sender anchors. */
@RunWith(Parameterized.class)
public final class BarMovesStreamTest {
    @Parameterized.Parameters(name = "anchor offset {0} ms")
    public static Object[][] anchors() { return new Object[][] {{-230L}, {0L}, {2_000L}}; }

    private final long anchorOffsetMs;

    public BarMovesStreamTest(long anchorOffsetMs) { this.anchorOffsetMs = anchorOffsetMs; }

    @Test public void pausedSidesChainWithoutCountingTheSecondsOfThePause() {
        BarAimMusicRig rig = new BarAimMusicRig();
        rig.open(60_000);
        rig.state(true);
        long from = rig.music.positionMs();
        rig.tap(true);
        rig.replyLast(MusicCommand.Result.ACKNOWLEDGED);
        rig.advance(5_000);
        rig.tap(true);
        rig.replyLast(MusicCommand.Result.ACKNOWLEDGED);
        rig.advance(5_000);
        rig.tap(false);
        rig.replyLast(MusicCommand.Result.ACKNOWLEDGED);
        rig.advance(10_000);
        assertEquals(List.of(from + 10_000, from + 20_000, from + 10_000), rig.targets());
        assertEquals(from, rig.music.positionMs());
        assertEquals(from + 10_000, rig.music.barAim().shownPositionMs());
        assertEquals(BarAim.AppState.UNKNOWN, rig.music.barAim().appState());
    }

    @Test public void aPressBeforeTheFirstResumeReportContinuesFromThePausedAim() {
        BarAimMusicRig rig = new BarAimMusicRig();
        rig.open(60_000);
        rig.state(true);
        long from = rig.music.positionMs();
        rig.tap(true);
        rig.replyLast(MusicCommand.Result.ACKNOWLEDGED);
        rig.advance(8_000);
        rig.state(false);
        rig.advance(500);
        rig.tap(true);
        assertEquals(from + 20_500, rig.targets().get(1).longValue());
        assertEquals(from + 20_500, rig.music.barAim().shownPositionMs());
    }

    @Test public void theConfirmingReportHandsDisplayBackToTheRealSenderClock() {
        BarAimMusicRig rig = new BarAimMusicRig();
        rig.open(30_000);
        rig.tap(true);
        rig.replyLast(MusicCommand.Result.ACKNOWLEDGED);
        long target = rig.targets().get(0);
        BarAimDisplayTrace trace = new BarAimDisplayTrace(rig);
        trace.advance(350);
        rig.report(target + 15, BarAimMusicRig.LENGTH, anchorOffsetMs);
        trace.sample();
        trace.advance(2_150);
        String observation = trace.describe("playing", anchorOffsetMs);
        if (anchorOffsetMs < 0) {
            assertTrue(observation, trace.largestRewindMs() <= 500);
        } else {
            // These synthetic relations document the remaining handoff step.
            assertTrue(observation, trace.largestRewindMs() > 0);
            if (anchorOffsetMs > 0)
                assertTrue(observation, trace.largestRewindMs() > 500);
        }
        assertEquals(target + 15, rig.music.progressReport().positionMs);
        assertEquals(rig.music.positionMs(), rig.music.barAim().shownPositionMs());
        assertEquals(List.of(MusicCommand.position(target)), rig.confirmed);
        System.out.println(observation);
    }

    @Test public void aProgressDuringTheGestureCannotReplaceItsAccumulatedTarget() {
        BarAimMusicRig rig = new BarAimMusicRig();
        rig.open(60_000);
        long from = rig.music.positionMs();
        rig.down(false, 0);
        rig.replyLast(MusicCommand.Result.ACKNOWLEDGED);
        rig.advance(115);
        rig.down(false, 0);
        rig.advance(115);
        rig.down(false, 0);
        rig.advance(268);
        rig.report(from - 10_000 + 15, BarAimMusicRig.LENGTH, anchorOffsetMs);
        assertEquals(from - 30_000 + 498, rig.music.barAim().shownPositionMs());
        rig.advance(63);
        rig.down(false, 0);
        assertEquals(from - 40_000 + 561, rig.music.barAim().shownPositionMs());
        assertEquals("the clock still receives the sender's report",
                from - 10_000 + 15, rig.music.progressReport().positionMs,
                anchorOffsetMs < 0 ? 0 : 10_000);
    }

    @Test public void anAwaitingOrderSurvivesStreamClosureAndReopening() {
        BarAimMusicRig rig = new BarAimMusicRig();
        rig.open(30_000);
        rig.tap(true);
        rig.replyLast(MusicCommand.Result.ACKNOWLEDGED);
        long target = rig.targets().get(0);
        rig.advance(300);
        rig.closeStream();
        rig.advance(300);
        rig.reopenStream();
        rig.advance(415);
        rig.report(target + 594, BarAimMusicRig.LENGTH, anchorOffsetMs);
        assertEquals(BarAim.AppState.MOVING, rig.music.barAim().appState());
        assertEquals(List.of(MusicCommand.position(target)), rig.confirmed);
    }

    @Test public void aChangedTrackDropsBothTheAimAndTheTrailingOrder() {
        BarAimMusicRig rig = new BarAimMusicRig();
        rig.open(30_000);
        rig.down(true, 0);
        rig.replyLast(MusicCommand.Result.ACKNOWLEDGED);
        rig.advance(115);
        rig.down(true, 0);
        rig.music.onTrackInfo(new TrackInfo("\u25cb", "", ""), rig.nanoTime());
        rig.report(1_000, BarAimMusicRig.LENGTH + 10_000, anchorOffsetMs);
        rig.up(true, 0);
        rig.advance(2_000);
        assertEquals(1, rig.targets().size());
        assertEquals(rig.music.positionMs(), rig.music.barAim().shownPositionMs());
        assertTrue(rig.confirmed.isEmpty());
    }

    @Test public void aSilentPlayingSenderBecomesTheBaseAgainAfterExpiry() {
        BarAimMusicRig rig = new BarAimMusicRig();
        rig.open(30_000);
        rig.tap(true);
        rig.replyLast(MusicCommand.Result.ACKNOWLEDGED);
        rig.advance(2_100);
        long from = rig.music.positionMs();
        assertEquals(from, rig.music.barAim().shownPositionMs());
        rig.tap(true);
        assertEquals(from + 10_000, rig.targets().get(1).longValue());
    }
}
