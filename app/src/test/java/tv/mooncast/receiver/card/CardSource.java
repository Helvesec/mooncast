package tv.mooncast.receiver.card;

import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * The source of a class of the cards, for the tests of what is wired to Android: the few
 * lines that take a sum of the classes without Android and hand it on. The test runs from
 * the directory of the app module.
 */
final class CardSource {
    private CardSource() {}

    /**
     * The body of the member of {@code className} that starts with {@code signature}, up to
     * its closing brace at the indent of a member, every run of blanks made one space.
     */
    static String body(String className, String signature) throws IOException {
        String source = new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/card/" + className + ".java").toPath()),
                StandardCharsets.UTF_8);
        int start = source.indexOf(signature);
        assertTrue(signature + " is not in " + className, start >= 0);
        int end = source.indexOf("\n    }", start);
        assertTrue(signature + " has no end in " + className, end > start);
        return source.substring(start, end).replaceAll("\\s+", " ");
    }
}
