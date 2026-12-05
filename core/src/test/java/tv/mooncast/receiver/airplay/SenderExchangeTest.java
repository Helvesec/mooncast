package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.protocol.BplistCodec;
import tv.mooncast.receiver.protocol.XmlPlist;

/** The form of the two messages of a resource, and what the log shows of an answer. */
public final class SenderExchangeTest {
    @Rule public final Timeout limit = Timeout.seconds(60);

    /**
     * A binary property list of a few hundred bytes that says much more than it weighs:
     * an answer whose every dictionary has forty fields which are all one and the same
     * dictionary, {@code levels} deep. Each object is written once and named forty times.
     */
    private static byte[] answerOfSharedDictionaries(int levels) {
        int fields = 40;
        List<byte[]> objects = new ArrayList<>();
        // Objects 0 to levels - 1 are the dictionaries, the answer first; then the names
        // of their fields, then what the answer and the last dictionary hold.
        int firstName = levels;
        int typeName = firstName + fields;
        int typeValue = typeName + 1;
        int leaf = typeValue + 1;
        for (int level = 0; level < levels; level++) {
            ByteArrayOutputStream dictionary = new ByteArrayOutputStream();
            int count = level == 0 ? fields + 1 : fields;
            dictionary.write(0xdf);
            dictionary.write(0x10);
            dictionary.write(count);
            if (level == 0) dictionary.write(typeName);
            for (int field = 0; field < fields; field++) dictionary.write(firstName + field);
            if (level == 0) dictionary.write(typeValue);
            for (int field = 0; field < fields; field++) {
                dictionary.write(level == levels - 1 ? leaf : level + 1);
            }
            objects.add(dictionary.toByteArray());
        }
        for (int field = 0; field < fields; field++) objects.add(text("f" + field));
        objects.add(text("type"));
        objects.add(text("unhandledURLResponse"));
        objects.add(text("x"));

        ByteArrayOutputStream list = new ByteArrayOutputStream();
        list.writeBytes("bplist00".getBytes(StandardCharsets.US_ASCII));
        int[] offsets = new int[objects.size()];
        for (int i = 0; i < offsets.length; i++) {
            offsets[i] = list.size();
            list.writeBytes(objects.get(i));
        }
        int table = list.size();
        for (int offset : offsets) {
            list.write(offset >> 8);
            list.write(offset);
        }
        list.writeBytes(new byte[6]);
        list.write(2);
        list.write(1);
        list.writeBytes(new byte[] {0, 0, 0, 0, 0, 0, 0, (byte) objects.size()});
        list.writeBytes(new byte[8]);
        list.writeBytes(new byte[] {0, 0, 0, 0, 0, 0, (byte) (table >> 8), (byte) table});
        return list.toByteArray();
    }

    private static byte[] text(String ascii) {
        byte[] characters = ascii.getBytes(StandardCharsets.US_ASCII);
        ByteArrayOutputStream object = new ByteArrayOutputStream();
        if (characters.length < 15) {
            object.write(0x50 | characters.length);
        } else {
            object.write(0x5f);
            object.write(0x10);
            object.write(characters.length);
        }
        object.writeBytes(characters);
        return object.toByteArray();
    }

