package tv.mooncast.receiver.protocol;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the XML form of a property list, within the limits of {@link BplistCodec}. Only what
 * a property list is made of is understood: declarations and comments are skipped, never
 * followed, and any other element is refused.
 */
final class XmlPlistReader {
    private final String text;
    private int at;
    private int objects;

    XmlPlistReader(byte[] bytes) throws BplistException {
        if (bytes == null) throw malformed("Missing property list");
        if (bytes.length > BplistCodec.MAX_BYTES) throw limit("Property list exceeds byte limit");
        try {
            text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException failure) {
            throw malformed("Property list is not UTF-8");
        }
        if (text.startsWith("﻿")) at = 1;
    }

    Object read() throws BplistException {
        Tag root = nextTag();
        if (!root.name.equals("plist") || root.closing) throw malformed("No plist element");
        if (root.empty) throw malformed("Empty plist element");
        Object value = value(nextTag(), 1);
        Tag end = nextTag();
        if (!end.closing || !end.name.equals("plist")) throw malformed("Unclosed plist element");
        skipMisc();
        if (at != text.length()) throw malformed("Content after the plist element");
        return value;
    }

    private Object value(Tag tag, int depth) throws BplistException {
        if (tag.closing) throw malformed("Unexpected closing element " + tag.name);
        if (depth > BplistCodec.MAX_DEPTH) throw limit("Property list nesting exceeds limit");
        if (++objects > BplistCodec.MAX_OBJECTS) throw limit("Invalid object count");
        switch (tag.name) {
            case "dict":
                return tag.empty ? Collections.emptyMap() : dictionary(depth);
            case "array":
                return tag.empty ? Collections.emptyList() : array(depth);
            case "true":
            case "false":
                if (!tag.empty && !content(tag.name).trim().isEmpty()) {
                    throw malformed("A boolean element has no content");
                }
                return tag.name.equals("true");
            case "string":
                return tag.empty ? "" : string(content("string"));
            case "integer":
                return integer(tag.empty ? "" : content("integer"));
            case "real":
                return real(tag.empty ? "" : content("real"));
            case "date":
                return date(tag.empty ? "" : content("date"));
            case "data":
                return data(tag.empty ? "" : content("data"));
            default:
                throw new BplistException(BplistException.Reason.UNSUPPORTED_TYPE,
                        "Unsupported property list element " + tag.name);
        }
    }

    private Map<String, Object> dictionary(int depth) throws BplistException {
        Map<String, Object> dictionary = new LinkedHashMap<>();
        while (true) {
            Tag tag = nextTag();
            if (tag.closing) {
                if (!tag.name.equals("dict")) throw malformed("Unclosed dict element");
                return Collections.unmodifiableMap(dictionary);
            }
            if (!tag.name.equals("key")) throw malformed("Dictionary entry without a key");
            String key = tag.empty ? "" : string(content("key"));
            if (dictionary.containsKey(key)) throw malformed("Duplicate dictionary key");
            if (dictionary.size() >= BplistCodec.MAX_CONTAINER_ITEMS) {
                throw limit("Property list value exceeds limit");
            }
            dictionary.put(key, value(nextTag(), depth + 1));
        }
    }

    private List<Object> array(int depth) throws BplistException {
        List<Object> list = new ArrayList<>();
        while (true) {
            Tag tag = nextTag();
            if (tag.closing) {
                if (!tag.name.equals("array")) throw malformed("Unclosed array element");
                return Collections.unmodifiableList(list);
            }
            if (list.size() >= BplistCodec.MAX_CONTAINER_ITEMS) {
                throw limit("Property list value exceeds limit");
            }
            list.add(value(tag, depth + 1));
        }
    }

    private static String string(String content) throws BplistException {
        if (content.length() > BplistCodec.MAX_STRING_CODE_UNITS) {
            throw limit("Property list value exceeds limit");
        }
        return content;
    }

    private static Long integer(String content) throws BplistException {
        String digits = content.trim();
        try {
            // The platform parser takes hexadecimal as well; its own writer never uses it.
            return digits.startsWith("0x") || digits.startsWith("0X")
                    || digits.startsWith("-0x") || digits.startsWith("-0X")
                    ? Long.decode(digits) : Long.valueOf(Long.parseLong(digits));
        } catch (NumberFormatException failure) {
            throw malformed("Invalid integer");
        }
    }

    private static Double real(String content) throws BplistException {
        double real;
        try {
            real = Double.parseDouble(content.trim());
        } catch (NumberFormatException failure) {
            throw malformed("Invalid real number");
        }
        if (!Double.isFinite(real)) throw malformed("Non-finite real number");
        return real;
    }

    private static Date date(String content) throws BplistException {
        try {
            return Date.from(Instant.parse(content.trim()));
        } catch (DateTimeParseException | IllegalArgumentException | ArithmeticException failure) {
            throw malformed("Invalid date");
        }
    }

