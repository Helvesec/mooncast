package tv.mooncast.receiver.media;

import java.util.Locale;

/**
 * What the address of a video says it is, before anything of it was read: a live-stream
 * playlist or a file. media3 has one way of loading for each and must be told which; the
 * name at the end of the path is all there is to go by. An address that says nothing is
 * read as a file first, and as a playlist when the file turns out to be none
 * ({@link Media3Player}).
 */
enum LinkKind {
    PLAYLIST,
    FILE;

    static LinkKind of(String location) {
        int end = location.length();
        for (int i = 0; i < location.length(); i++) {
            char c = location.charAt(i);
            if (c == '?' || c == '#') {
                end = i;
                break;
            }
        }
        String path = location.substring(0, end).toLowerCase(Locale.ROOT);
        return path.endsWith(".m3u8") || path.endsWith(".m3u") ? PLAYLIST : FILE;
    }
}
