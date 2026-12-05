package tv.mooncast.receiver.music;

import static org.junit.Assert.*;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;

public final class BarAimStepVisibilityTest {
    @Test public void anImmobileStepSaysItIsNotShown() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.tap(0, true);
        rig.tap(3_000, true);
        rig.at(5_000);
        rig.journal.clear();
        rig.down(6_000, true, 0);
        rig.down(6_400, true, 1);
        assertTrue(rig.journal.stream().anyMatch(s -> s.startsWith("Bar aim step ")));
        assertTrue(rig.journal.stream().filter(s -> s.startsWith("Bar aim step "))
                .allMatch(s -> s.endsWith(" shown=false")));
    }

    @Test public void aStoppedTransportStepSaysItIsNotShown() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.delayedRefusal = MusicCommand.Result.CLOSED;
        rig.refusedAfterMs = 10;
        rig.down(0, true, 0);
        rig.at(100);
        rig.journal.clear();
        rig.down(400, true, 1);
        assertTrue(rig.journal.stream().anyMatch(s -> s.startsWith("Bar aim step ")
                && s.endsWith(" shown=false")));
    }
}
