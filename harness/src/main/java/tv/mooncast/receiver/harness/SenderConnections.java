package tv.mooncast.receiver.harness;

import static tv.mooncast.receiver.harness.PlaybackSender.STATE_ANSWER_MS;
import static tv.mooncast.receiver.harness.ResourceForms.UNANSWERED;
import static tv.mooncast.receiver.harness.ResourceForms.asksResource;
import static tv.mooncast.receiver.harness.ResourceForms.resourceAnswer;
import static tv.mooncast.receiver.harness.ResourceForms.resourceAsked;

import java.io.Closeable;
import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import tv.mooncast.receiver.harness.PlaybackSender.Resource;
import tv.mooncast.receiver.harness.PlaybackSender.Resources;
import tv.mooncast.receiver.net.HttpRequest;
import tv.mooncast.receiver.net.HttpRequestReader;
import tv.mooncast.receiver.protocol.BplistCodec;
import tv.mooncast.receiver.protocol.BplistException;
import tv.mooncast.receiver.protocol.XmlPlist;

/**
 * The connections of a {@link PlaybackSender}: the one of its requests, the ones it turns
 * around, what the receiver sends on those and what the sender answers there, the events
 * it keeps, the resources it gives and the photos of its slide show. The lists it keeps,
 * the channels by their purpose, the connection of the requests and whether the channels
 * closed are guarded by this object's monitor, which every wait and every
 * {@code notifyAll} is on; a request is sent on that connection outside it. The five
 * settings of the resources are volatile, and are read and written without it.
 * Each channel is read on a {@code sender-events} thread of its own, and each resource is
 * given on a {@code sender-resource} thread; the rest runs on the thread of the request.
 */
final class SenderConnections implements Closeable {
    private static final String PLIST = PlaybackSender.PLIST;
    private static final String AGENT = "MoonCast-FakeSender/1.0";
    /** A resource is given whole in one request, which may be this large. */
    private static final int MAX_RESOURCE_REQUEST_BYTES = 32 * 1024 * 1024;

    private final String host;
    private final int port;
    /** What every request says in {@code X-Apple-Device-ID}; null to say nothing. */
    private final String deviceHeader;
    /** Makes each connection known as a sender that paired by the code; null for none. */
    private final KnownSender known;
    private final String sessionId = UUID.randomUUID().toString();
    private final List<Map<String, Object>> events = new ArrayList<>();
    /** The photos of the slide show, which the receiver asks for by their number from 1. */
    private final List<byte[]> slides = new ArrayList<>();
    private final List<String> slideRequests = new ArrayList<>();
    /** The connections turned around, by the purpose each was opened for. */
    private final Map<String, HttpClient> channels = new LinkedHashMap<>();
    private HttpClient control;
    private boolean eventsClosed;
    /** What is given when the receiver asks for a resource; null gives nothing. */
    private volatile Resources resources;
    /** The status each request for a resource is itself answered with; 200 as a rule. */
    private volatile int resourceRequestStatus = 200;
    private volatile boolean resourcesOnNewConnection;
    private volatile boolean fallsBehind;
    private volatile boolean fellBehind;
    /** The addresses the receiver asked for, oldest first. */
    private final List<String> resourceRequests = new ArrayList<>();

    /** See {@link PlaybackSender#PlaybackSender(String, int, String, byte[])}. */
    SenderConnections(String host, int port, String device, byte[] identitySeed) {
        this.host = host;
        this.port = port;
        this.deviceHeader = device == null ? null
                : "0x" + device.replace(":", "").toLowerCase(Locale.ROOT);
        this.known = identitySeed == null ? null : new KnownSender(identitySeed);
    }

    String sessionId() { return sessionId; }

    /** See {@link PlaybackSender#openChannel}. */
    synchronized void openChannel(String purpose) throws IOException {
        Socket socket = new Socket(host, port);
        socket.setTcpNoDelay(true);
        HttpClient channel = new HttpClient(socket, AGENT);
        if (known != null) known.verify(channel);
        HttpClient replaced = channels.put(purpose, channel);
        closeQuietly(replaced);
        Map<String, String> headers = sessionHeaders();
        headers.put("Upgrade", "PTTH/1.0");
        headers.put("Connection", "Upgrade");
        headers.put("X-Apple-Purpose", purpose);
        RtspReply reply = channel.exchange("POST", "/reverse", headers, null, null);
        if (reply.status() != 101 || !"PTTH/1.0".equals(reply.header("Upgrade"))) {
            throw new SenderException(SenderException.Reason.REFUSED, "POST /reverse answered "
                    + reply.status() + " with Upgrade " + reply.header("Upgrade")
                    + SenderException.codeHint("/reverse", reply.status()));
        }
        Thread reader = new Thread(() -> readEvents(channel, purpose), "sender-events");
        reader.setDaemon(true);
        reader.start();
    }

