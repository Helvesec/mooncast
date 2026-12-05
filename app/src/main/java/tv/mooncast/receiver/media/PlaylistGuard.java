package tv.mooncast.receiver.media;

/**
 * Tells whether a live-stream playlist the player itself fetched names a key of protected
 * content. Such content is never played and its key is never asked for: the video fails,
 * and its sender takes it back. media3 would not say so by itself: a key in a format it
 * does not know is passed over, and the pieces are then read as if they were in clear,
 * which is noise at best. The rule of what a key of protected content is, is the one the
 * relay follows for a playlist read through the sender: {@link HlsPlaylist#protection}.
 */
final class PlaylistGuard {
    private PlaylistGuard() {}

    /**
     * Why the playlist {@code text} is one of protected content, in words fit for the log;
     * null when it is not.
     */
    static String protection(String text) {
        for (int at = 0; at < text.length(); ) {
            int end = text.indexOf('\n', at);
            if (end < 0) end = text.length();
            String line = text.substring(at, end).trim();
            if (line.startsWith("#EXT-X-KEY:") || line.startsWith("#EXT-X-SESSION-KEY:")) {
                String protection = HlsPlaylist.protection(line);
                if (protection != null) return protection;
            }
            at = end + 1;
        }
        return null;
    }
}
