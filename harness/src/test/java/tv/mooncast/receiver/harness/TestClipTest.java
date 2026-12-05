package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

/** Where the clips of the harness tests come from: make-clips.sh, beside them. */
public final class TestClipTest {
    /** An option of x264 among the options of the encoder: after -c:v libx264, before the output. */
    private static final String ENCODER_THREADS = "-c:v libx264( \\S+)*? -threads ";

    /** A command of the script runs ffmpeg and writes the clip of the end-to-end tests by its name. */
    @Test public void theScriptBesideTheClipWritesItByItsName() throws Exception {
        assertNotNull("no command of make-clips.sh writes " + TestClip.NAME, endToEnd());
    }

    /**
     * x264 writes the number of its threads into the clip it encodes, and another number gives
     * other bytes: the script gives each clip the number the clip holds, so that it rebuilds the
     * same bytes on any machine. The number is an option of the encoder in the command of
     * ffmpeg that writes the clip; the replay clips get theirs through the fourth argument of
     * make_clip.
     */
    @Test public void theScriptGivesEachClipTheThreadsItWasEncodedWith() throws Exception {
        String endToEnd = endToEnd();
        assertNotNull("no command of make-clips.sh writes " + TestClip.NAME, endToEnd);
        Matcher threads = Pattern.compile(ENCODER_THREADS + "(\\d+) ").matcher(endToEnd);
        assertTrue("the command of " + TestClip.NAME + " gives x264 no threads", threads.find());
        assertEquals(TestClip.NAME, threadsIn(TestClip.NAME), threads.group(2));

        List<String> function = function("make_clip");
        String replay = null;
        for (String command : function) {
            if (command.startsWith("\"$ffmpeg\" ")
                    && command.endsWith(" \"replay-${1}-${2}x${3}-30fps-1s.h264\"")) {
                replay = command;
            }
        }
        assertNotNull("make_clip runs no ffmpeg that writes a replay clip", replay);
        assertTrue("make_clip does not hand its fourth argument to x264",
                Pattern.compile(ENCODER_THREADS + "\"\\$4\" ").matcher(replay).find());

        Pattern call = Pattern.compile("make_clip (\\w+) (\\d+) (\\d+) (\\d+)");
        int clips = 0;
        for (String command : commands()) {
            Matcher made = call.matcher(command);
            if (!made.matches()) continue;
            String clip = "replay-" + made.group(1) + "-" + made.group(2) + "x" + made.group(3)
                    + "-30fps-1s.h264";
            assertEquals(clip, threadsIn(clip), made.group(4));
            clips++;
        }
        assertEquals("the two replay clips, each with its threads", 2, clips);
    }

    /** The command of ffmpeg that writes the clip of the end-to-end tests, or null. */
    private static String endToEnd() throws IOException {
        for (String command : commands()) {
            if (command.startsWith("\"$ffmpeg\" ") && command.endsWith(" -f h264 " + TestClip.NAME)) {
                return command;
            }
        }
        return null;
    }

    /** The commands in the body of a function of the script. */
    private static List<String> function(String name) throws IOException {
        List<String> body = new ArrayList<>();
        boolean inside = false;
        for (String command : commands()) {
            if (command.equals(name + "() {")) {
                inside = true;
            } else if (inside && command.equals("}")) {
                return body;
            } else if (inside) {
                body.add(command);
            }
        }
        throw new AssertionError(name + " is not defined in make-clips.sh");
    }

    /**
     * The commands of the script as bash runs them: a comment, after a blank or after ; & | ( ),
     * is left out, and a line that ends with a backslash goes on with the next one.
     */
    private static List<String> commands() throws IOException {
        String script = new String(resource("make-clips.sh"), StandardCharsets.UTF_8);
        List<String> commands = new ArrayList<>();
        StringBuilder command = new StringBuilder();
        for (String line : script.split("\\R")) {
            String code = line.replaceAll("(^|[ \\t;&|()])#.*$", "$1").strip();
            if (code.endsWith("\\")) {
                command.append(code, 0, code.length() - 1).append(' ');
                continue;
            }
            command.append(code);
            String whole = command.toString().replaceAll("\\s+", " ").strip();
            if (!whole.isEmpty()) commands.add(whole);
            command.setLength(0);
        }
        return commands;
    }

    /** The number of threads x264 wrote into the options it leaves in the clip. */
    private static String threadsIn(String clip) throws IOException {
        Matcher threads = Pattern.compile(" threads=(\\d+) ")
                .matcher(new String(resource(clip), StandardCharsets.ISO_8859_1));
        assertTrue(clip + " holds no options of x264", threads.find());
        return threads.group(1);
    }

    private static byte[] resource(String name) throws IOException {
        try (InputStream in = TestClip.class.getResourceAsStream(name)) {
            assertNotNull(name + " missing from the test resources", in);
            return in.readAllBytes();
        }
    }
}
