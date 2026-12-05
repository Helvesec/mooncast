package tv.mooncast.receiver.airplay;

import static tv.mooncast.receiver.airplay.MediaPlayback.sessionLabel;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import tv.mooncast.receiver.net.HttpRequest;
import tv.mooncast.receiver.net.HttpResponse;
import tv.mooncast.receiver.protocol.BplistCodec;
import tv.mooncast.receiver.protocol.BplistException;
import tv.mooncast.receiver.protocol.XmlPlist;

/**
 * The media requests of one control connection: a sender that wants the receiver to play a
 * video from its address, or to show a photo, asks with plain HTTP requests, and names in
 * each the session they belong to. This class reads them and writes their answers; what they
 * mean for the screen is decided by {@link MediaPlayback}.
 */
final class PlaybackRequests {
    private static final String XML = "text/x-apple-plist+xml";
    private static final String PLIST = "application/x-apple-binary-plist";
    private static final String PARAMETERS = "text/parameters";
    /** The fastest a sender may ask for; it sends 0 and 1 in practice. */
    private static final double MAX_RATE = 2;
    /**
     * The furthest position a sender may ask for: three centuries, which no video has, and
     * which a player still counts in microseconds without overflow.
     */
    private static final double MAX_POSITION_SECONDS = 1e10;

    private final MediaPlayback playback;
    private final ReceiverInfo info;
    private final ReceiverLog log;
    /** Cuts the connection these requests arrive on. */
    private final Runnable hangUp;
    /** What this connection read of its video's state, for the log. */
    private final StateReads reads = new StateReads();
    private ReverseChannel upgrade;
    /** Owed to a sender that gave a resource in the last request, until it is written. */
    private SenderTurns.Answer owed;

    PlaybackRequests(MediaPlayback playback, ReceiverInfo info, ReceiverLog log,
            Runnable hangUp) {
        this.playback = playback;
        this.info = info;
        this.log = log;
        this.hangUp = hangUp;
    }

    /**
     * The event channel the last answer turned this connection into, once: after a 101
     * answer is written the connection carries nothing but that channel.
     */
    ReverseChannel takeUpgrade() {
        ReverseChannel channel = upgrade;
        upgrade = null;
        return channel;
    }

    /**
     * The answer to the last request is written, or the connection is over and it never
     * will be: a sender that gave a resource in that request may be asked for the next.
     */
    void answerWritten() {
        SenderTurns.Answer written = owed;
        owed = null;
        if (written != null) playback.answerWritten(written);
    }

    /**
     * True when what this connection asked for is on screen and its sender holds a channel
     * open: it is there, though it may ask nothing for a long time.
     */
    boolean senderIsPresent() {
        return playback.keepsRequester(this);
    }

    /**
     * The connection is over. A channel it opened and never came to serve, the sender
     * having left before the answer was written, must not stay among the channels; and a
     * photo it showed for a sender without a channel goes with it.
     */
    void connectionClosed() {
        answerWritten();
        ReverseChannel unserved = takeUpgrade();
        if (unserved != null) playback.channelClosed(unserved);
        playback.requesterGone(this);
    }

    /** Answers {@code request} if it is a media request; returns null if it is not one. */
    HttpResponse handle(HttpRequest request) throws BplistException {
        HttpResponse response = route(request);
        if (response != null) {
            String session = request.header("X-Apple-Session-ID");
            playback.senderAsked(session == null ? "" : session);
        }
        return response;
    }