    private static int count(String text, String part) {
        int found = 0;
        for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + 1)) found++;
        return found;
    }

    @Test public void theLineThatShowsAnAnswerIsShortHoweverMuchTheAnswerSays()
            throws Exception {
        // Any device of the network may write such an answer: no session nor number is
        // looked at before the line is written. Measured before the bound: 47 872 072
        // characters for four levels, and no memory left for six.
        for (int levels : new int[] {4, 6, 24}) {
            byte[] body = answerOfSharedDictionaries(levels);
            assertTrue(body.length + " bytes", body.length < 4_096);
            List<String> log = new ArrayList<>();
            SenderRequests requests = new SenderRequests(new ReceiverLog() {
                @Override public void info(String message) { log.add(message); }
                @Override public void warn(String message, Throwable cause) {}
            });
            assertTrue(requests.answered(BplistCodec.readDictionary(body), "any"));
            String line = log.get(0);
            assertTrue(line, line.startsWith("Resource answer, its names and types: {type: "
                    + "text of 20 characters, ?: {?: {?: "));
            assertTrue(levels + " levels: a line of " + line.length() + " characters",
                    line.length() <= 4_000);
            assertEquals(2, log.size());
        }
    }

    @Test public void anAnswerIsReadAtOnceHoweverManyDictionariesItHolds() {
        // Measured when the fields were looked for in the dictionaries of the answer,
        // three levels deep: with 400 fields by dictionary, all the same one, the search
        // took all of 512 MB before any line was written. A few thousand bytes say that.
        Map<String, Object> inner = new LinkedHashMap<>();
        inner.put("FCUP_Response_RequestID", 7L);
        for (int level = 0; level < 3; level++) {
            Map<String, Object> outer = new LinkedHashMap<>();
            for (int field = 0; field < 1_000; field++) outer.put("f" + field, inner);
            inner = outer;
        }
        inner.put("type", "unhandledURLResponse");
        SenderExchange.Answer answer = SenderExchange.read(inner);
        assertFalse(answer.named);
        assertNull(answer.number);
        // Nor are they looked for under the dictionary an answer has its fields in.
        Map<String, Object> under = new LinkedHashMap<>();
        under.put("type", "unhandledURLResponse");
        under.put("params", inner);
        answer = SenderExchange.read(under);
        assertFalse(answer.named);
        assertNull(answer.number);

        assertNull(SenderExchange.read(Map.of("type", "playlistRemove",
                "params", Map.of("FCUP_Response_RequestID", 7L))));
        Map<String, Object> given = new LinkedHashMap<>(inner);
        given.remove("type");
        given.put("FCUP_Response_StatusCode", 204L);
        under.put("params", given);
        answer = SenderExchange.read(under);
        assertTrue(answer.named);
        assertEquals(204, answer.status);
    }

    /** An answer whose dictionary of what is given holds {@code namesAndValues}. */
    private static Map<String, Object> answer(Object... namesAndValues) {
        Map<String, Object> given = new LinkedHashMap<>();
        for (int i = 0; i < namesAndValues.length; i += 2) {
            given.put((String) namesAndValues[i], namesAndValues[i + 1]);
        }
        Map<String, Object> action = new LinkedHashMap<>();
        action.put("type", "unhandledURLResponse");
        action.put("params", given);
        return action;
    }

    @Test public void anAnswerOfTheFormARealSenderWritesIsRead() throws Exception {
        // The sender returns a binary property list with the resource, the requested address,
        // a status of 0 and the
        // number of the request, in a dictionary "params"; no headers.
        byte[] playlist = new byte[11_163];
        java.util.Arrays.fill(playlist, (byte) '#');
        Map<String, Object> measured = answer("FCUP_Response_Data", playlist,
                "FCUP_Response_URL", "mlhls://localhost/master.m3u8",
                "FCUP_Response_StatusCode", 0L, "FCUP_Response_RequestID", 3L);
        Map<String, Object> action = SenderExchange.action(BplistCodec.write(measured));
        SenderExchange.Answer answer = SenderExchange.read(action);
        assertTrue(answer.named);
        assertEquals(Long.valueOf(3), answer.number);
        assertEquals("mlhls://localhost/master.m3u8", answer.address);
        assertEquals(0L, answer.saidStatus);
        assertEquals("a resource that came is there", 200, answer.status);
        assertArrayEquals(playlist, answer.data);
        assertEquals(Map.of(), answer.headers);
        // What the log showed of it during the trial, to the letter.
        assertEquals("{type: text of 20 characters, params: {FCUP_Response_Data: data of "
                + "11163 bytes, FCUP_Response_URL: text of 29 characters, "
                + "FCUP_Response_StatusCode: whole number, FCUP_Response_RequestID: whole "
                + "number}}", SenderExchange.shape(action));
    }

    @Test public void anAnswerWithItsFieldsBesideItsTypeIsNotRead() {
        // The form supposed before the trial. No real sender wrote it: it names nothing.
        Map<String, Object> beside = new LinkedHashMap<>();
        beside.put("type", "unhandledURLResponse");
        beside.put("FCUP_Response_RequestID", 3L);
        beside.put("FCUP_Response_URL", "mlhls://localhost/master.m3u8");
        beside.put("FCUP_Response_StatusCode", 200L);
        beside.put("FCUP_Response_Data", new byte[] {1});
        SenderExchange.Answer answer = SenderExchange.read(beside);
        assertFalse(answer.named);
        assertNull(answer.number);
        assertNull(answer.address);
        assertEquals(0, answer.data.length);
        assertEquals(0, answer.status);

        // With both, what is given counts and what stands beside the type does not.
        beside.put("params", Map.of("FCUP_Response_RequestID", 4L));
        answer = SenderExchange.read(beside);
        assertTrue(answer.named);
        assertEquals(Long.valueOf(4), answer.number);
        assertNull(answer.address);
        assertEquals(0, answer.data.length);

        // A "params" that is no dictionary holds nothing.
        for (Object none : new Object[] {"FCUP_Response_RequestID", List.of(3L), 3L}) {
            beside.put("params", none);
            assertFalse(SenderExchange.read(beside).named);
        }
    }

    @Test public void theRequestIsTheOneARealSenderAnsweredDownToItsBytes() throws Exception {
        // The sender answers this form. The number and the address beside the type, which was the
        // form before, is acknowledged and never answered; so is a dictionary "params"
        // that holds them with the number of the video.
        byte[] event = SenderExchange.requestDocument(2, 3, "mlhls://localhost/master.m3u8");
        assertEquals("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<!DOCTYPE plist PUBLIC \"-//Apple//DTD PLIST 1.0//EN\" "
                + "\"http://www.apple.com/DTDs/PropertyList-1.0.dtd\">\n"
                + "<plist version=\"1.0\">\n"
                + "<dict>\n"
                + "\t<key>type</key>\n"
                + "\t<string>unhandledURLRequest</string>\n"
                + "\t<key>sessionID</key>\n"
                + "\t<integer>2</integer>\n"
                + "\t<key>request</key>\n"
                + "\t<dict>\n"
                + "\t\t<key>FCUP_Response_RequestID</key>\n"
                + "\t\t<integer>3</integer>\n"
                + "\t\t<key>FCUP_Response_URL</key>\n"
                + "\t\t<string>mlhls://localhost/master.m3u8</string>\n"
                + "\t</dict>\n"
                + "</dict>\n"
                + "</plist>\n", new String(event, StandardCharsets.UTF_8));

        // Read again: three fields beside each other, two in what is asked, and no other.
        String address = "mlhls://localhost/a1/master.m3u8?token=t&x=<1>";
        Map<String, Object> read = XmlPlist.readDictionary(
                SenderExchange.requestDocument(41, 7, address));
        Map<String, Object> asked = new LinkedHashMap<>();
        asked.put("FCUP_Response_RequestID", 7L);
        asked.put("FCUP_Response_URL", address);
        Map<String, Object> whole = new LinkedHashMap<>();
        whole.put("type", "unhandledURLRequest");
        whole.put("sessionID", 41L);
        whole.put("request", asked);
        assertEquals(whole, read);
        assertEquals(List.of("type", "sessionID", "request"), new ArrayList<>(read.keySet()));
    }

    @Test public void theActionIsReadHereFromItsBytesInEitherForm() throws Exception {
        // The action: a property list in either form, as large as a resource may be.
        Map<String, Object> given = answer("FCUP_Response_RequestID", 7L,
                "FCUP_Response_Data", new byte[] {1, 2, 3});
        for (byte[] body : new byte[][] {BplistCodec.write(given), XmlPlist.write(given)}) {
            SenderExchange.Answer answer = SenderExchange.read(SenderExchange.action(body));
            assertEquals(Long.valueOf(7), answer.number);
            assertArrayEquals(new byte[] {1, 2, 3}, answer.data);
        }
        given = answer("FCUP_Response_RequestID", 7L, "FCUP_Response_Data", new byte[3 << 20]);
        assertEquals(3 << 20, SenderExchange.read(SenderExchange.action(
                BplistCodec.write(given, 8 << 20))).data.length);
        assertNull(SenderExchange.action("neither".getBytes(StandardCharsets.UTF_8)));
        assertNull(SenderExchange.action(new byte[0]));
    }

    @Test public void aStatusIsOneOfHttpFromOneHundredToFiveHundredNinetyNine() {
        byte[] nothing = new byte[0];
        byte[] something = {1};
        for (long http : new long[] {100, 101, 199, 200, 204, 404, 599}) {
            assertEquals((int) http, SenderExchange.status(http, something));
            assertEquals((int) http, SenderExchange.status(http, nothing));
        }
        // Any other says nothing, and the answer is judged by what it carries.
        for (long other : new long[] {99, 600, 999, 1_000, 0, -1, -200, (1L << 32) + 200,
                Long.MAX_VALUE, Long.MIN_VALUE}) {
            assertEquals("" + other, 200, SenderExchange.status(other, something));
            assertEquals("" + other, 0, SenderExchange.status(other, nothing));
        }
        // And so does a status that is no number, or none.
        assertEquals(200, SenderExchange.status("404", something));
        assertEquals(0, SenderExchange.status("404", nothing));
        assertEquals(200, SenderExchange.status(null, something));
        assertEquals(0, SenderExchange.status(null, nothing));
    }

    @Test public void theHeadersOfAnAnswerAreItsTextsAndItsNumbers() {
        Map<String, Object> said = new LinkedHashMap<>();
        said.put("Content-Type", "application/x-mpegURL");
        said.put("Content-Length", 8L);
        said.put("Age", 1.5);
        said.put("X-Data", new byte[] {1});
        said.put("X-Flag", true);
        said.put("X-List", List.of("a"));
        said.put("X-Fields", Map.of("a", "b"));
        // No real sender was seen to give headers: this is what is done of them if one does.
        Map<String, String> read = new LinkedHashMap<>();
        read.put("Content-Type", "application/x-mpegURL");
        read.put("Content-Length", "8");
        read.put("Age", "1.5");
        assertEquals(read, SenderExchange.read(answer("FCUP_Response_Headers", said)).headers);

        // Headers that are no dictionary are none.
        for (Object none : new Object[] {"Content-Length: 8", List.of("a", "b"), 8L}) {
            assertEquals(Map.of(),
                    SenderExchange.read(answer("FCUP_Response_Headers", none)).headers);
        }
    }

    @Test public void theNumberOfAnAnswerIsANumberAndItsAddressAText() {
        SenderExchange.Answer answer = SenderExchange.read(answer(
                "FCUP_Response_RequestID", "7", "FCUP_Response_URL", 7L));
        assertTrue(answer.named);
        assertNull(answer.number);
        assertNull(answer.address);
        assertEquals(0, answer.data.length);
        answer = SenderExchange.read(answer("FCUP_Response_RequestID", 7,
                "FCUP_Response_URL", "mlhls://localhost/a"));
        assertEquals(Long.valueOf(7), answer.number);
        assertEquals("mlhls://localhost/a", answer.address);
    }

    private static Map<String, Object> fields(int count) {
        Map<String, Object> dictionary = new LinkedHashMap<>();
        for (int field = 0; field < count; field++) dictionary.put("f" + field, true);
        return dictionary;
    }

    @Test public void aDictionaryShowsFortyFieldsAListEightItemsAndTheWholeFiveLevels() {
        String forty = SenderExchange.shape(fields(40));
        assertEquals(forty, 40, count(forty, ": boolean"));
        assertFalse(forty, forty.contains("more"));
        String more = SenderExchange.shape(fields(42));
        assertEquals(more, 40, count(more, ": boolean"));
        assertTrue(more, more.endsWith("?: boolean, and 2 more}"));

        assertEquals("[whole number, whole number, whole number, whole number, whole number, "
                + "whole number, whole number, whole number]",
                SenderExchange.shape(List.of(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L)));
        assertEquals("[whole number, whole number, whole number, whole number, whole number, "
                + "whole number, whole number, whole number, and 3 more]",
                SenderExchange.shape(List.of(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L, 10L, 11L)));

        // Five levels are shown; what is under them is counted.
        Object deep = fields(3);
        Object deepList = List.of(1L, 2L);
        for (int level = 0; level < 5; level++) {
            deep = Map.of("d", deep);
            deepList = List.of(deepList);
        }
        assertEquals("{?: {?: {?: {?: {?: dictionary of 3 fields}}}}}",
                SenderExchange.shape(deep));
        assertEquals("[[[[[list of 2]]]]]", SenderExchange.shape(deepList));
        assertEquals("{?: {?: {?: {?: {?: boolean, ?: boolean, ?: boolean}}}}}",
                SenderExchange.shape(((Map<?, ?>) deep).get("d")));

        // Unknown names are replaced regardless of length.
        assertEquals("{?: boolean}",
                SenderExchange.shape(Map.of("n".repeat(64), true)));
        assertEquals("{?: boolean}",
                SenderExchange.shape(Map.of("n".repeat(65), true)));
    }

    /** How many fields the outermost dictionary of {@code shape} says it left out. */
    private static int leftOut(String shape) {
        java.util.regex.Matcher end = java.util.regex.Pattern.compile(", and (\\d+) more}$")
                .matcher(shape);
        assertTrue(shape, end.find());
        return Integer.parseInt(end.group(1));
    }

    @Test public void anAnswerIsShownAsFarAsTheLineHasRoomAndTheRestIsCounted() {
        // Forty fields, each a list of eight texts: more than a line has room for. What
        // is left out is counted where it is, and the line closes what it opened.
        Map<String, Object> wide = new LinkedHashMap<>();
        for (int field = 0; field < 40; field++) {
            wide.put("f" + field, List.of("a", "b", "c", "d", "e", "f", "g", "h"));
        }
        String shape = SenderExchange.shape(wide);
        assertTrue(shape, shape.startsWith("{?: [text of 1 characters, text of 1 characters, "));
        assertTrue(shape.length() + " characters", shape.length() <= 3_300);
        assertTrue(shape.length() + " characters", shape.length() >= 2_900);
        assertEquals(shape, count(shape, "["), count(shape, "]"));
        assertEquals(shape, 1, count(shape, "}"));
        assertEquals(shape, 40, count(shape, ": [") + leftOut(shape));

        // Long names still count towards the field limit.
        Map<String, Object> longNames = new LinkedHashMap<>();
        for (int field = 0; field < 200; field++) {
            longNames.put("n".repeat(61) + (100 + field), 1L);
        }
        shape = SenderExchange.shape(longNames);
        assertTrue(shape.length() + " characters", shape.length() <= 3_300);
        assertEquals(shape, 200, count(shape, ": whole number") + leftOut(shape));

        // A short answer is shown whole, as before, wherever its fields are.
        Map<String, Object> answer = answer("FCUP_Response_RequestID", 1L,
                "FCUP_Response_Headers", Map.of("Content-Type", "text/plain"),
                "FCUP_Response_Data", new byte[9]);
        assertEquals("{type: text of 20 characters, params: {FCUP_Response_RequestID: whole "
                + "number, FCUP_Response_Headers: {Content-Type: text of 10 characters}, "
                + "FCUP_Response_Data: data of 9 bytes}}", SenderExchange.shape(answer));
        Map<String, Object> beside = new LinkedHashMap<>();
        beside.put("type", "unhandledURLResponse");
        beside.put("FCUP_Response_RequestID", 1L);
        beside.put("FCUP_Response_Data", new byte[9]);
        assertEquals("{type: text of 20 characters, FCUP_Response_RequestID: whole number, "
                + "FCUP_Response_Data: data of 9 bytes}", SenderExchange.shape(beside));
    }
}
