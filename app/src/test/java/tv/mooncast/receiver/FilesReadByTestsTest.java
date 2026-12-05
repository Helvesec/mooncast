package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.Test;

/**
 * Many tests of the app read its sources from the disk: the texts, the layouts, the drawings,
 * the manifest, the licences, the Java code. Gradle runs a test task again only when one of
 * its inputs changed, and what is compiled from these files does not change with each of
 * them: a text, a drawing or a comment changed alone left the task up to date, and the test
 * that guards the file was not run. The build declares what the tests read as inputs of every
 * test task of the app and tells the tests the inputs of their task in
 * {@code mooncast.readByTests}.
 *
 * <p>What this test sees of a read is a path written as a literal, relative to the module, in
 * the first argument of {@code new File}, {@code Paths.get} or {@code Path.of}: each must be
 * under an input of the task. A path given another way (a constant, a method that returns it,
 * {@code user.dir}, a {@code FileReader} or a command line) escapes it, and its file is to be
 * declared in build.gradle by whoever writes such a test; a literal of that form that names
 * no file of the project makes it fail.
 */
public class FilesReadByTestsTest {
    /**
     * A relative path a test writes as a literal to {@code new File}, {@code Paths.get} or
     * {@code Path.of}, from the module the tests run from.
     */
    private static final Pattern NAMED =
            Pattern.compile("(?:new File|Paths\\.get|Path\\.of)\\(\\s*\"([^\"/][^\"]*)\"");

    private static List<Path> declared() {
        String said = System.getProperty("mooncast.readByTests");
        assertNotNull("the build does not say what the test task reads", said);
        List<Path> paths = new ArrayList<>();
        for (String path : said.split(",")) {
            if (!path.isEmpty()) paths.add(Paths.get(path).normalize());
        }
        assertFalse("the test task declares no file of the project as its input",
                paths.isEmpty());
        return paths;
    }

    @Test public void everyFileATestReadsIsAnInputOfTheTestTask() throws Exception {
        List<Path> inputs = declared();
        List<String> outside = new ArrayList<>();
        int named = 0;
        // Unit tests run in the directory of the module.
        try (Stream<Path> sources = Files.walk(Paths.get("src/test/java"))) {
            for (Path source : sources.filter(Files::isRegularFile).collect(Collectors.toList())) {
                Matcher path = NAMED.matcher(
                        new String(Files.readAllBytes(source), StandardCharsets.UTF_8));
                while (path.find()) {
                    named++;
                    Path read = Paths.get(path.group(1)).normalize();
                    if (inputs.stream().noneMatch(read::startsWith)) {
                        outside.add(source.getFileName() + " reads " + path.group(1));
                    }
                }
            }
        }
        assertTrue("only " + named + " paths named by the tests", named > 10);
        assertEquals(List.of(), outside);
    }

    @Test public void theInputsAreFilesOfTheProject() {
        for (Path input : declared()) {
            assertFalse(input + " is outside the project", input.isAbsolute());
            assertTrue(input + " does not exist", Files.exists(input));
            assertFalse(input + " is built", isBuilt(input));
        }
    }

    /** In a folder of what Gradle builds, of this module or of another one. */
    private static boolean isBuilt(Path path) {
        for (Path name : path) {
            if (name.toString().equals("build")) return true;
        }
        return false;
    }
}
