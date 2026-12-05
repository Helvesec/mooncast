package tv.mooncast.receiver.music;

import static org.junit.Assert.*;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;

public final class BarAimHoldExpiryTest {
    @Test public void aSilentThreeSecondHoldKeepsEveryStepUntilRelease() {
        MeasuredBarSender rig = hold(true);
        rig.at(3_300);
        assertEquals(List.of(70_000L, 413_300L), rig.targets());
        rig.at(5_300);
        assertEquals(rig.positionMs(), rig.aim.shownPositionMs());
    }

    @Test public void missingAcknowledgmentCannotRewindAnOpenGesture() { hold(false); }

    @Test public void anExpiredStartBlockingTheEndHidesThePreviewAfterRelease() {
        MeasuredBarSender rig = hold(false);
        rig.at(30_000);
        assertEquals(rig.positionMs(), rig.aim.shownPositionMs());
        assertEquals(1, rig.orders.size());
        rig.orders.get(0).completion().accept(MusicCommand.Result.ACKNOWLEDGED);
        rig.at(30_699);
        assertEquals(1, rig.orders.size());
        rig.at(30_700);
        assertEquals(2, rig.orders.size());
        assertEquals(440_700, rig.targets().get(1).longValue());
    }

    private static MeasuredBarSender hold(boolean acknowledges) {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.acknowledges = acknowledges;
        rig.down(0, true, 0);
        long previous = rig.aim.shownPositionMs();
        int repeats = 0;
        for (long at = 400; at <= 3_000; at += 50) {
            rig.down(at, true, ++repeats);
            long shown = rig.aim.shownPositionMs();
            assertTrue("hold rewound at " + at, shown >= previous);
            previous = shown;
        }
        rig.up(3_000, true);
        return rig;
    }

    @Test public void anExpiredStartCannotLeaveAnOrphanAfterRelease() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.hold(0, 2_100, true);
        rig.at(30_000);
        assertEquals(rig.positionMs(), rig.aim.shownPositionMs());
        long base = rig.positionMs();
        rig.tap(30_000, true);
        assertEquals(base + 10_000, rig.targets().get(rig.targets().size() - 1).longValue());
    }

    @Test public void anImmobileHoldCannotExposeAnExpiredAimOnReopening() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.tap(0, true);
        rig.tap(3_000, true);
        rig.hold(6_000, 3_000, true);
        rig.at(9_500);
        rig.closeStream();
        rig.reopenStream();
        assertEquals(rig.positionMs(), rig.aim.shownPositionMs());
    }
}
