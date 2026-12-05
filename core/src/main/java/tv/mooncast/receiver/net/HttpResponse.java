package tv.mooncast.receiver.net;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** A response to one {@link HttpRequest}; it answers in the protocol version of the request. */
public final class HttpResponse {
    private final int status;
    private final String reason;
    private final Map<String, String> headers = new LinkedHashMap<>();
    private byte[] body = new byte[0];
    private boolean closeAfter;

    private HttpResponse(int status, String reason) {
        this.status = status;
        this.reason = reason;
    }

    public static HttpResponse ok() { return new HttpResponse(200, "OK"); }

    public static HttpResponse status(int status, String reason) {
        return new HttpResponse(status, reason);
    }

    public HttpResponse header(String name, String value) {
        headers.put(name, value);
        return this;
    }

    public HttpResponse body(String contentType, byte[] content) {
        headers.put("Content-Type", contentType);
        body = content;
        return this;
    }

    /** The connection is closed once this response is written. */
    public HttpResponse closeConnection() {
        closeAfter = true;
        return this;
    }

    public int status() { return status; }
    public boolean closesConnection() { return closeAfter; }

    public byte[] encode(HttpRequest request, String serverName) {
        StringBuilder head = new StringBuilder(256);
        head.append(request.version()).append(' ').append(status).append(' ').append(reason)
                .append("\r\n");
        String cseq = request.header("CSeq");
        if (cseq != null) head.append("CSeq: ").append(cseq).append("\r\n");
        head.append("Server: ").append(serverName).append("\r\n");
        for (Map.Entry<String, String> header : headers.entrySet()) {
            head.append(header.getKey()).append(": ").append(header.getValue()).append("\r\n");
        }
        head.append("Content-Length: ").append(body.length).append("\r\n\r\n");
        byte[] encodedHead = head.toString().getBytes(StandardCharsets.ISO_8859_1);
        ByteArrayOutputStream out = new ByteArrayOutputStream(encodedHead.length + body.length);
        out.write(encodedHead, 0, encodedHead.length);
        out.write(body, 0, body.length);
        return out.toByteArray();
    }
}
