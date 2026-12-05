package tv.mooncast.receiver.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import org.junit.Test;

public final class FaultLinesTest {
    private static final long SECOND_NS = 1_000_000_000L;

    private final FaultLines lines = new FaultLines();
    private long nowNs = -5 * SECOND_NS;

    /** Whether a fault of this kind that comes a second after the last one has a line. */
    private boolean line(Throwable fault) {
        nowNs += SECOND_NS;
        return lines.hasALine(fault, nowNs);
    }

    @Test public void theFirstTheSecondTheFourthOfARunHaveALine() {
        StringBuilder which = new StringBuilder();
        for (int i = 1; i <= 20; i++) {
            if (line(new IOException())) which.append(i).append(' ');
        }

        assertEquals("1 2 4 8 16 ", which.toString());
    }

    @Test public void theRunOfAKindGoesOnThroughFaultsOfOtherKinds() {
        assertTrue(line(new IOException()));
        assertTrue(line(new IOException()));
        assertTrue("another kind, its first", line(new IllegalStateException()));
        assertFalse("the third of its kind", line(new IOException()));
        assertTrue("an error is a kind like another", line(new OutOfMemoryError()));
        assertTrue("the fourth", line(new IOException()));
        assertTrue(line(new IllegalStateException()));
        assertFalse(line(new IllegalStateException()));
    }

    @Test public void aKindThatComesBackAfterALongTimeBeginsARun() {
        for (int i = 0; i < 3; i++) line(new IOException());
        nowNs += FaultLines.QUIET_NS - SECOND_NS;
        assertTrue("the fourth, within the time of a run", line(new IOException()));
        assertFalse(line(new IOException()));

        nowNs += FaultLines.QUIET_NS;
        assertTrue("the first of a run", line(new IOException()));
        assertTrue(line(new IOException()));
        assertFalse(line(new IOException()));
    }

    /** Of more kinds than have a run, the one whose last fault is the oldest is forgotten. */
    @Test public void aKindForgottenForOthersBeginsARunWhenItComesBack() {
        Throwable[] kinds = {new IOException(), new IllegalStateException(),
            new IllegalArgumentException(), new OutOfMemoryError()};
        assertEquals(FaultLines.KINDS, kinds.length);
        for (int i = 0; i < 3; i++) {
            for (Throwable kind : kinds) line(kind);
        }
        assertTrue("the fourth of the first kind, which is now the last that came",
                line(kinds[0]));
        // Each of the others is at its third; the oldest is the second of the four.
        assertTrue("a fifth kind", line(new StackOverflowError()));
        assertFalse("kept: the fifth of its kind", line(kinds[0]));
        assertTrue("forgotten for the fifth kind: the first of a run", line(kinds[1]));
        assertTrue("and its second", line(kinds[1]));
        assertTrue("kept: the fourth of its kind", line(kinds[3]));
        assertFalse("and its fifth", line(kinds[3]));
    }
}
