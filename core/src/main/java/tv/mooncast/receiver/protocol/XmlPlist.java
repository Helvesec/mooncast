package tv.mooncast.receiver.protocol;

import java.util.Map;

/**
 * The XML form of a property list, which the media requests of AirPlay use next to the binary
 * form: a receiver answers some of them in XML and pushes its events in XML.
 *
 * <p>The values, the limits and the exception are those of {@link BplistCodec}, so that a
 * request handler reads either form into the same shape. Two things differ, as the format
 * itself has them differ: a date holds whole seconds, and a {@link PlistUid} is written as
 * the dictionary {@code CF$UID} and read back as that dictionary.
 *
 * <p>No XML library is involved. A property list needs a dozen elements and five entities,
 * and a general parser would follow the document type declaration every list starts with to
 * a server on the internet.
 */
public final class XmlPlist {
    private XmlPlist() {}

    /** True when {@code encoded} starts as an XML document rather than a binary list. */
    public static boolean looksLikeXml(byte[] encoded) {
        int at = 0;
        if (encoded.length >= 3 && (encoded[0] & 0xff) == 0xef && (encoded[1] & 0xff) == 0xbb
                && (encoded[2] & 0xff) == 0xbf) {
            at = 3;
        }
        while (at < encoded.length && (encoded[at] == ' ' || encoded[at] == '\t'
                || encoded[at] == '\r' || encoded[at] == '\n')) {
            at++;
        }
        return at < encoded.length && encoded[at] == '<';
    }

    public static Object read(byte[] encoded) throws BplistException {
        return new XmlPlistReader(encoded).read();
    }

    public static Map<String, Object> readDictionary(byte[] encoded) throws BplistException {
        Object value = read(encoded);
        if (!(value instanceof Map<?, ?>)) {
            throw new BplistException(BplistException.Reason.UNSUPPORTED_TYPE,
                    "Expected a dictionary at the property list root");
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> dictionary = (Map<String, Object>) value;
        return dictionary;
    }

    /** The document in UTF-8, laid out as the platform tools lay theirs out. */
    public static byte[] write(Object value) throws BplistException {
        return new XmlPlistWriter().write(value);
    }
}
