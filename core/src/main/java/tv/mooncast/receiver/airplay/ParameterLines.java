package tv.mooncast.receiver.airplay;

import java.nio.charset.Charset;
import tv.mooncast.receiver.net.BodyBudget;

/**
 * A body of {@code text/parameters}: lines of {@code name: value}, as a sender writes its
 * volume, or the address of a video in the oldest form of a play request.
 *
 * <p>A sender writes two or three such lines, of a few hundred bytes. What it costs to cut a
 * body into lines and to keep them follows their number, not what they say: a megabyte of
 * lines of five bytes each is two hundred thousand names, some forty megabytes of memory
 * for one request, and a few connections at once were all the memory there is. So a body is
 * cut only when it is short ({@link #MAX_BYTES}) and has few lines ({@link #MAX_LINES}),
 * and both are known before anything is made of it.
 */
final class ParameterLines {
    /** As long as a body may be without counting among the bodies in flight. */
    static final int MAX_BYTES = BodyBudget.UNCOUNTED_BYTES;
    /** Twenty times what a sender writes. */
    static final int MAX_LINES = 64;

    private ParameterLines() {}

    /**
     * The lines of {@code body}, without their ends; null when it is longer or has more
     * lines than parameters have, and then nothing was made of it.
     */
    static String[] of(byte[] body, Charset charset) {
        if (body.length > MAX_BYTES) return null;
        int ends = 0;
        for (byte next : body) {
            if (next == '\n' && ++ends > MAX_LINES) return null;
        }
        return new String(body, charset).split("\r?\n");
    }
}
