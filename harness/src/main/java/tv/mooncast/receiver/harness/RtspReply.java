package tv.mooncast.receiver.harness;

import java.util.Locale;
import java.util.Map;

/** What the receiver answered to one request. */
public final class RtspReply {
    private final int status;
    private final Map<String, String> headers;
    private final byte[] body;

    RtspReply(int status, Map<String, String> headers, byte[] body) {
        this.status = status;
        this.headers = headers;
        this.body = body;
    }

    public int status() { return status; }

    /** Header value by case-insensitive name, or null. */
    public String header(String name) { return headers.get(name.toLowerCase(Locale.ROOT)); }

    /** Never null. */
    public byte[] body() { return body; }
}
