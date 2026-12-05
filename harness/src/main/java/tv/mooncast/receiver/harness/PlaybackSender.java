package tv.mooncast.receiver.harness;

import java.io.Closeable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import tv.mooncast.receiver.protocol.BplistCodec;
import tv.mooncast.receiver.protocol.BplistException;
import tv.mooncast.receiver.protocol.XmlPlist;

/**
 * The part of a sender that, instead of mirroring its screen, hands the receiver the address
 * of a video or a photo and then drives what the receiver plays by itself.
 *
 * <p>It uses two connections, as senders do: one for its requests, and one it turns around
 * with {@link #openEvents} so that the receiver can push what happens to the video. Every
 * request names the same session, which is how the receiver ties the two together. A sender
 * of slide shows turns a third around, for the photos the receiver asks for: see
 * {@link #openChannel}.
 *
 * <p>It can also be the sender of a video whose address only itself can read: it hands over
 * an address that is not of the web and gives the receiver each resource it asks for on
 * the channel of events ({@link #answerResources}). It does so as the one real sender of
 * that kind that was measured, an iPhone 18 (iOS 27.2.1) with the application YouTube on
 * 15 November 2026: it reads a request where that sender reads it and nowhere else
 * ({@link #resourceAsked}), and writes its answer as that sender does
 * ({@link #resourceAnswer}), a resource it gives as well as a piece it says is elsewhere
 * ({@link Resource#elsewhere}). A sender that says no, one that gives nothing for a request
 * it reads and one that gives more than a receiver reads are trials of this harness: no
 * real sender was seen to do any of it. That iPhone, asked for two resources at once the
 * day after, fell one event behind for good, and again the day after that, asked for one
 * just behind the event of a loading: {@link #fallBehindWhenAskedTwoAtOnce}.
 */
public final class PlaybackSender implements Closeable {
    static final String PLIST = "application/x-apple-binary-plist";
    private static final String XML = "text/x-apple-plist+xml";
    private static final String PARAMETERS = "text/parameters";
    /**
     * How long a sender that may fall behind takes to answer an event that tells a state.
     * The iPhone of 17 November was closing the stream of its screen at that moment, and
     * how long it took to answer was not measured; that morning a request that left 57 ms
     * after the event of the loading was served at once. Less than that here.
     */
    static final long STATE_ANSWER_MS = 30;

    /** What this sender holds under the addresses only it can read. */
    public interface Resources {
        /**
         * What is at {@code address}; null to give nothing at all, as a sender that never
         * answers.
         */
        Resource get(String address) throws IOException;
    }

    /**
     * What a sender answers for one resource: a status and the bytes, or where it is. The
     * real sender that was measured gives no headers with a resource it gives, and
     * neither does this one; for a resource it says is elsewhere it gives one header,
     * the address, and no bytes.
     */
    public static final class Resource {
        /** The status the measured sender writes beside a resource it gives. */
        public static final long GIVEN = 0;
        /** The status it writes for a piece that is elsewhere. */
        public static final long ELSEWHERE = 302;

        final long status;
        final byte[] data;
        /**
         * Where the resource is, when the answer says that instead of giving it: empty
         * for one that says so without an address, null for any other answer.
         */
        final String location;

        /**
         * {@code status} is written as it is given: {@link #GIVEN} with the resource, as
         * the measured sender does; or, for a trial, one of HTTP with nothing, which is how
         * this sender says no. No real sender was seen to say no.
         */
        public Resource(long status, byte[] data) {
            this(status, data, null);
        }

        private Resource(long status, byte[] data, String location) {
            this.status = status;
            this.data = data;
            this.location = location;
        }

        /** {@code data}, given as the measured sender gives a resource. */
        public static Resource given(byte[] data) { return new Resource(GIVEN, data); }