    private void readEvents(HttpClient channel, String purpose) {
        EventPace<HttpRequest> pace = new EventPace<>();
        try {
            HttpRequestReader reader = new HttpRequestReader(channel.stream(), 1024 * 1024);
            OutputStream out = channel.output();
            // The request read last came before the answer to the event before it.
            boolean beforeTheAnswer = false;
            for (HttpRequest request = reader.read(); request != null; request = reader.read()) {
                if (request.method().equals("GET")) {
                    out.write(slideReply(request, purpose));
                    out.flush();
                    continue;
                }
                // At once, for a sender that keeps up with its events: see EventPace.
                List<HttpRequest> due = pace.read(request, fallsBehind
                        && resourceRequestStatus == 200 && resourceAsked(said(request)) != null,
                        beforeTheAnswer);
                if (pace.behind()) fellBehind = true;
                beforeTheAnswer = false;
                if (fallsBehind && !pace.behind() && said(request).get("state") != null) {
                    // Slow to answer a state, as at the hand-over from the screen to a video.
                    Thread.sleep(STATE_ANSWER_MS);
                    beforeTheAnswer = reader.stream().available() > 0;
                }
                for (HttpRequest event : due) dealWith(event, purpose, out, pace);
            }
        } catch (IOException ended) {
            // The channel is over; whoever closed it knows why.
        } catch (InterruptedException ended) {
            Thread.currentThread().interrupt();
        } finally {
            synchronized (this) {
                eventsClosed = true;
                notifyAll();
            }
        }
    }

    /** What the event {@code request} carries says, as far as it can be read. */
    private static Map<String, Object> said(HttpRequest request) {
        Map<String, Object> event = new LinkedHashMap<>();
        try {
            event.putAll(XmlPlist.readDictionary(request.body()));
        } catch (BplistException malformed) {
            event.put("malformed", malformed.getMessage());
        }
        return event;
    }

