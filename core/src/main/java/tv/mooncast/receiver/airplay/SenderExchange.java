package tv.mooncast.receiver.airplay;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import tv.mooncast.receiver.protocol.BplistCodec;
import tv.mooncast.receiver.protocol.BplistException;
import tv.mooncast.receiver.protocol.XmlPlist;

/**
 * The form, on the wire, of the two messages by which a receiver asks its sender for a
 * resource: the event that asks and the action that answers. That form is written here and
 * nowhere else in the receiver, down to the bytes of the event ({@link #requestDocument})
 * and from the bytes of the action ({@link #action}): a trial with a real sender that shows
 * another one is followed by a change in this file alone.
 *
 * <p>Observed in a YouTube handoff of {@code mlhls://localhost/master.m3u8}:
 * <ul>
 * <li>the event has the type {@value #REQUEST_TYPE} and goes, as a property list in XML,
 * in a {@code POST /event} on the channel the sender turned around
 * ({@link #requestDocument});
 * <li>it is answered when the number of the video, the one the events that tell its state
 * carry, stands beside the type under {@value #VIDEO}, and the number of the request and
 * the address stand in a dictionary {@value #ASKED} ({@link #request}). With the number
 * of the video in that dictionary once more it is answered as well; the form written
 * here is the simpler of the two;
 * <li>the number and the address beside the type, which was the form supposed before, is
 * acknowledged and never answered (twice, ten seconds each);
 * <li>what is asked in a dictionary named {@value #GIVEN} beside the type and the number
 * of the video, with that number in the dictionary once more, is acknowledged and never
 * answered (once: its video ended ten seconds later with no answer to it);
 * <li>the same without the number of the video in the dictionary was acknowledged ten
 * seconds after it left, the video over already, and what waited behind it on the channel
 * left too late. Whether a sender answers that form was therefore not measured;
 * <li>the answer comes in a {@code POST /action} whose body is a binary property list of
 * the type {@value #RESPONSE_TYPE} ({@link #action}); the one that was timed came 18 ms
 * after the sender acknowledged the request, 22 ms after the request was made;
 * <li>its fields stand in a dictionary {@value #GIVEN}, not beside the type ({@link #read}):
 * {@value #DATA}, data, the resource whole (11163 bytes in a request of 11413);
 * {@value #ADDRESS}, text, the address that was asked; {@value #STATUS}, a whole number;
 * {@value #NUMBER}, a whole number, the one the request carried. It has no field of
 * headers;
 * <li>the status is 0 beside a resource that is given ({@link #status});
 * <li>each playlist the master names that was asked for is given in that same form, in
 * 10 to 30 ms;
 * <li>a piece of the video is not given: its answer, which came within 3 ms, holds
 * {@value #ADDRESS}, {@value #NUMBER}, {@value #STATUS} with the value 302 and
 * {@value #HEADERS}, a dictionary with the one name {@code Location} whose value is a text,
 * an https address of 1198 to 1256 characters where the piece is; it has no
 * {@value #DATA} at all. What a host does of such an answer is its own business: here
 * it is a resource that is not there, with its status and its headers.
 * </ul>
 *
 * <p><b>Decided</b>, no sender having shown it: an answer that carries those fields
 * beside its type, which is where they were supposed to be before the trial, is not read.
 * It is accepted, left aside, and the resource is still waited for; the log shows where
 * its fields are ({@link #shape}). No real sender wrote one, so a second place to read
 * would be a form that nothing but a test ever sends; and with two places an answer that
 * fills both needs a rule for which one counts, which no measure could give. A sender that
 * does write its fields elsewhere is seen at the first trial, by that line of the log, and
 * its form is then written here.
 *
 * <p><b>Still supposed</b>, the measure having shown nothing of it:
 * <ul>
 * <li>a body of the action in XML is read as well as a binary one: the other actions of a
 * sender are read in both forms, and so is this one;
 * <li>headers other than the {@code Location} that was measured, should an answer carry
 * any under {@value #HEADERS}, are names and values of that same dictionary, a value
 * being a text or a number; a resource written as text is taken as data is;
 * <li>a status that is one of HTTP, from 100 to 599, is the status of the resource: 302
 * is the only one that was seen. What a sender says of a resource it refuses was not
 * seen: any other status, the 0 of the measure or none, says nothing, and the answer is
 * judged by what it carries. A resource that came is there; an answer with nothing is
 * not ({@link #status}).
 * </ul>
 *
 * <p>Measured the same day, in two trials: first one request, the master playlist, twice;
 * then, in the evening, the master of a video, those of its playlists that a player
 * asked for and pieces of them.
 */
