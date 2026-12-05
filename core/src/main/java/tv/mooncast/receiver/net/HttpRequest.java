package tv.mooncast.receiver.net;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** One HTTP/1.1 or RTSP/1.0 request, as AirPlay senders use both on the same connection. */
public final class HttpRequest {
    private final String method;
    private final String target;
    private final String version;
    private final Map<String, String> headers;
    private final byte[] body;

    HttpRequest(String method, String target, String version,
            Map<String, String> headers, byte[] body) {
        this.method = method;
        this.target = target;
        this.version = version;
        this.headers = Collections.unmodifiableMap(new LinkedHashMap<>(headers));
        this.body = body;
    }

    public String method() { return method; }
    public String target() { return target; }
    public String version() { return version; }
    public boolean isRtsp() { return version.startsWith("RTSP/"); }

    /** Header value by case-insensitive name, or null. */
    public String header(String name) {
        return headers.get(name.toLowerCase(Locale.ROOT));
    }

    public Map<String, String> headers() { return headers; }

    /** The request body; never null. The array is owned by the request and must not be modified. */
    public byte[] body() { return body; }

    /** Target path without scheme, authority or query: {@code rtsp://host/42?x} gives {@code /42}. */
    public String path() {
        String path = target;
        int scheme = path.indexOf("://");
        if (scheme > 0) {
            int slash = path.indexOf('/', scheme + 3);
            path = slash < 0 ? "/" : path.substring(slash);
        }
        int query = path.indexOf('?');
        return query < 0 ? path : path.substring(0, query);
    }

    /** Raw query string without the question mark, or an empty string. */
    public String query() {
        int query = target.indexOf('?');
        return query < 0 ? "" : target.substring(query + 1);
    }

    @Override public String toString() {
        return method + ' ' + path() + ' ' + version;
    }
}
