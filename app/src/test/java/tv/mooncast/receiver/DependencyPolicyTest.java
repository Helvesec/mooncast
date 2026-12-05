package tv.mooncast.receiver;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.Test;

public final class DependencyPolicyTest {
    @Test public void guavaCannotFallBackToTheVulnerableMedia3Version() throws Exception {
        String build = new String(Files.readAllBytes(Path.of("build.gradle")),
                StandardCharsets.UTF_8);
        assertTrue(build, build.contains("com.google.guava:guava:33.8.0-android"));
        assertFalse(build, build.contains("com.google.guava:guava:33.3.1-android"));
    }
}