        /**
         * The answer that the resource is at {@code location}, as the measured sender
         * writes it for each piece of a video of the application YouTube: the status 302,
         * no bytes, and the address in a header {@code Location}. It names an address of
         * the web; one that names anything else is a trial of this harness.
         */
        public static Resource elsewhere(String location) {
            return elsewhere(ELSEWHERE, location);
        }

        /**
         * The same with another status, or with no address at all when {@code location}
         * is null: trials, which no real sender was seen to answer.
         */
        public static Resource elsewhere(long status, String location) {
            return new Resource(status, new byte[0], location == null ? "" : location);
        }

        /** True for an answer that says the resource is elsewhere instead of giving it. */
        boolean saysElsewhere() { return location != null; }
    }

    /** Its connections, and everything that is said on them. */
    private final SenderConnections connections;
    /** The name the last video asked for as Safari does was given. */
    private String lastItem;
    /** The choice of tracks {@link #handOverAsIphone} sends after its play request, or null. */
    private Object selectionAtHandOver;
    /** See {@link ResourceForms#UNANSWERED}: the tests read it under this name. */
    static final String UNANSWERED = ResourceForms.UNANSWERED;

    PlaybackSender(String host, int port) {
        this(host, port, null);
    }

    /**
     * A sender that says in every request which device it is: {@code device} is six bytes
     * written {@code 02:00:00:00:00:01}, and goes out as an iPhone writes it there, a
     * number in hexadecimal without the colons. Null says nothing.
     */
    PlaybackSender(String host, int port, String device) {
        this(host, port, device, null);
    }

    /**
     * As {@link #PlaybackSender(String, int, String)}, for a sender that paired by the code
     * with the key whose 32 private bytes are {@code identitySeed}: each connection it
     * opens verifies with that key before its first request, as one must where the code is
     * required. Null opens connections that say nothing of who they are.
     */
    PlaybackSender(String host, int port, String device, byte[] identitySeed) {
        this.connections = new SenderConnections(host, port, device, identitySeed);
    }

    /** The session name every request of this sender carries. */
    public String sessionId() { return connections.sessionId(); }

    /** Fetches the short description a sender of media requests reads first. */
    public Map<String, Object> serverInfo() throws IOException {
        return xml(request("GET", "/server-info", null, null));
    }

    /**
     * Opens the second connection and turns it around: from here on the receiver sends its
     * events on it, and each is answered and kept for {@link #events}.
     */
    public void openEvents() throws IOException {
        openChannel("event");
    }

    /**
     * Opens one more connection and turns it around for {@code purpose}: {@code event} for
     * what happens to a video or a photo, {@code slideshow} for the photos of a slide show.
     * Whatever the receiver sends on it is answered, and kept with the purpose it came on.
     */
    public void openChannel(String purpose) throws IOException {
        connections.openChannel(purpose);
    }

    /**
     * From now on the receiver is given what {@code source} holds for each resource it asks
     * for on the channel of events: the answer to the event first, then the resource in a
     * {@code POST /action} of this sender.
     */
    public void answerResources(Resources source) { connections.answerResources(source); }

    /**
     * From now on each request for a resource is itself answered with {@code status}, and
     * nothing is given: a sender that refuses to be asked.
     */
    public void refuseResourceRequests(int status) {
        connections.refuseResourceRequests(status);
    }

    /**
     * Whether each resource is given on a connection opened for it, as one sender was
     * reported to do, instead of the connection of the other requests.
     */
    public void giveResourcesOnNewConnections(boolean fresh) {
        connections.giveResourcesOnNewConnections(fresh);
    }

    /**
     * Whether this sender falls one event behind once two requests for a resource have
     * waited together on a channel, or once a resource request arrived before the answer
     * to the preceding state event. From that request on, an event is
     * acknowledged, and answered when it asks for a resource, only when the next event
     * arrives. Such a sender takes {@link #STATE_ANSWER_MS} to answer an event of a state.
     * See {@link EventPace} for what was measured. Without it every event is dealt with as
     * it is read.
     */
    public void fallBehindWhenAskedTwoAtOnce(boolean falls) {
        connections.fallBehindWhenAskedTwoAtOnce(falls);
    }

