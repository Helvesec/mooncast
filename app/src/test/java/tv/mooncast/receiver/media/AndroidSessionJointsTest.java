package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;

/**
 * The Android adapter preserves the publication order exercised by AndroidSessionTest.
 * These source checks cover its direct MediaSession calls, not Android's session service.
 */
public final class AndroidSessionJointsTest {
    @Test public void openingTheAndroidSessionOnlyCreatesItAndInstallsItsCallback()
            throws Exception {
        String adapter = body(source(),
                "private static final class AndroidPlatform implements Platform");
        String opening = body(adapter, "public void open()");

        assertEquals("creation must leave activation to the publication sequence",
                "session = new MediaSession(context, NAME); "
                        + "session.setCallback(new Orders(), main);", compact(opening));
    }

    @Test public void onlyTheActivationAdapterCallsMediaSessionSetActive() throws Exception {
        String source = source();
        String adapter = body(source,
                "private static final class AndroidPlatform implements Platform");
        String activation = body(adapter, "public void setActive(boolean active)");

        assertEquals("the adapter forwards activation and deactivation unchanged",
                "session.setActive(active);", compact(activation));
        assertEquals("no other adapter method may activate the session ahead of its state",
                1, source.split("\\bsession\\s*\\.\\s*setActive\\s*\\(", -1).length - 1);
    }

    private static String source() throws Exception {
        return new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/media/AndroidSession.java").toPath()),
                StandardCharsets.UTF_8);
    }

    private static String compact(String source) {
        return source.replaceAll("\\s+", " ").trim();
    }

    /** Extracts the declared member, including any nested blocks. */
    private static String body(String source, String declaration) {
        int declared = source.indexOf(declaration);
        assertTrue("missing declaration: " + declaration, declared >= 0);
        int opening = source.indexOf('{', declared);
        assertTrue("missing body: " + declaration, opening >= 0);
        int depth = 1;
        for (int index = opening + 1; index < source.length(); index++) {
            char letter = source.charAt(index);
            if (letter == '{') depth++;
            if (letter == '}' && --depth == 0) return source.substring(opening + 1, index);
        }
        throw new AssertionError("unclosed body: " + declaration);
    }
}
