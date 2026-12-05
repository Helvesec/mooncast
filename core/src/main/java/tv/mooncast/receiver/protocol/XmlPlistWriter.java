package tv.mooncast.receiver.protocol;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Date;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** Writes the XML form of a property list, within the limits of {@link BplistCodec}. */
final class XmlPlistWriter {
    private static final String HEAD = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
            + "<!DOCTYPE plist PUBLIC \"-//Apple//DTD PLIST 1.0//EN\" "
            + "\"http://www.apple.com/DTDs/PropertyList-1.0.dtd\">\n"
            + "<plist version=\"1.0\">\n";

    private final StringBuilder out = new StringBuilder(512);
    private final IdentityHashMap<Object, Boolean> active = new IdentityHashMap<>();
    private int objects;

    byte[] write(Object root) throws BplistException {
        out.append(HEAD);
        value(root, 0);
        out.append("</plist>\n");
        byte[] encoded = out.toString().getBytes(StandardCharsets.UTF_8);
        if (encoded.length > BplistCodec.MAX_BYTES) {
            throw limit("Encoded property list exceeds byte limit");
        }
        return encoded;
    }

    private void value(Object value, int indent) throws BplistException {
        if (indent >= BplistCodec.MAX_DEPTH) throw limit("Property list nesting exceeds limit");
        if (++objects > BplistCodec.MAX_OBJECTS) {
            throw limit("Property list object count exceeds limit");
        }
        if (out.length() > BplistCodec.MAX_BYTES) {
            throw limit("Encoded property list exceeds byte limit");
        }
        indent(indent);
        if (value instanceof Boolean) {
            out.append((Boolean) value ? "<true/>" : "<false/>");
        } else if (value instanceof String) {
            out.append("<string>");
            text((String) value);
            out.append("</string>");
        } else if (value instanceof Byte || value instanceof Short || value instanceof Integer
                || value instanceof Long) {
            out.append("<integer>").append(((Number) value).longValue()).append("</integer>");
        } else if (value instanceof Float || value instanceof Double) {
            double real = ((Number) value).doubleValue();
            if (!Double.isFinite(real)) throw unsupported("Non-finite real number");
            // Plain digits: the exponent form of Double.toString is not what senders expect.
            out.append("<real>").append(BigDecimal.valueOf(real).toPlainString())
                    .append("</real>");
        } else if (value instanceof Date) {
            Instant instant = ((Date) value).toInstant().truncatedTo(ChronoUnit.SECONDS);
            out.append("<date>").append(instant).append("</date>");
        } else if (value instanceof byte[]) {
            byte[] data = (byte[]) value;
            if (data.length > BplistCodec.MAX_BYTES) throw limit("Data value exceeds byte limit");
            out.append("<data>").append(Base64.getEncoder().encodeToString(data))
                    .append("</data>");
        } else if (value instanceof PlistUid) {
            out.append("<dict>\n");
            indent(indent + 1);
            out.append("<key>CF$UID</key>\n");
            indent(indent + 1);
            out.append("<integer>").append(((PlistUid) value).value()).append("</integer>\n");
            indent(indent);
            out.append("</dict>");
        } else if (value instanceof List<?>) {
            List<?> list = (List<?>) value;
            if (list.size() > BplistCodec.MAX_CONTAINER_ITEMS) {
                throw limit("Array has too many items");
            }
            if (list.isEmpty()) {
                out.append("<array/>\n");
                return;
            }
            enter(value);
            out.append("<array>\n");
            for (Object item : list) value(item, indent + 1);
            indent(indent);
            out.append("</array>");
            active.remove(value);
        } else if (value instanceof Map<?, ?>) {
            Map<?, ?> map = (Map<?, ?>) value;
            if (map.size() > BplistCodec.MAX_CONTAINER_ITEMS) {
                throw limit("Dictionary has too many items");
            }
            if (map.isEmpty()) {
                out.append("<dict/>\n");
                return;
            }
            enter(value);
            out.append("<dict>\n");
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (!(entry.getKey() instanceof String)) {
                    throw unsupported("Dictionary key is not a string");
                }
                indent(indent + 1);
                out.append("<key>");
                text((String) entry.getKey());
                out.append("</key>\n");
                value(entry.getValue(), indent + 1);
            }
            indent(indent);
            out.append("</dict>");
            active.remove(value);
        } else {
            throw unsupported("Unsupported property list value type");
        }
        out.append('\n');
    }

    private void enter(Object value) throws BplistException {
        if (active.put(value, Boolean.TRUE) != null) {
            throw new BplistException(BplistException.Reason.MALFORMED,
                    "Cyclic property list input");
        }
    }

    private void indent(int count) {
        for (int i = 0; i < count; i++) out.append('\t');
    }

    private void text(String value) throws BplistException {
        if (value.length() > BplistCodec.MAX_STRING_CODE_UNITS) {
            throw limit("String exceeds code unit limit");
        }
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch == '&') {
                out.append("&amp;");
            } else if (ch == '<') {
                out.append("&lt;");
            } else if (ch == '>') {
                out.append("&gt;");
            } else if (ch == '\r') {
                // A parser turns a bare carriage return into a line feed; a reference survives.
                out.append("&#13;");
            } else if (ch < 0x20 && ch != '\t' && ch != '\n') {
                throw unsupported("String contains a character XML cannot carry");
            } else if (Character.isHighSurrogate(ch)) {
                if (i + 1 >= value.length() || !Character.isLowSurrogate(value.charAt(i + 1))) {
                    throw unsupported("String contains unpaired surrogate");
                }
                out.append(ch).append(value.charAt(++i));
            } else if (Character.isLowSurrogate(ch) || ch == 0xfffe || ch == 0xffff) {
                throw unsupported("String contains a character XML cannot carry");
            } else {
                out.append(ch);
            }
        }
    }

    private static BplistException limit(String message) {
        return new BplistException(BplistException.Reason.LIMIT_EXCEEDED, message);
    }

    private static BplistException unsupported(String message) {
        return new BplistException(BplistException.Reason.UNSUPPORTED_TYPE, message);
    }
}
