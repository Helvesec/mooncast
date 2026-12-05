package tv.mooncast.receiver.airplay;

import java.util.List;
import java.util.Map;
import java.util.Set;
import tv.mooncast.receiver.net.HttpRequest;
import tv.mooncast.receiver.protocol.BplistCodec;
import tv.mooncast.receiver.protocol.BplistException;

/**
 * One line of the log for each thing a sender says or asks on its control connection beside
 * its streams: every {@code SET_PARAMETER}, and the commands of a session ({@code FLUSH},
 * {@code GET_PARAMETER}, {@code POST /command}, {@code /audioMode}, {@code /feedback}). A
 * trial with a real sender is read from these lines: what it sent, of which type, how large.
 *
 * <p>A line gives the type and the size of what was sent, and its value only when the value
 * says nothing of its owner: a volume, a progress, a mode. Texts are told by their length,
 * numbers by their kind and binary values by their size, as a title, a name, an identifier
 * or a picture may be among them.
 */
final class SenderJournal {
    private static final String TEXT_PARAMETERS = "text/parameters";
    private static final String PLIST = "application/x-apple-binary-plist";
    private static final Set<String> MEDIA_TYPES = Set.of(TEXT_PARAMETERS, PLIST,
            "application/x-dmap-tagged", "application/octet-stream", "image/jpeg", "image/png");
    private static final Set<String> KEYS = Set.of("audioMode", "count", "data", "duration",
            "elapsed", "explicit", "params", "position", "rate", "storeIdentifier", "streams",
            "title", "type", "volume");
    private static final Set<String> COMMANDS = Set.of("updateInfo", "updateMRSupportedCommands");
    /**
     * Keys whose number is a volume, a rate, a place in time or a kind of stream. Any
     * other number is told by its kind: it may name a track in a shop, an account or a
     * device as well as a text does.
     */
    private static final List<String> PLAIN_NUMBER_KEYS =
            List.of("type", "volume", "rate", "position", "duration");
    private static final int MAX_ENTRIES = 24;
    private static final int MAX_DEPTH = 4;
    /** Above this a body is not parsed for the log: only its size is told. */
    private static final int MAX_PARSED_BYTES = 256 * 1024;
    /** How many values the shape of a body shows, all dictionaries and lists together. */
    static final int MAX_SHAPE_VALUES = 256;
    /** The length past which the shape of a body shows no further value. */
    static final int MAX_SHAPE_CHARS = 4_096;

    private final ReceiverLog log;
    /** Size of the last {@code /feedback} body told, so that the same one is told once. */
    private int feedbackBytesTold;

    SenderJournal(ReceiverLog log) {
        this.log = log;
    }

    /** Tells a {@code SET_PARAMETER}; {@code read} is what the receiver made of its body. */
    void setParameter(HttpRequest request, String read) {
        log.info("SET_PARAMETER " + typeAndSize(request) + rtpInfo(request) + ": " + read);
    }

    /**
     * What a {@code text/parameters} body says, for the log: {@code volume} and
     * {@code progress} with their values, any other parameter by the length of its value.
     * The line tells what {@link TextParameters} read:
     * a value is "unreadable" exactly when the receiver left it alone.
     */
    static String describeTextParameters(byte[] body) {
        TextParameters parameters = TextParameters.read(body);
        if (parameters == null) return TextParameters.unread(body);
        StringBuilder text = new StringBuilder();
        for (TextParameters.Parameter parameter : parameters.kept) {
            String name = parameter.name;
            String value = parameter.value;
            if (text.length() > 0) text.append(", ");
            if (name.equals("volume")) {
                text.append("volume ").append(volume(value));
            } else if (name.equals("progress")) {
                long[] positions = TextParameters.progress(value);
                text.append("progress ").append(positions == null ? "unreadable"
                        : positions[0] + "/" + positions[1] + "/" + positions[2]);
            } else {
                text.append("other parameter (").append(value.length())
                        .append(" characters)");
            }
        }
        if (parameters.more > 0) {
            text.append(" and ").append(parameters.more).append(" more, not read");
        }
        return text.length() == 0 ? "no parameter" : text.toString();
    }

    /** Tells a command of the session: its body by its shape, never by its texts. */
    void command(HttpRequest request) {
        String name = request.method().equals("POST") ? "POST " + request.path()
                : request.method();
        byte[] body = request.body();
        if (request.path().equals("/feedback")) {
            // A sender repeats it every two seconds, with nothing in it as a rule.
            if (body.length == feedbackBytesTold) return;
            feedbackBytesTold = body.length;
        }
        StringBuilder line = new StringBuilder(name);
        if (body.length > 0) line.append(" (").append(typeAndSize(request)).append(')');
        line.append(rtpInfo(request));
        if (request.method().equals("GET_PARAMETER")) {
            line.append(TextParameters.asksForVolume(body) ? ": volume" : ": other parameter");
        } else if (body.length > 0) {
            line.append(": ").append(describeBody(request));
        }
        log.info(line.toString());
    }

