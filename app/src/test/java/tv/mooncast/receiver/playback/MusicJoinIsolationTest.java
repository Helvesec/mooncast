package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import tv.mooncast.receiver.airplay.ReceiverLog;

/** A failed observer belongs to its own fixture and cannot poison later playback proofs. */
public class MusicJoinIsolationTest {
    @Test public void aFailedDiagnosticCannotFailAnotherPlaybackFixture() throws Exception {
        MusicJoinLog failed = failingLog(new AtomicInteger(), false);
        publish(failed);
        assertOwnFailure(failed);
        // Keep the failed observer alive throughout the next fixture, without relying on GC.
        new MusicJoinPreparationTest()
                .diagnosticReportsTheCorrectedSamplesActuallyAcceptedByTheOutput();
        assertOwnFailure(failed);
    }

    @Test public void diagnosticFailureIsReportedOnceEvenWhenItsWarningAlsoFails() {
        AtomicInteger warnings = new AtomicInteger();
        MusicJoinLog failed = failingLog(warnings, true);
        publish(failed);
        assertOwnFailure(failed);
        publish(failed);
        assertOwnFailure(failed);
        assertEquals("one protected warning attempt for this observer", 1, warnings.get());
        MusicJoinLog healthy = new MusicJoinLog(ReceiverLog.NONE, 1, 1000, () -> 0);
        publish(healthy);
        healthy.awaitIdleForTest();
    }

    private static MusicJoinLog failingLog(AtomicInteger warnings, boolean warningFails) {
        return new MusicJoinLog(new ReceiverLog() {
            @Override public void info(String message) {
                throw new IllegalStateException("diagnostic fixture failure");
            }
            @Override public void warn(String message, Throwable failure) {
                warnings.incrementAndGet();
                assertEquals("Music join diagnostic failed", message);
                assertEquals("diagnostic fixture failure", failure.getMessage());
                if (warningFails) throw new IllegalStateException("warning fixture failure");
            }
        }, 1, 1000, () -> 0);
    }

    private static void assertOwnFailure(MusicJoinLog log) {
        try {
            log.awaitIdleForTest();
            fail("the failing observer must retain its own failure");
        } catch (AssertionError failure) {
            assertEquals("Diagnostic worker failed", failure.getMessage());
            assertEquals("diagnostic fixture failure", failure.getCause().getMessage());
        }
    }

    private static void publish(MusicJoinLog log) {
        log.written(new short[800], 0, 800, true, false, 0);
        log.written(new short[400], 0, 400, false, false, 800_000_000L);
        log.poll(1_200_000_000L);
    }
}