    /** True once this sender has fallen one event behind on one of its channels. */
    public boolean fellBehind() { return connections.fellBehind(); }

    /**
     * The addresses the receiver asked for so far, oldest first. A request this sender
     * left unanswered for its form stands there as a line that starts with "?", and one
     * it could not answer as a line that starts with "!".
     */
    public List<String> resourceRequests() {
        return connections.resourceRequests();
    }

    /** See {@link ResourceForms#asksResource}: other classes call it under this name. */
    public static boolean asksResource(Map<String, Object> event) {
        return ResourceForms.asksResource(event);
    }

    /** See {@link ResourceForms#resourceAsked}: other classes call it under this name. */
    static Map<?, ?> resourceAsked(Map<String, Object> event) {
        return ResourceForms.resourceAsked(event);
    }

    /** See {@link ResourceForms#resourceAnswer}: other classes call it under this name. */
    static Map<String, Object> resourceAnswer(Object number, Object address, Resource found) {
        return ResourceForms.resourceAnswer(number, address, found);
    }

    /**
     * Starts a slide show of {@code photos}, each shown for {@code slideSeconds}. The event
     * channel must be open: the receiver asks for the photos over it. Returns the reply,
     * whose status says whether the show was accepted.
     */
    public RtspReply startSlideshow(List<byte[]> photos, double slideSeconds, String theme)
            throws IOException {
        connections.slides(photos);
        Map<String, Object> settings = new LinkedHashMap<>();
        settings.put("slideDuration", slideSeconds);
        settings.put("theme", theme);
        Map<String, Object> show = new LinkedHashMap<>();
        show.put("settings", settings);
        show.put("state", "playing");
        return exchange("PUT", "/slideshows/1", PLIST, encode(show));
    }

    /** Ends the slide show. */
    public void stopSlideshow() throws IOException {
        Map<String, Object> show = new LinkedHashMap<>();
        show.put("state", "stopped");
        request("PUT", "/slideshows/1", PLIST, encode(show));
    }

    /** What the receiver asked for so far, each with the channel it asked on, oldest first. */
    public List<String> slideRequests() { return connections.slideRequests(); }

    /** The events received so far, oldest first. */
    public List<Map<String, Object>> events() { return connections.events(); }

    /** Waits for an event that {@code wanted} accepts; null if none came within the time. */
    public Map<String, Object> awaitEvent(Predicate<Map<String, Object>> wanted,
            long timeoutMs) throws InterruptedException {
        return connections.awaitEvent(wanted, timeoutMs);
    }

    /** Waits for the receiver to close the event channel; false if it is still open. */
    public boolean awaitEventsClosed(long timeoutMs) throws InterruptedException {
        return connections.awaitEventsClosed(timeoutMs);
    }

    /** Closes every channel and no other connection, as a sender that goes to sleep does. */
    public void closeEvents() {
        connections.closeEvents();
    }

    /** Closes the channel opened for {@code purpose} and leaves the others open. */
    public void closeChannel(String purpose) {
        connections.closeChannel(purpose);
    }

    /**
     * Asks for a video with a binary property list, the form current senders use.
     *
     * @param startSeconds where to start, or a negative number to give only the share
     */
    public void play(String location, double startFraction, double startSeconds)
            throws IOException {
        Map<String, Object> body = HandOverBodies.play(location, startFraction, startSeconds);
        request("POST", "/play", PLIST, encode(body));
    }