    private HttpResponse route(HttpRequest request) throws BplistException {
        String session = request.header("X-Apple-Session-ID");
        if (session == null) session = "";
        String method = request.method();
        String path = request.path();
        boolean get = method.equals("GET");
        boolean post = method.equals("POST");
        boolean put = method.equals("PUT");
        if (path.equals("/server-info") && get) {
            return HttpResponse.ok().body(XML, info.serverInfoDocument());
        }
        if ((path.equals("/playback-info") || path.equals("/scrub")) && get) {
            // These two come every second while a video plays: only the readings that
            // tell something new are worth a line.
            PlaybackState state = playback.state(session);
            String read = reads.line(state, System.nanoTime());
            if (read != null) {
                log.info("State read by session " + sessionLabel(session)
                        + " (GET " + path + "): " + read);
            }
            return path.equals("/scrub") ? position(state) : playbackInfo(state);
        }
        // The others are rare, and each is worth a line.
        reads.otherRequest();
        String kind = get || post || put ? method : "other method";
        log.info("Media request " + kind + " " + routeLabel(path) + " ("
                + request.body().length + " bytes)");
        if (path.equals("/reverse") && post) return reverse(request, session);
        if (path.equals("/play") && post) return play(request, session);
        if (path.equals("/scrub") && post) {
            playback.seek(session, number(request, "position", MAX_POSITION_SECONDS));
            return HttpResponse.ok();
        }
        if (path.equals("/rate") && post) {
            playback.rate(session, number(request, "value", MAX_RATE), this);
            return HttpResponse.ok();
        }
        if (path.equals("/stop") && post) {
            playback.stop(session);
            return HttpResponse.ok();
        }
        if (path.equals("/photo") && (put || post)) return photo(request, session);
        if (path.equals("/setProperty") && (put || post)) return setProperty(request, session);
        if (path.equals("/getProperty") && (post || get)) return getProperty();
        if (path.equals("/action") && post) return action(request, session);
        if (path.equals("/slideshow-features") && get) return slideshowFeatures();
        if (path.startsWith("/slideshows/") && put) return slideshow(request, session);
        return null;
    }

    /** Only fixed routes are safe to journal. A slide show path ends in a sender-supplied key. */
    private static String routeLabel(String path) {
        return switch (path) {
            case "/reverse", "/play", "/scrub", "/rate", "/stop", "/photo", "/setProperty",
                    "/getProperty", "/action", "/slideshow-features" -> path;
            default -> path.startsWith("/slideshows/") ? "/slideshows/" : "other path";
        };
    }

    private HttpResponse reverse(HttpRequest request, String session) {
        upgrade = playback.openChannel(session, request.header("X-Apple-Purpose"), hangUp);
        return HttpResponse.status(101, "Switching Protocols")
                .header("Upgrade", "PTTH/1.0")
                .header("Connection", "Upgrade");
    }

    private HttpResponse play(HttpRequest request, String session) throws BplistException {
        Map<String, Object> parameters = parameters(request);
        Object location = parameters.get("Content-Location");
        if (!(location instanceof String) || ((String) location).trim().isEmpty()) {
            throw new IllegalArgumentException("A play request without Content-Location");
        }
        MediaAddress.Reach reach = MediaAddress.reach(((String) location).trim());
        if (reach != MediaAddress.Reach.PLAYER && !(reach == MediaAddress.Reach.SENDER
                && playback.playsThroughSender())) {
            log.info("Play refused: " + MediaAddress.refusal(((String) location).trim()));
            return HttpResponse.status(400, "Bad Request");
        }
        if (reach == MediaAddress.Reach.SENDER) {
            log.info("Play: an address only its sender reads");
        }
        // A number that means nothing is taken as absent, or brought back within bounds:
        // the request is not refused for it, the video being worth more than the number.
        double fraction = real(parameters.get("Start-Position"), 0);
        double seconds = real(parameters.get("Start-Position-Seconds"), Double.NaN);
        double rate = real(parameters.get("rate"), 1);
        playback.play(session, new PlaybackRequest(((String) location).trim(),
                Math.min(1, Math.max(0, fraction)),
                seconds >= 0 && seconds <= MAX_POSITION_SECONDS ? seconds : Double.NaN,
                Math.min(MAX_RATE, Math.max(0, rate)), parameters), this, device(request));
        return HttpResponse.ok();
    }

