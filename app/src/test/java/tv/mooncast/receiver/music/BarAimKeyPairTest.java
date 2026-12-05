package tv.mooncast.receiver.music;

import static org.junit.Assert.*;
import org.junit.Test;

public final class BarAimKeyPairTest {
    @Test public void losingTheMarkDoesNotLoseThePhysicalRelease() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.down(0, true, 0);
        rig.aim.endGesture();
        rig.up(100, true);
        rig.up(150, true);
        assertEquals(1, lines(rig, "DOWN"));
        assertEquals(1, lines(rig, "UP"));
    }

    @Test public void abandoningTheAimDoesNotLoseThePhysicalRelease() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.down(0, true, 0);
        rig.aim.abandon();
        rig.up(100, true);
        assertEquals(1, lines(rig, "DOWN"));
        assertEquals(1, lines(rig, "UP"));
    }

    @Test public void settlingAStuckGestureDoesNotLoseThePhysicalRelease() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.down(0, true, 0);
        rig.up(1_600, true);
        assertEquals(1, lines(rig, "DOWN"));
        assertEquals(1, lines(rig, "UP"));
    }

    @Test public void aGuardedPressHasEitherBothKeyLinesOrNeither() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.times = false;
        rig.down(0, true, 0);
        rig.up(100, true);
        assertEquals(lines(rig, "DOWN"), lines(rig, "UP"));
    }

    @Test public void forgettingCannotPairANewUnloggedPressWithAnOldLostRelease() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.down(0, true, 0);
        rig.at(500);
        rig.aim.forget();
        rig.up(60_000, true);
        assertEquals(1, lines(rig, "DOWN"));
        assertEquals(0, lines(rig, "UP"));
    }

    private static long lines(MeasuredBarSender rig, String action) {
        return rig.journal.stream().filter(s -> s.startsWith("Bar aim " + action + " ")).count();
    }
}
