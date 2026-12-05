package tv.mooncast.receiver.music;

import static org.junit.Assert.*;
import org.junit.Test;

public final class BarAimReleaseJournalTest {
    @Test public void anUnmatchedReleaseDoesNotCreateAnUpLine() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.up(0, false);
        assertTrue(rig.journal.stream().noneMatch(line -> line.startsWith("Bar aim UP")));
        rig.down(100, true, 0);
        rig.up(140, false);
        assertTrue(rig.journal.stream().noneMatch(line -> line.startsWith("Bar aim UP")));
        rig.up(150, true);
        assertEquals(1, rig.journal.stream().filter(line -> line.startsWith("Bar aim UP")).count());
    }
}
