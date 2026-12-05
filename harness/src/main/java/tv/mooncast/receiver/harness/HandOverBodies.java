package tv.mooncast.receiver.harness;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The bodies of the requests a {@link PlaybackSender} hands a video over with, and of the one
 * that takes it off its list, as the senders they copy were measured to write them: the
 * names, the types and the order of the keys are the measured ones. Each is built from the
 * values it is given, on the thread of the request that sends it, and holds no state.
 */
final class HandOverBodies {
    private HandOverBodies() {}

    /** The body of {@link PlaybackSender#play}. */
    static Map<String, Object> play(String location, double startFraction, double startSeconds) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("Content-Location", location);
        body.put("Start-Position", startFraction);
        if (startSeconds >= 0) body.put("Start-Position-Seconds", startSeconds);
        body.put("rate", 1.0);
        body.put("uuid", UUID.randomUUID().toString());
        return body;
    }

    /** The body of {@link PlaybackSender#playAsSafari}, for the video named {@code item}. */
    static Map<String, Object> safari(String location, double startFraction, double startSeconds,
            String mediaType, String item) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("mightSupportStorePastisKeyRequests", Boolean.TRUE);
        body.put("playbackRestrictions", 0L);
        body.put("playerItemLoggingID", UUID.randomUUID().toString());
        body.put("volume", 1.0);
        body.put("secureConnectionMs", 0L);
        body.put("playerLoggingID", UUID.randomUUID().toString());
        body.put("Start-Position-Seconds", startSeconds);
        body.put("Content-Location", location);
        body.put("uuid", item);
        body.put("allowedCommonMediaClientDataKeys", 0L);
        body.put("infoMs", 50L);
        body.put("streamType", 1L);
        body.put("connectMs", 0L);
        body.put("Start-Position", startFraction);
        body.put("mediaType", mediaType);
        body.put("authMs", 0L);
        body.put("bonjourMs", 0L);
        body.put("referenceRestrictions", 3L);
        body.put("SenderMACAddress", "02:00:00:00:00:01");
        body.put("model", "Mac16,6");
        body.put("postAuthMs", 0L);
        body.put("clientBundleID", "com.apple.WebKit.GPU");
        body.put("clientProcName", "com.apple.WebKit.GPU");
        body.put("osBuildVersion", "25F84");
        body.put("rate", 1.0);
        return body;
    }

    /**
     * The play request of {@link PlaybackSender#handOverAsIphone}, for the video named
     * {@code item}; it says {@code muted} only when {@code mutedOnThePage}.
     */
    static Map<String, Object> iphone(String location, double startFraction, double startSeconds,
            String mediaType, boolean mutedOnThePage, String item) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("mightSupportStorePastisKeyRequests", Boolean.TRUE);
        body.put("playbackRestrictions", 0L);
        body.put("playerItemLoggingID", "I/PXI.01");
        body.put("volume", 1.0);
        body.put("secureConnectionMs", 0L);
        body.put("playerLoggingID", "P/FL");
        body.put("Start-Position-Seconds", startSeconds);
        body.put("Content-Location", location);
        if (mutedOnThePage) body.put("muted", Boolean.TRUE);
        body.put("uuid", item);
        body.put("allowedCommonMediaClientDataKeys", 0L);
        body.put("infoMs", 36L);
        body.put("streamType", 1L);
        body.put("Start-Position", startFraction);
        body.put("connectMs", 7L);
        body.put("mediaType", mediaType);
        body.put("authMs", 0L);
        body.put("bonjourMs", 0L);
        body.put("referenceRestrictions", 3L);
        body.put("SenderMACAddress", "02:00:00:00:00:02");
        body.put("model", "iPhone18,1");
        body.put("postAuthMs", 0L);
        body.put("clientBundleID", "com.apple.WebKit.GPU");
        body.put("clientProcName", "com.apple.WebKit.GPU");
        body.put("osBuildVersion", "24B156");
        body.put("rate", 1.0);
        return body;
    }

    /** The time that is none, which an iPhone sets as the end of a video it hands over. */
    static Map<String, Object> noTime() {
        Map<String, Object> noTime = new LinkedHashMap<>();
        noTime.put("flags", 0L);
        noTime.put("value", 0L);
        noTime.put("epoch", 0L);
        noTime.put("timescale", 0L);
        return noTime;
    }

    /** The action of {@link PlaybackSender#removeItem} that takes {@code item} off the list. */
    static Map<String, Object> removeItem(String item) {
        Map<String, Object> named = new LinkedHashMap<>();
        named.put("uuid", item);
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("item", named);
        Map<String, Object> action = new LinkedHashMap<>();
        action.put("type", "playlistRemove");
        action.put("params", params);
        return action;
    }
}