    /**
     * Asks for a video as Safari 26.5 on macOS 26.5 was seen to: a binary property list that
     * carries both forms of the start position at once, and around them everything else that
     * request held. The identifiers are made up; the names and the types are the measured
     * ones.
     *
     * @param mediaType {@code file} for a file, {@code streaming} for a live-stream playlist
     */
    public void playAsSafari(String location, double startFraction, double startSeconds,
            String mediaType) throws IOException {
        lastItem = UUID.randomUUID().toString().toUpperCase(Locale.ROOT);
        Map<String, Object> body = HandOverBodies.safari(location, startFraction, startSeconds,
                mediaType, lastItem);
        request("POST", "/play", PLIST, encode(body));
    }

    /**
     * Hands a video over as an iPhone 18 on iOS 27.2 was seen to from a page of Safari: the
     * play request, then at once the properties and the speed, in the measured order. The
     * names and the types are the measured ones; the identifiers are made up. What it reads
     * of the state afterwards was not in the log of that trial, which kept no line of a
     * reading. Six times its connection outlived 31 to 54 s without a request in the log
     * after its video had ended, where the receiver closes a silent one after 30 s: it
     * asked for something that left no line, as a reading did.
     *
     * @param mutedOnThePage the page played the video without sound: the request then says
     *        {@code muted}, and the first property that follows takes the silence off
     */
    public void handOverAsIphone(String location, double startFraction, double startSeconds,
            String mediaType, boolean mutedOnThePage) throws IOException {
        lastItem = UUID.randomUUID().toString().toUpperCase(Locale.ROOT);
        Map<String, Object> body = HandOverBodies.iphone(location, startFraction, startSeconds,
                mediaType, mutedOnThePage, lastItem);
        request("POST", "/play", PLIST, encode(body));
        if (mutedOnThePage) setProperty("muted", Boolean.FALSE);
        if (selectionAtHandOver != null) setProperty("selectedMediaArray", selectionAtHandOver);
        Map<String, Object> noTime = HandOverBodies.noTime();
        setProperty("actionAtItemEnd", 1L);
        setProperty("forwardEndTime", noTime);
        setProperty("reverseEndTime", noTime);
        rate(1);
    }

    /**
     * The groups of tracks {@link #handOverAsIphone} chooses right after its play request, as
     * an iPhone does at each video (see {@link SenderSelections}); null for none.
     */
    public void selectAtHandOver(Object groups) { selectionAtHandOver = groups; }