    /**
     * The body of a play request in any of its three forms: a binary property list, an XML
     * one, or lines of {@code Name: value} as the oldest senders write.
     */
    private static Map<String, Object> parameters(HttpRequest request) throws BplistException {
        byte[] body = request.body();
        if (startsWith(body, "bplist")) return BplistCodec.readTreeDictionary(body);
        if (XmlPlist.looksLikeXml(body)) return XmlPlist.readDictionary(body);
        // Lines are two or three, and short: see ParameterLines for what more of them cost.
        String[] lines = ParameterLines.of(body, StandardCharsets.UTF_8);
        if (lines == null) {
            throw new IllegalArgumentException("Play parameters of " + body.length
                    + " bytes: longer, or of more lines, than parameters are");
        }
        Map<String, Object> parameters = new LinkedHashMap<>();
        for (String line : lines) {
            int colon = line.indexOf(':');
            if (colon > 0) {
                parameters.put(line.substring(0, colon).trim(), line.substring(colon + 1).trim());
            }
        }
        return parameters;
    }

    private static HttpResponse playbackInfo(PlaybackState state) throws BplistException {
        Map<String, Object> document = new LinkedHashMap<>();
        if (state == null) {
            // Nothing of this session is playing: all a sender can be told is to wait.
            document.put("readyToPlay", Boolean.FALSE);
        } else if (!state.readyToPlay && state.durationSeconds == 0) {
            // The video loads and its length is not known yet. A length of 0 must not be
            // stated: Safari, which sets the position again right after it handed a video
            // over, keeps that position within the length it was told, and so asked for
            // second 0 of a video it had handed over at second 40 (measured). Without a
            // length it asks for nothing, and takes the position given here for its clock.
            document.put("position", state.positionSeconds);
            document.put("rate", 0.0);
            document.put("readyToPlay", Boolean.FALSE);
        } else {
            document.put("duration", state.durationSeconds);
            document.put("loadedTimeRanges", ranges(state.loadedRanges));
            document.put("playbackBufferEmpty", state.bufferEmpty);
            document.put("playbackBufferFull", state.bufferFull);
            document.put("playbackLikelyToKeepUp", state.likelyToKeepUp);
            document.put("position", state.positionSeconds);
            document.put("rate", state.rate);
            document.put("readyToPlay", state.readyToPlay);
            document.put("seekableTimeRanges", ranges(state.seekableRanges));
        }
        return HttpResponse.ok().body(XML, XmlPlist.write(document));
    }