    /**
     * Keeps the event {@code request} carries for {@link #events}, answers it on its
     * channel, and gives the resource it asks for when it asks in a form that is answered.
     */
    private void dealWith(HttpRequest request, String purpose, OutputStream out,
            EventPace<?> pace) throws IOException {
        Map<String, Object> event = said(request);
        // What the event says, before the envelope is put beside it.
        boolean asksResource = asksResource(event);
        Map<?, ?> asked = resourceAsked(event);
        // Beside what the event says, how it came: a test checks the envelope too.
        // A request for a resource says "request" itself, and keeps what it says.
        event.putIfAbsent("request", request.method() + " " + request.target());
        event.put("contentType", String.valueOf(request.header("Content-Type")));
        event.put("session", String.valueOf(request.header("X-Apple-Session-ID")));
        event.put("channel", purpose);
        synchronized (this) {
            events.add(event);
            notifyAll();
        }
        int status = asksResource ? resourceRequestStatus : 200;
        out.write(("HTTP/1.1 " + status + (status == 200 ? " OK" : " Refused")
                + "\r\nContent-Length: 0\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
        out.flush();
        if (asked != null && status == 200) {
            // On a thread of its own: the channel goes on carrying events, and a
            // resource may take a while to fetch.
            Thread giver = new Thread(() -> giveResource(asked, pace), "sender-resource");
            giver.setDaemon(true);
            giver.start();
        } else if (asksResource && status == 200) {
            // Acknowledged and left without an answer: a form no real sender was
            // seen to answer, see resourceAsked.
            synchronized (this) {
                resourceRequests.add(UNANSWERED);
                notifyAll();
            }
        }
    }

    void answerResources(Resources source) { resources = source; }

    void refuseResourceRequests(int status) { resourceRequestStatus = status; }

    void giveResourcesOnNewConnections(boolean fresh) { resourcesOnNewConnection = fresh; }

    void fallBehindWhenAskedTwoAtOnce(boolean falls) { fallsBehind = falls; }

    boolean fellBehind() { return fellBehind; }

    synchronized List<String> resourceRequests() {
        return new ArrayList<>(resourceRequests);
    }

    private void giveResource(Map<?, ?> asked, EventPace<?> pace) {
        Object address = asked.get("FCUP_Response_URL");
        synchronized (this) {
            resourceRequests.add(String.valueOf(address));
            notifyAll();
        }
        Resources source = resources;
        try {
            Resource found = source == null ? null : source.get(String.valueOf(address));
            if (found == null) return;
            byte[] body = BplistCodec.write(resourceAnswer(
                    asked.get("FCUP_Response_RequestID"), address, found),
                    MAX_RESOURCE_REQUEST_BYTES);
            // Owed no more from the moment it leaves: a receiver that waited for it
            // before it asked for the next has not asked for two at once. A sender that
            // owed it until the answer to this request is read would ask more of the
            // receiver, and cannot be this one: that answer and the next event are read
            // by two threads here, and which of them is first to say so is theirs to
            // tell, whatever order the receiver wrote in. That the receiver writes the
            // answer first is tried in the core, on the connection itself.
            pace.given();
            if (resourcesOnNewConnection) {
                try (Socket socket = new Socket(host, port);
                        HttpClient fresh = new HttpClient(socket, AGENT)) {
                    socket.setTcpNoDelay(true);
                    if (known != null) known.verify(fresh);
                    fresh.exchange("POST", "/action", sessionHeaders(), PLIST, body);
                }
            } else {
                exchange("POST", "/action", PLIST, body);
            }
        } catch (IOException | BplistException | RuntimeException failed) {
            // The receiver waits for nothing longer than it allows; a test reads the rest.
            synchronized (this) {
                resourceRequests.add("! " + address + ": " + failed);
                notifyAll();
            }
        }
    }

    /**
     * Answers the receiver that asks for a photo of the slide show: the photo in a property
     * list, or 404 past the last one, which is how this sender says the show is over.
     */
    private byte[] slideReply(HttpRequest request, String purpose) throws IOException {
        String path = request.path();
        int number;
        try {
            number = Integer.parseInt(path.substring(path.lastIndexOf('/') + 1));
        } catch (NumberFormatException malformed) {
            number = 0;
        }
        byte[] photo;
        synchronized (this) {
            slideRequests.add(request.method() + " " + path + " accepting "
                    + request.header("Accept") + " on " + purpose);
            photo = path.contains("/assets/") && number >= 1 && number <= slides.size()
                    ? slides.get(number - 1) : null;
            notifyAll();
        }
        if (photo == null) {
            return "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n"
                    .getBytes(StandardCharsets.ISO_8859_1);
        }
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("id", (long) number);
        info.put("key", (long) number);
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("data", photo);
        entry.put("info", info);
        byte[] body;
        try {
            body = BplistCodec.write(entry, 32 * 1024 * 1024);
        } catch (BplistException impossible) {
            throw new IOException(impossible);
        }
        byte[] head = ("HTTP/1.1 200 OK\r\nContent-Type: " + PLIST + "\r\nContent-Length: "
                + body.length + "\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1);
        byte[] reply = new byte[head.length + body.length];
        System.arraycopy(head, 0, reply, 0, head.length);
        System.arraycopy(body, 0, reply, head.length, body.length);
        return reply;
    }

    /** The photos of the slide show from now on, in place of those before. */
    synchronized void slides(List<byte[]> photos) {
        slides.clear();
        slides.addAll(photos);
    }

    synchronized List<String> slideRequests() { return new ArrayList<>(slideRequests); }

    synchronized List<Map<String, Object>> events() { return new ArrayList<>(events); }

    synchronized Map<String, Object> awaitEvent(Predicate<Map<String, Object>> wanted,
            long timeoutMs) throws InterruptedException {
        long deadline = System.nanoTime() + timeoutMs * 1_000_000L;
        while (true) {
            for (Map<String, Object> event : events) {
                if (wanted.test(event)) return event;
            }
            long leftMs = (deadline - System.nanoTime()) / 1_000_000L;
            if (leftMs <= 0) return null;
            wait(leftMs);
        }
    }

    synchronized boolean awaitEventsClosed(long timeoutMs) throws InterruptedException {
        long deadline = System.nanoTime() + timeoutMs * 1_000_000L;
        while (!eventsClosed) {
            long leftMs = (deadline - System.nanoTime()) / 1_000_000L;
            if (leftMs <= 0) return false;
            wait(leftMs);
        }
        return true;
    }

    synchronized void closeEvents() {
        for (HttpClient channel : channels.values()) closeQuietly(channel);
    }

    synchronized void closeChannel(String purpose) {
        closeQuietly(channels.get(purpose));
    }

    /** Sends a request with the session name on the connection of the requests. */
    RtspReply exchange(String method, String target, String contentType, byte[] body)
            throws IOException {
        return control().exchange(method, target, sessionHeaders(), contentType, body);
    }

    /**
     * The same with {@code more} headers, which follow those of the session in their own
     * order.
     */
    RtspReply exchange(String method, String target, Map<String, String> more,
            String contentType, byte[] body) throws IOException {
        Map<String, String> headers = sessionHeaders();
        headers.putAll(more);
        return control().exchange(method, target, headers, contentType, body);
    }

    private synchronized HttpClient control() throws IOException {
        if (control == null) {
            Socket socket = new Socket(host, port);
            socket.setTcpNoDelay(true);
            HttpClient opened = new HttpClient(socket, AGENT);
            if (known != null) known.verify(opened);
            control = opened;
        }
        return control;
    }

    private Map<String, String> sessionHeaders() {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("X-Apple-Session-ID", sessionId);
        if (deviceHeader != null) headers.put("X-Apple-Device-ID", deviceHeader);
        return headers;
    }

    @Override public synchronized void close() {
        closeEvents();
        closeQuietly(control);
    }

    private static void closeQuietly(Closeable resource) {
        if (resource == null) return;
        try {
            resource.close();
        } catch (IOException ignored) {
            // Closing is best effort.
        }
    }
}