final class SenderExchange {
    static final String REQUEST_TYPE = "unhandledURLRequest";
    static final String RESPONSE_TYPE = "unhandledURLResponse";
    /** Beside the type of a request: the number of the video it is for. */
    static final String VIDEO = "sessionID";
    /** Beside the type of a request: the dictionary of what is asked. */
    static final String ASKED = "request";
    /** Beside the type of an answer: the dictionary of what is given. */
    static final String GIVEN = "params";
    static final String NUMBER = "FCUP_Response_RequestID";
    static final String ADDRESS = "FCUP_Response_URL";
    static final String HEADERS = "FCUP_Response_Headers";
    static final String DATA = "FCUP_Response_Data";
    static final String STATUS = "FCUP_Response_StatusCode";
    private static final String[] NAMES = {NUMBER, ADDRESS, HEADERS, DATA, STATUS};
    private static final Set<String> JOURNAL_FIELDS = Set.of("type", VIDEO, GIVEN, NUMBER,
            ADDRESS, HEADERS, DATA, STATUS, "Content-Type", "Location", "Set-Cookie");
    /** How much of an answer its shape shows, by dictionary and by list. */
    private static final int SHOWN_DEPTH = 5;
    private static final int SHOWN_FIELDS = 40;
    private static final int SHOWN_ITEMS = 8;
    /**
     * How long the shape of an answer grows before it shows no further field or item: a
     * log line stays a line. The bounds above do not see to it by themselves, each being
     * one of a single dictionary or list: forty fields of forty fields are 1600 already,
     * and a binary property list names one dictionary as often as it likes.
     */
    private static final int SHOWN_CHARACTERS = 3_000;

    private SenderExchange() {}

    /**
     * The body of the event that asks for what is at {@code address}, as request
     * {@code number}, for the video its events call {@code video}: what goes on the channel.
     */
    static byte[] requestDocument(long video, long number, String address)
            throws BplistException {
        return XmlPlist.write(request(video, number, address));
    }

    /**
     * The event that asks for what is at {@code address}, as request {@code number}. The
     * number of the video stands beside the type, under the name the events that tell the
     * state of that video give it; what is asked stands in a dictionary of its own.
     */
    private static Map<String, Object> request(long video, long number, String address) {
        Map<String, Object> asked = new LinkedHashMap<>();
        asked.put(NUMBER, number);
        asked.put(ADDRESS, address);
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("type", REQUEST_TYPE);
        event.put(VIDEO, video);
        event.put(ASKED, asked);
        return event;
    }

    /** What an action that answers a request says, as far as it could be read. */
    static final class Answer {
        /**
         * True when it carries, in the dictionary of what is given, one at least of the
         * names of an answer.
         */
        final boolean named;
        /** The number of the request it answers; null when it names none. */
        final Long number;
        /** The address it repeats, or null. */
        final String address;
        /** The status as the sender wrote it; null when it wrote none. */
        final Object saidStatus;
        /** The status of the resource: see {@link SenderExchange#status}. */
        final int status;
        final Map<String, String> headers;
        /** The resource; empty when none came. */
        final byte[] data;

        private Answer(Map<?, ?> fields) {
            boolean named = false;
            for (String name : NAMES) named |= fields.containsKey(name);
            this.named = named;
            Object number = fields.get(NUMBER);
            this.number = number instanceof Number ? ((Number) number).longValue() : null;
            Object address = fields.get(ADDRESS);
            this.address = address instanceof String ? (String) address : null;
            Object data = fields.get(DATA);
            this.data = data instanceof byte[] ? (byte[]) data : data instanceof String
                    ? ((String) data).getBytes(StandardCharsets.UTF_8) : new byte[0];
            this.saidStatus = fields.get(STATUS);
            this.status = SenderExchange.status(saidStatus, this.data);
            this.headers = new LinkedHashMap<>();
            if (fields.get(HEADERS) instanceof Map<?, ?>) {
                for (Map.Entry<?, ?> header : ((Map<?, ?>) fields.get(HEADERS)).entrySet()) {
                    Object value = header.getValue();
                    if (value instanceof String || value instanceof Number) {
                        headers.put(String.valueOf(header.getKey()), String.valueOf(value));
                    }
                }
            }
        }
    }