    private static List<Object> ranges(List<TimeRange> ranges) {
        List<Object> entries = new ArrayList<>();
        for (TimeRange range : ranges) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("duration", range.durationSeconds);
            entry.put("start", range.startSeconds);
            entries.add(entry);
        }
        return entries;
    }

    private static HttpResponse position(PlaybackState state) {
        if (state == null) state = PlaybackState.NOT_READY;
        return HttpResponse.ok().body(PARAMETERS, String.format(Locale.ROOT,
                "duration: %.6f\nposition: %.6f\n", state.durationSeconds, state.positionSeconds)
                .getBytes(StandardCharsets.US_ASCII));
    }

    private HttpResponse photo(HttpRequest request, String session) {
        String action = header(request, "X-Apple-AssetAction");
        String key = header(request, "X-Apple-AssetKey");
        Photo photo = new Photo(request.body(), header(request, "Content-Type"), key,
                header(request, "X-Apple-Transition"), device(request));
        if (action.equalsIgnoreCase("cacheOnly")) {
            playback.cachePhoto(photo);
            return HttpResponse.ok();
        }
        if (action.equalsIgnoreCase("displayCached")) {
            Photo cached = playback.cachedPhoto(key);
            // The sender then sends the photo itself.
            if (cached == null) return HttpResponse.status(412, "Precondition Failed");
            photo = new Photo(cached.data, cached.contentType, key, photo.transition,
                    photo.senderDevice);
        } else if (photo.data.length == 0) {
            throw new IllegalArgumentException("A photo request without a photo");
        }
        playback.photo(session, photo, this, device(request));
        return HttpResponse.ok();
    }

    /**
     * A sender sets properties of the player before and while it plays, such as the bounds
     * of the stretch to play. The property is named in the address and its value is the
     * {@code value} of the body. One changes what is heard: {@code muted}, which an iPhone
     * sets to false right after it handed over, with {@code muted} true, a video its page
     * played without sound. Another is the choice of tracks the viewer makes in the player
     * of the phone, {@code selectedMediaArray}, which is accepted whatever its body: an
     * iPhone sends it as it hands a video over, and gives the video up when it is refused.
     * The others change nothing a receiver with one screen does and are accepted when
     * their body can be read.
     */
    private HttpResponse setProperty(HttpRequest request, String session)
            throws BplistException {
        if (request.query().equals("selectedMediaArray")) {
            selected(request, session);
        } else {
            if (request.query().equals("muted")) {
                Object muted = propertyValue(request);
                if (muted instanceof Boolean) playback.muted(session, (Boolean) muted);
            } else {
                byte[] body = request.body();
                if (startsWith(body, "bplist")) BplistCodec.readTree(body);
                else if (XmlPlist.looksLikeXml(body)) XmlPlist.read(body);
            }
        }
        Map<String, Object> reply = new LinkedHashMap<>();
        reply.put("errorCode", 0L);
        return HttpResponse.ok().body(PLIST, BplistCodec.write(reply));
    }

    /**
     * The tracks a sender chose, for the video of its session: see {@link MediaSelection}. A
     * body that cannot be read, or that names no list of groups, is accepted and chooses
     * nothing: it never stops the video.
     */
    private void selected(HttpRequest request, String session) {
        MediaSelection chosen;
        try {
            chosen = MediaSelectionReader.read(propertyValue(request));
        } catch (BplistException | RuntimeException unread) {
            log.info("Property selectedMediaArray set to " + request.body().length
                    + " unreadable bytes: accepted, nothing is chosen");
            return;
        }
        if (chosen == null) {
            log.info("Property selectedMediaArray names no list of groups: accepted,"
                    + " nothing is chosen");
            return;
        }
        // Outside the reading: a fault of the host is not a body that cannot be read.
        playback.selected(session, chosen);
    }

    /** The {@code value} a sender gives a property, or null when the body carries none. */
    private static Object propertyValue(HttpRequest request) throws BplistException {
        byte[] body = request.body();
        if (startsWith(body, "bplist")) return BplistCodec.readTreeDictionary(body).get("value");
        if (XmlPlist.looksLikeXml(body)) return XmlPlist.readDictionary(body).get("value");
        return null;
    }

    /**
     * The properties a sender reads are logs of the player; this receiver keeps none.
     * A sender may read {@code enableTrack} after each choice of tracks.
     */
    private HttpResponse getProperty() throws BplistException {
        Map<String, Object> reply = new LinkedHashMap<>();
        reply.put("errorCode", 0L);
        reply.put("value", new ArrayList<>());
        return HttpResponse.ok().body(PLIST, BplistCodec.write(reply));
    }

    /**
     * Two actions mean something here. One is the removal of the video from the sender's
     * list, {@code {type: playlistRemove, params: {item: {uuid}}}}, which Safari sends when
     * its page goes away: the video ends. The other is the answer to a resource the receiver
     * asked the sender for, which carries the resource whole: see {@link SenderRequests}.
     * An insertion after a removal replaces the current video; other insertions stay queued.
     */
    private HttpResponse action(HttpRequest request, String session) throws BplistException {
        // How an action is written is the business of the exchange it may be the answer of.
        Map<String, Object> action = SenderExchange.action(request.body());
        if (action != null) {
            // The answer says by itself what it carried, without the resource nor its address.
            owed = playback.resourceAnswered(action, session);
            if (owed != null) return HttpResponse.ok();
            Object type = action.get("type");
            if ("playlistRemove".equals(type)) {
                playback.removed(session, itemOf(action));
            } else if ("playlistInsert".equals(type)) {
                Map<String, Object> item = itemParameters(action);
                PlaybackRequest video = PlaylistVideo.read(item, playback.playsThroughSender());
                playback.inserted(session, video, item.get("uuid"), this, device(request));
            }
        }
        return HttpResponse.ok();
    }

    /** The uuid of the item an action names, or null. */
    private static Object itemOf(Map<String, Object> action) {
        return itemParameters(action).get("uuid");
    }

    private static Map<String, Object> itemParameters(Map<String, Object> action) {
        Object params = action.get("params");
        Object item = params instanceof Map<?, ?> ? ((Map<?, ?>) params).get("item") : null;
        Map<String, Object> result = new LinkedHashMap<>();
        if (item instanceof Map<?, ?>) for (Map.Entry<?, ?> field : ((Map<?, ?>) item).entrySet())
            if (field.getKey() instanceof String) result.put((String) field.getKey(), field.getValue());
        return result;
    }

    /** The one way this receiver changes photos, whatever theme a sender asks for. */
    private static HttpResponse slideshowFeatures() throws BplistException {
        Map<String, Object> theme = new LinkedHashMap<>();
        theme.put("key", "Dissolve");
        theme.put("name", "Dissolve");
        List<Object> themes = new ArrayList<>();
        themes.add(theme);
        Map<String, Object> features = new LinkedHashMap<>();
        features.put("themes", themes);
        return HttpResponse.ok().body(XML, XmlPlist.write(features));
    }

    /**
     * Starts or stops a slide show. The sender gives the time each photo stays and a theme;
     * the photos themselves are asked from it one by one: see {@link SlideShow}.
     */
    private HttpResponse slideshow(HttpRequest request, String session) throws BplistException {
        byte[] body = request.body();
        Map<String, Object> show = XmlPlist.looksLikeXml(body) ? XmlPlist.readDictionary(body)
                : BplistCodec.readTreeDictionary(body);
        if ("stopped".equals(show.get("state"))) {
            playback.stop(session);
        } else {
            Object settings = show.get("settings");
            Map<?, ?> values = settings instanceof Map<?, ?> ? (Map<?, ?>) settings : Map.of();
            double seconds = real(values.get("slideDuration"), 3);
            Object theme = values.get("theme");
            if (!playback.startSlides(session, request.path(), seconds > 0 ? seconds : 3,
                    theme instanceof String ? (String) theme : "", this, device(request))) {
                // Without an event channel there is no way to ask for the photos.
                return HttpResponse.status(412, "Precondition Failed");
            }
        }
        return HttpResponse.ok().body(PLIST, BplistCodec.write(new LinkedHashMap<>()));
    }

    /**
     * A number from the query string, such as {@code position=12.5}, from 0 to
     * {@code maximum}: what a player is driven with is checked here, once for every host.
     */
    private static double number(HttpRequest request, String name, double maximum) {
        for (String pair : request.query().split("&")) {
            int equals = pair.indexOf('=');
            if (equals > 0 && pair.substring(0, equals).equals(name)) {
                double value = Double.parseDouble(pair.substring(equals + 1));
                // False for NaN as well.
                if (value >= 0 && value <= maximum) return value;
            }
        }
        throw new IllegalArgumentException("No usable " + name + " in request query");
    }

    /**
     * A number a sender may write as a number or, in the text form, as its digits;
     * {@code fallback} when it wrote none, or one that is not finite.
     */
    private static double real(Object value, double fallback) {
        double real = fallback;
        if (value instanceof Number) {
            real = ((Number) value).doubleValue();
        } else if (value instanceof String) {
            real = Double.parseDouble(((String) value).trim());
        }
        return Double.isFinite(real) ? real : fallback;
    }

    /**
     * The device the sender of {@code request} says it is, or null when it says none: what
     * tells that a video or a photo comes from the sender of the session that mirrors.
     */
    private static String device(HttpRequest request) {
        return SenderDevice.of(request.header("X-Apple-Device-ID"));
    }

    private static String header(HttpRequest request, String name) {
        String value = request.header(name);
        return value == null ? "" : value;
    }

    private static boolean startsWith(byte[] body, String prefix) {
        if (body.length < prefix.length()) return false;
        for (int i = 0; i < prefix.length(); i++) {
            if (body[i] != prefix.charAt(i)) return false;
        }
        return true;
    }
}
