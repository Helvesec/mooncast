package tv.mooncast.receiver;

import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.Test;

public class CoreControlJournalTest {
    @Test public void anImmediateRenameJournalsItsStatusWithoutTheName() throws IOException {
        assertJournalCall("if (step == Rename.Step.NOW) {",
                "log.info(\"The name of the device changed: the receiver starts again\");");
    }

    @Test public void aDeferredRenameJournalsItsStatusWithoutTheName() throws IOException {
        assertJournalCall("if (step == Rename.Step.LATER) {",
                "log.info(\"The name of the device changed: the receiver starts again\""
                        + " + \" once the sender it serves has left\");");
    }

    @Test public void aFailedStartJournalsItsExceptionTypeWithoutTheMessage() throws IOException {
        assertJournalCall("catch (IOException | RuntimeException failure) {",
                "log.warn(\"The receiver could not start (\""
                        + " + failure.getClass().getSimpleName() + \")\", null);");
    }

    private static void assertJournalCall(String branch, String expected) throws IOException {
        String source = new String(Files.readAllBytes(
                Paths.get("src/main/java/tv/mooncast/receiver/CoreControl.java")),
                StandardCharsets.UTF_8);
        String normalized = source.replaceAll("\\s+", " ");
        int start = normalized.indexOf(branch);
        assertTrue("Unexpected receiver journal call", start >= 0
                && normalized.substring(start + branch.length()).trim().startsWith(expected));
    }
}