    /**
     * The action that {@code body}, the body of a {@code POST /action}, carries; null when
     * it is no property list. An answer may be as large as a request may be; a list that
     * cannot be read is the caller's to refuse.
     */
    static Map<String, Object> action(byte[] body) throws BplistException {
        if (startsAsBinaryList(body)) {
            return BplistCodec.readTreeDictionary(body, SenderRequests.MAX_ANSWER_BYTES);
        }
        return XmlPlist.looksLikeXml(body) ? XmlPlist.readDictionary(body) : null;
    }

    private static boolean startsAsBinaryList(byte[] body) {
        byte[] start = "bplist".getBytes(StandardCharsets.US_ASCII);
        if (body.length < start.length) return false;
        for (int i = 0; i < start.length; i++) {
            if (body[i] != start[i]) return false;
        }
        return true;
    }

    /**
     * Reads {@code action}, what a {@code POST /action} carries; null when it is not the
     * answer to a request for a resource. Its fields are those of its dictionary
     * {@value #GIVEN}: nothing else the action holds is looked into, beside its type or
     * deeper, and an answer without that dictionary names nothing.
     */
    static Answer read(Map<String, Object> action) {
        if (!RESPONSE_TYPE.equals(action.get("type"))) return null;
        Object given = action.get(GIVEN);
        return new Answer(given instanceof Map<?, ?> ? (Map<?, ?>) given : Map.of());
    }

    /**
     * The status of a resource whose answer says {@code said}, as the status of an HTTP
     * answer; 0 when the answer says none and carries nothing. The 0 a real sender writes
     * beside a resource it gives is none of HTTP: the resource is there, which is 200.
     */
    static int status(Object said, byte[] data) {
        if (said instanceof Number) {
            long code = ((Number) said).longValue();
            if (code >= 100 && code <= 599) return (int) code;
        }
        return data.length > 0 ? 200 : 0;
    }

    /**
     * What a property list is made of, for the log: known field names and the types of its
     * fields, with the size of a text or of data. Nothing of what a field holds is shown:
     * an address carries a token in its query, and a header may carry one whole. However
     * much the list says, the line is a little longer than {@value #SHOWN_CHARACTERS}
     * characters at the most: past that length what is left is counted, not shown.
     */
    static String shape(Object value) {
        StringBuilder text = new StringBuilder();
        shape(value, 0, text);
        return text.toString();
    }

    private static void shape(Object value, int depth, StringBuilder text) {
        if (value instanceof Map<?, ?>) {
            Map<?, ?> dictionary = (Map<?, ?>) value;
            if (depth == SHOWN_DEPTH || full(text)) {
                text.append("dictionary of ").append(dictionary.size()).append(" fields");
                return;
            }
            text.append('{');
            int shown = 0;
            for (Map.Entry<?, ?> entry : dictionary.entrySet()) {
                if (shown == SHOWN_FIELDS || full(text)) break;
                if (shown++ > 0) text.append(", ");
                text.append(name(entry.getKey())).append(": ");
                shape(entry.getValue(), depth + 1, text);
            }
            leftOut(dictionary.size() - shown, shown, text);
            text.append('}');
        } else if (value instanceof List<?>) {
            List<?> list = (List<?>) value;
            if (depth == SHOWN_DEPTH || full(text)) {
                text.append("list of ").append(list.size());
                return;
            }
            text.append('[');
            int shown = 0;
            for (Object item : list) {
                if (shown == SHOWN_ITEMS || full(text)) break;
                if (shown++ > 0) text.append(", ");
                shape(item, depth + 1, text);
            }
            leftOut(list.size() - shown, shown, text);
            text.append(']');
        } else {
            text.append(plain(value));
        }
    }

    /** True when the line has no room for one more field or item. */
    private static boolean full(StringBuilder text) {
        return text.length() >= SHOWN_CHARACTERS;
    }

    private static void leftOut(int count, int shown, StringBuilder text) {
        if (count > 0) text.append(shown > 0 ? ", and " : "and ").append(count).append(" more");
    }

    /** What a value that holds no other is, without anything of it but its size. */
    private static String plain(Object value) {
        if (value instanceof byte[]) return "data of " + ((byte[]) value).length + " bytes";
        if (value instanceof String) {
            return "text of " + ((String) value).length() + " characters";
        }
        if (value instanceof Boolean) return "boolean";
        if (value instanceof Double || value instanceof Float) return "real number";
        if (value instanceof Number) return "whole number";
        if (value instanceof java.util.Date) return "date";
        return value == null ? "nothing" : "a " + value.getClass().getSimpleName();
    }

    /** An unrecognized field name can contain arbitrary sender data. */
    private static String name(Object key) {
        return key instanceof String && JOURNAL_FIELDS.contains(key) ? (String) key : "?";
    }
}
