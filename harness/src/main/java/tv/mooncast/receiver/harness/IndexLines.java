package tv.mooncast.receiver.harness;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * The whole lines of an index {@link RecordingSink} writes.
 *
 * <p>The sink writes its index through a buffer, so that of a harness still running, or
 * stopped in the middle of a session, ends wherever the buffer was last emptied: nearly
 * always in the middle of a line. Such an end can look like a line, a size of 305 bytes
 * cut to 30, and only the line feed tells that a line is all there. What follows the last
 * line feed is therefore left out.
 */
final class IndexLines {
    private IndexLines() {}

    static List<String> read(File index) throws IOException {
        byte[] bytes = Files.readAllBytes(index.toPath());
        List<String> lines = new ArrayList<>();
        int start = 0;
        for (int i = 0; i < bytes.length; i++) {
            if (bytes[i] != '\n') continue;
            // A harness on Windows ends its lines with a carriage return and a line feed.
            int end = i > start && bytes[i - 1] == '\r' ? i - 1 : i;
            lines.add(new String(bytes, start, end - start, StandardCharsets.US_ASCII));
            start = i + 1;
        }
        return lines;
    }
}
