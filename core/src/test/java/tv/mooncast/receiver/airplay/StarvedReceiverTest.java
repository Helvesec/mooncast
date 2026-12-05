package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.bouncycastle.math.ec.rfc8032.Ed25519;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;

/**
 * A thread of a session that finds no memory left, not even for the smallest object: the
 * rule of any other fault holds. Tried in a JVM of its own, see {@link StarvedReceiver}.
 */
public final class StarvedReceiverTest {
    @Rule public final Timeout limit = Timeout.seconds(180);

    /**
     * The end of a session said first that the session was closed, then made each of its
     * steps: with no memory for the first of them the error left the end there, the ports
     * of the session stayed bound, and as nothing closes a session twice every sender
     * that came afterwards was refused, the memory long since back, until the process was
     * started again. The end of a connection was made the same way: the room that the
     * body of its request held among the bodies in flight was never given back.
     */
    @Test public void aThreadThatFindsNoMemoryLeftGivesBackWhatItsSenderHeld()
            throws Exception {
        endsWell("connection");
    }

    /**
     * The same, where the first session that the process closes is closed by a thread that
     * found no memory left: the name its end is told by was made only then, and the end
     * did not take a step. Its ports stayed bound, and every sender after it was refused.
     * So it was when the runtime closed for the first time a socket that a thread waited
     * on, which takes memory: the receiver now makes that close as it starts.
     */
    @Test public void theFirstSessionToEndGivesBackItsPortsWithNoMemoryLeft()
            throws Exception {
        endsWell("session");
    }

    /** Runs the trial in a JVM of its own, {@code first} ending first, and asks it ended well. */
    private static void endsWell(String first) throws Exception {
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        String classes = String.join(File.pathSeparator, whereIs(StarvedReceiver.class),
                whereIs(AirPlayReceiver.class), whereIs(Ed25519.class));
        // The heap and the collector the trial was measured with.
        Process trial = new ProcessBuilder(java, "-Xmx48m", "-XX:+UseG1GC", "-cp", classes,
                StarvedReceiver.class.getName(), first).redirectErrorStream(true).start();
        String told;
        try {
            // Read to its end: the trial ends by itself, whatever becomes of it.
            told = new String(trial.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(told, trial.waitFor(30, TimeUnit.SECONDS));
        } finally {
            trial.destroyForcibly();
        }

        assertEquals(told, 0, trial.exitValue());
    }

    private static String whereIs(Class<?> loaded) throws Exception {
        return Path.of(loaded.getProtectionDomain().getCodeSource().getLocation().toURI())
                .toString();
    }
}