    private static byte[] data(String content) throws BplistException {
        StringBuilder packed = new StringBuilder(content.length());
        for (int i = 0; i < content.length(); i++) {
            char ch = content.charAt(i);
            if (ch != ' ' && ch != '\t' && ch != '\r' && ch != '\n') packed.append(ch);
        }
        try {
            return Base64.getDecoder().decode(packed.toString());
        } catch (IllegalArgumentException failure) {
            throw malformed("Invalid base64 data");
        }
    }

    /** The character content up to the closing tag of {@code name}, entities resolved. */
    private String content(String name) throws BplistException {
        StringBuilder content = new StringBuilder();
        while (true) {
            if (at >= text.length()) throw malformed("Unclosed element " + name);
            char ch = text.charAt(at);
            if (ch == '<') {
                if (text.startsWith("<![CDATA[", at)) {
                    int end = text.indexOf("]]>", at);
                    if (end < 0) throw malformed("Unclosed character data section");
                    content.append(text, at + 9, end);
                    at = end + 3;
                    continue;
                }
                if (text.startsWith("<!--", at)) {
                    skipComment();
                    continue;
                }
                Tag tag = nextTag();
                if (!tag.closing || !tag.name.equals(name)) {
                    throw malformed("Element inside " + name);
                }
                return content.toString();
            }
            if (ch == '&') {
                content.append(entity());
            } else if (ch == '\r') {
                // XML reads every line end, however written, as one line feed.
                content.append('\n');
                at += text.startsWith("\r\n", at) ? 2 : 1;
            } else {
                content.append(ch);
                at++;
            }
        }
    }

    private String entity() throws BplistException {
        int end = text.indexOf(';', at);
        if (end < 0 || end - at > 10) throw malformed("Unterminated entity");
        String name = text.substring(at + 1, end);
        at = end + 1;
        switch (name) {
            case "amp": return "&";
            case "lt": return "<";
            case "gt": return ">";
            case "quot": return "\"";
            case "apos": return "'";
            default:
                break;
        }
        if (name.startsWith("#")) {
            try {
                int point = name.startsWith("#x") || name.startsWith("#X")
                        ? Integer.parseInt(name.substring(2), 16)
                        : Integer.parseInt(name.substring(1));
                if (Character.isValidCodePoint(point) && point != 0
                        && !(point >= 0xd800 && point <= 0xdfff)) {
                    return new String(Character.toChars(point));
                }
            } catch (NumberFormatException failure) {
                // Reported below, as any other entity that names no character.
            }
        }
        throw malformed("Unknown entity");
    }

    /** The next element tag, after any white space, declaration or comment. */
    private Tag nextTag() throws BplistException {
        skipMisc();
        if (at >= text.length() || text.charAt(at) != '<') throw malformed("Expected an element");
        int end = text.indexOf('>', at);
        if (end < 0) throw malformed("Unterminated element tag");
        String inside = text.substring(at + 1, end);
        at = end + 1;
        Tag tag = new Tag();
        if (inside.startsWith("/")) {
            tag.closing = true;
            inside = inside.substring(1);
        } else if (inside.endsWith("/")) {
            tag.empty = true;
            inside = inside.substring(0, inside.length() - 1);
        }
        // Attributes exist on the plist element only (its version) and carry nothing needed.
        int space = 0;
        while (space < inside.length() && !Character.isWhitespace(inside.charAt(space))) space++;
        tag.name = inside.substring(0, space);
        if (tag.name.isEmpty()) throw malformed("Element without a name");
        return tag;
    }

    private void skipMisc() throws BplistException {
        while (at < text.length()) {
            char ch = text.charAt(at);
            if (ch == ' ' || ch == '\t' || ch == '\r' || ch == '\n') {
                at++;
            } else if (text.startsWith("<!--", at)) {
                skipComment();
            } else if (text.startsWith("<?", at)) {
                int end = text.indexOf("?>", at);
                if (end < 0) throw malformed("Unterminated declaration");
                at = end + 2;
            } else if (text.startsWith("<!", at)) {
                // The document type; an internal subset in brackets is skipped with it.
                int depth = 0;
                while (at < text.length()) {
                    char next = text.charAt(at++);
                    if (next == '[') depth++;
                    else if (next == ']') depth--;
                    else if (next == '>' && depth <= 0) break;
                }
            } else {
                return;
            }
        }
    }

    private void skipComment() throws BplistException {
        int end = text.indexOf("-->", at);
        if (end < 0) throw malformed("Unterminated comment");
        at = end + 3;
    }

    private static BplistException malformed(String message) {
        return new BplistException(BplistException.Reason.MALFORMED, message);
    }

    private static BplistException limit(String message) {
        return new BplistException(BplistException.Reason.LIMIT_EXCEEDED, message);
    }

    private static final class Tag {
        String name;
        boolean closing;
        boolean empty;
    }
}