    /**
     * Sets a property of the player as senders do: its name in the address, its value as
     * the {@code value} of a binary property list. Returns what the receiver answered.
     */
    public Map<String, Object> setProperty(String name, Object value) throws IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("value", value);
        RtspReply reply = request("PUT", "/setProperty?" + name, PLIST, encode(body));
        try {
            return BplistCodec.readDictionary(reply.body());
        } catch (BplistException malformed) {
            throw new SenderException(SenderException.Reason.MALFORMED_REPLY,
                    "The answer to a property is not a binary property list: "
                            + malformed.getMessage());
        }
    }

    /**
     * Takes the video of the last {@link #playAsSafari} off the sender's list, as Safari
     * does when the page that showed it goes away: it sends no stop after it.
     */
    public void removeAsSafari() throws IOException {
        removeItem(lastItem);
    }

    /** The name the video of the last {@link #playAsSafari} was given, or null. */
    public String lastItem() { return lastItem; }

    /** Takes the video named {@code item} off the sender's list. */
    public void removeItem(String item) throws IOException {
        Map<String, Object> action = HandOverBodies.removeItem(item);
        request("POST", "/action", PLIST, encode(action));
    }

    /** Asks for a video with lines of text, the oldest form. */
    public void playWithText(String location, double startFraction) throws IOException {
        request("POST", "/play", PARAMETERS, String.format(Locale.ROOT,
                "Content-Location: %s\nStart-Position: %f\n", location, startFraction)
                .getBytes(StandardCharsets.UTF_8));
    }

    /** Asks for a video with an XML property list. */
    public void playWithXml(String location, double startFraction) throws IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("Content-Location", location);
        body.put("Start-Position", startFraction);
        try {
            request("POST", "/play", XML, XmlPlist.write(body));
        } catch (BplistException impossible) {
            throw new SenderException(SenderException.Reason.WRONG_STATE, impossible.getMessage());
        }
    }

    /** Moves the video to a position in seconds. */
    public void scrub(double positionSeconds) throws IOException {
        request("POST", String.format(Locale.ROOT, "/scrub?position=%f", positionSeconds),
                null, null);
    }

    /** Reads the duration and the position, in seconds, in that order. */
    public double[] position() throws IOException {
        double[] values = {Double.NaN, Double.NaN};
        String text = new String(request("GET", "/scrub", null, null).body(),
                StandardCharsets.US_ASCII);
        for (String line : text.split("\r?\n")) {
            int colon = line.indexOf(':');
            if (colon < 0) continue;
            String name = line.substring(0, colon).trim();
            double value = Double.parseDouble(line.substring(colon + 1).trim());
            if (name.equals("duration")) values[0] = value;
            if (name.equals("position")) values[1] = value;
        }
        return values;
    }

    /** Sets the speed: 0 pauses, 1 plays. */
    public void rate(double value) throws IOException {
        request("POST", String.format(Locale.ROOT, "/rate?value=%f", value), null, null);
    }

    /** Ends the video or the photo. */
    public void stop() throws IOException {
        request("POST", "/stop", null, null);
    }

    /** Reads the state of the video as the receiver describes it. */
    public Map<String, Object> playbackInfo() throws IOException {
        return xml(request("GET", "/playback-info", null, null));
    }

    /** Shows a photo at once. */
    public void photo(byte[] image, String assetKey, String transition) throws IOException {
        RtspReply reply = photo(image, assetKey, transition, null);
        if (reply.status() != 200) {
            throw SenderException.refused("PUT", "/photo", reply.status());
        }
    }

    /**
     * Sends a photo request with an action: {@code cacheOnly} gives a photo to keep,
     * {@code displayCached} asks for a kept one by its key, with no image. Returns the reply,
     * whose status a sender acts on.
     */
    public RtspReply photo(byte[] image, String assetKey, String transition, String action)
            throws IOException {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("X-Apple-AssetKey", assetKey);
        if (transition != null) headers.put("X-Apple-Transition", transition);
        if (action != null) headers.put("X-Apple-AssetAction", action);
        return connections.exchange("PUT", "/photo", headers,
                image == null ? null : "image/jpeg", image);
    }

    /** Sends any request with the session name, and returns the reply whatever its status. */
    public RtspReply exchange(String method, String target, String contentType, byte[] body)
            throws IOException {
        return connections.exchange(method, target, contentType, body);
    }

    private RtspReply request(String method, String target, String contentType, byte[] body)
            throws IOException {
        RtspReply reply = exchange(method, target, contentType, body);
        if (reply.status() != 200) {
            throw SenderException.refused(method, target, reply.status());
        }
        return reply;
    }

    private static Map<String, Object> xml(RtspReply reply) throws SenderException {
        String type = reply.header("Content-Type");
        if (!XML.equals(type)) {
            throw new SenderException(SenderException.Reason.MALFORMED_REPLY,
                    "Reply of type " + type + " where an XML property list was expected");
        }
        try {
            return XmlPlist.readDictionary(reply.body());
        } catch (BplistException malformed) {
            throw new SenderException(SenderException.Reason.MALFORMED_REPLY,
                    "Reply body is not an XML property list dictionary: "
                            + malformed.getMessage());
        }
    }

    private static byte[] encode(Map<String, Object> value) throws SenderException {
        try {
            return BplistCodec.write(value);
        } catch (BplistException impossible) {
            throw new SenderException(SenderException.Reason.WRONG_STATE,
                    "Request body cannot be encoded: " + impossible.getMessage());
        }
    }

    /** Drops both connections at once, without a word. */
    @Override public void close() {
        connections.close();
    }
}
