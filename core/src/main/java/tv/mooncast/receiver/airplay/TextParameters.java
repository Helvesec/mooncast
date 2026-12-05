package tv.mooncast.receiver.airplay;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The lines of a {@code text/parameters} body: a name, a colon, a value. A sender writes
 * one or two of them, tens of bytes in all (a volume was measured at 19 bytes).
 *
 * <p>Anybody may send such a body, before any pairing. One over {@link #MAX_BYTES}, or of
 * more lines than {@link ParameterLines} cuts, is not read at all, and of one that is read
 * no more than {@link #MAX_PARAMETERS} lines are kept: what the receiver does with a body,
 * and what it writes of it in its log, stay as small as what a sender really says.
 */
final class TextParameters {
    static final int MAX_BYTES = 4 * 1024;
    static final int MAX_PARAMETERS = 16;

    static final class Parameter {
        final String name;
        final String value;

        Parameter(String name, String value) {
            this.name = name;
            this.value = value;
        }
    }

    /** The first parameters of the body, in its order. */
    final List<Parameter> kept;
    /** How many parameters followed the last one kept; they were not read. */
    final int more;

    private TextParameters(List<Parameter> kept, int more) {
        this.kept = Collections.unmodifiableList(kept);
        this.more = more;
    }

    /**
     * @return null when the body is too long, or of too many lines, to be the parameters
     *     of a sender: {@link #unread} then says which
     */
    static TextParameters read(byte[] body) {
        if (body.length > MAX_BYTES) return null;
        String[] lines = ParameterLines.of(body, StandardCharsets.US_ASCII);
        if (lines == null) return null;
        List<Parameter> kept = new ArrayList<>();
        int more = 0;
        for (String line : lines) {
            int colon = line.indexOf(':');
            if (colon < 0) continue;
            if (kept.size() == MAX_PARAMETERS) {
                more++;
                continue;
            }
            kept.add(new Parameter(line.substring(0, colon).trim(),
                    line.substring(colon + 1).trim()));
        }
        return new TextParameters(kept, more);
    }

    /** The single parameter the receiver serves in a GET_PARAMETER request. */
    static boolean asksForVolume(byte[] body) {
        return body.length <= 64
                && new String(body, StandardCharsets.US_ASCII).trim().equals("volume");
    }

    /** Why {@link #read} made nothing of {@code body}, for the log. */
    static String unread(byte[] body) {
        return "parameters not read: over " + (body.length > MAX_BYTES
                ? MAX_BYTES + " bytes" : ParameterLines.MAX_LINES + " lines");
    }

    /**
     * The volume a value gives, in decibels; null when it is not a number, or not a finite
     * one. The receiver and its log both read a volume here, so that the line of the log
     * says "unreadable" of the values the receiver leaves alone, and of no other.
     */
    static Double volume(String value) {
        try {
            double decibels = Double.parseDouble(value);
            return Double.isFinite(decibels) ? decibels : null;
        } catch (NumberFormatException malformed) {
            return null;
        }
    }

    /**
     * The three stream positions a progress gives, each a count of samples on 32 bits: the
     * beginning of the track, where it is, its end; null when the value is anything else.
     */
    static long[] progress(String value) {
        String[] texts = value.split("/");
        if (texts.length != 3) return null;
        long[] positions = new long[3];
        try {
            for (int i = 0; i < 3; i++) {
                String digits = texts[i].trim();
                if (digits.isEmpty() || digits.length() > 10) return null;
                positions[i] = Long.parseLong(digits);
                if (positions[i] < 0 || positions[i] > 0xffffffffL) return null;
            }
        } catch (NumberFormatException malformed) {
            return null;
        }
        return positions;
    }
}