    /** A body of a type the receiver does not read, for the log. */
    static String describeBody(HttpRequest request) {
        String type = request.header("Content-Type");
        byte[] body = request.body();
        if (type != null && type.startsWith(TEXT_PARAMETERS)) return describeTextParameters(body);
        if (type != null && type.startsWith(PLIST) && body.length <= MAX_PARSED_BYTES) {
            try {
                // Read as the body of any request is: bounded as a tree, see readTree.
                return shape(null, BplistCodec.readTree(body), 0);
            } catch (BplistException | RuntimeException unreadable) {
                return "a property list that cannot be read";
            }
        }
        return "not read";
    }

    private static String typeAndSize(HttpRequest request) {
        String type = request.header("Content-Type");
        String label = "without a type";
        if (type != null) {
            int separator = type.indexOf(';');
            String mediaType = (separator < 0 ? type : type.substring(0, separator)).trim();
            label = MEDIA_TYPES.contains(mediaType) ? mediaType : "other media type";
        }
        return label + ", " + request.body().length + " bytes";
    }

    /** The stream position a sender attaches to what it says, when it gives one. */
    private static String rtpInfo(HttpRequest request) {
        String info = request.header("RTP-Info");
        if (info == null) return "";
        FlushPoint point = FlushPoint.parse(info);
        if (point == null) return ", RTP-Info without a stream position";
        return ", RTP-Info " + (point.sequence < 0 ? "" : "seq=" + point.sequence + ";")
                + "rtptime=" + point.timestamp;
    }

    /**
     * The shape of a property list, with known keys, commands, modes and measurements.
     * Other text is represented by length, numbers by kind and binary values by size.
     *
     * <p>What a sender wrote decides nothing of what the line costs: a list names one
     * object as often as it likes, and a few hundred bytes of it unfold, within the depth
     * and the width shown, into hundreds of thousands of values. So no more than
     * {@link #MAX_SHAPE_VALUES} values are shown, all dictionaries and lists together, and
     * none once the line is {@link #MAX_SHAPE_CHARS} characters long: the rest is an
     * ellipsis, and is not walked through.
     */
    static String shape(String key, Object value, int depth) {
        StringBuilder text = new StringBuilder();
        shape(key, value, depth, new int[] {MAX_SHAPE_VALUES}, text);
        return text.toString();
    }

    /** {@code left} holds how many values may still be shown. */
    private static void shape(String key, Object value, int depth, int[] left,
            StringBuilder text) {
        if (value instanceof byte[]) {
            text.append('<').append(((byte[]) value).length).append(" bytes>");
        } else if (value instanceof String) {
            String said = (String) value;
            boolean plainText = ("audioMode".equals(key) && said.equals("default"))
                    || ("type".equals(key) && COMMANDS.contains(said));
            text.append(plainText ? said : "<text of " + said.length() + ">");
        } else if (value instanceof Boolean) {
            text.append(value);
        } else if (value instanceof Number) {
            text.append(key != null && PLAIN_NUMBER_KEYS.contains(key)
                    ? String.valueOf(value) : number((Number) value));
        } else if (depth >= MAX_DEPTH) {
            text.append('…');
        } else if (value instanceof Map<?, ?>) {
            text.append('{');
            int entries = 0;
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                if (entries > 0) text.append(", ");
                if (entries++ == MAX_ENTRIES || full(left, text)) {
                    text.append('…');
                    break;
                }
                left[0]--;
                String name = entry.getKey() instanceof String word && KEYS.contains(word)
                        ? word : "?";
                text.append(name).append('=');
                shape(name, entry.getValue(), depth + 1, left, text);
            }
            text.append('}');
        } else if (value instanceof List<?>) {
            text.append('[');
            int entries = 0;
            for (Object item : (List<?>) value) {
                if (entries > 0) text.append(", ");
                if (entries++ == MAX_ENTRIES || full(left, text)) {
                    text.append('…');
                    break;
                }
                left[0]--;
                shape(null, item, depth + 1, left, text);
            }
            text.append(']');
        } else {
            text.append(value == null ? "null" : "<" + value.getClass().getSimpleName() + ">");
        }
    }

    /** True when the line shows no further value: it has its count of them, or its length. */
    private static boolean full(int[] left, StringBuilder text) {
        return left[0] <= 0 || text.length() >= MAX_SHAPE_CHARS;
    }

    /** A number by its kind, and by its length when it is a whole one. */
    private static String number(Number value) {
        if (value instanceof Double || value instanceof Float) return "<real number>";
        String digits = String.valueOf(value);
        int count = digits.startsWith("-") ? digits.length() - 1 : digits.length();
        return "<integer of " + count + (count == 1 ? " digit>" : " digits>");
    }

    /**
     * A volume as the receiver read it: in the digits of the sender when they are plain
     * decimal ones, by the number they gave otherwise, and "unreadable" when the receiver
     * left the volume as it was.
     */
    private static String volume(String value) {
        Double decibels = TextParameters.volume(value);
        if (decibels == null) return "unreadable";
        if (value.matches("-?\\d{1,6}(\\.\\d{1,9})?")) return value + " dB";
        return decibels + " dB, written in another form";
    }

}
