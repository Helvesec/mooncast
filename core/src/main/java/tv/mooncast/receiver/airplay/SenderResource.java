package tv.mooncast.receiver.airplay;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** What a sender gave for a resource it was asked for: see {@link SenderResources}. Immutable. */
public final class SenderResource {
    /** The address that was asked for. */
    public final String address;
    /**
     * The status of the answer, as the status of an HTTP answer: 200 to 299 for a resource
     * that is there; 0 when the sender said no such status and gave nothing.
     */
    public final int status;
    /** The headers the sender gave with it, by their names in lower case. */
    public final Map<String, String> headers;
    /** The resource itself; empty when the sender gave none. Not to be modified. */
    public final byte[] data;

    /** Public for the tests of a host, which need one to answer with. */
    public SenderResource(String address, int status, Map<String, String> headers, byte[] data) {
        Map<String, String> lowered = new LinkedHashMap<>();
        for (Map.Entry<String, String> header : headers.entrySet()) {
            lowered.put(header.getKey().toLowerCase(Locale.ROOT), header.getValue());
        }
        this.address = address;
        this.status = status;
        this.headers = Collections.unmodifiableMap(lowered);
        this.data = data;
    }

    /** True when the sender gave the resource, as opposed to an answer that says no. */
    public boolean isThere() { return status >= 200 && status <= 299; }

    /** The header {@code name}, whatever its case, or null. */
    public String header(String name) { return headers.get(name.toLowerCase(Locale.ROOT)); }

    /** The response status, size and header count for the journal. */
    @Override public String toString() {
        return "status " + status + ", " + data.length + " bytes, headers: " + headers.size();
    }
}
