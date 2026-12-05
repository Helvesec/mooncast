package tv.mooncast.receiver.airplay;

import java.util.Map;

/** Validates the media item carried by a playlist insertion, with the play address policy. */
final class PlaylistVideo {
    private PlaylistVideo() {}

    static PlaybackRequest read(Map<String, Object> item, boolean readsSender) {
        Object address = item.get("Content-Location");
        if (!(address instanceof String)) return null;
        String location = ((String) address).trim();
        MediaAddress.Reach reach = MediaAddress.reach(location);
        if (reach != MediaAddress.Reach.PLAYER
                && !(reach == MediaAddress.Reach.SENDER && readsSender)) return null;
        double seconds = number(item.get("Start-Position-Seconds"), Double.NaN);
        return new PlaybackRequest(location, Math.min(1, Math.max(0,
                number(item.get("Start-Position"), 0))),
                seconds >= 0 && seconds <= 1e10 ? seconds : Double.NaN,
                Math.min(2, Math.max(0, number(item.get("rate"), 1))), item);
    }

    /** Its music app queues a temporary clip while handing the screen back to its song. */
    static boolean staysQueued(PlaybackRequest request) {
        return request != null && "com.google.ios.youtubemusic".equals(
                request.parameters.get("clientBundleID"));
    }

    private static double number(Object value, double fallback) {
        if (!(value instanceof Number)) return fallback;
        double number = ((Number) value).doubleValue();
        return Double.isFinite(number) ? number : fallback;
    }
}
