package tv.mooncast.receiver.airplay;

/**
 * What a sender says of the track it plays. Each text is empty when the sender did not give
 * it, holds no control character, none that turns the direction of the text, and is at most
 * {@link #MAX_TEXT_CHARS} long: they come from a sender, and a host shows them as they are.
 */
public final class TrackInfo {
    /** Longer texts are cut: no screen shows more of a title. */
    public static final int MAX_TEXT_CHARS = 200;
    /**
     * The largest cover a host is given, in bytes of its file. The covers senders make are
     * tens of kilobytes; what is larger is not kept.
     */
    public static final int MAX_ARTWORK_BYTES = 4 * 1024 * 1024;

    public final String title;
    public final String artist;
    public final String album;

    public TrackInfo(String title, String artist, String album) {
        this.title = clean(title);
        this.artist = clean(artist);
        this.album = clean(album);
    }

    /** True when the sender gave none of the three. */
    public boolean isEmpty() {
        return title.isEmpty() && artist.isEmpty() && album.isEmpty();
    }

    /**
     * A text of a sender as a screen can show it: one line, without its ends, cut at the
     * limit. For the texts of a track, and for whatever else a host shows beside them.
     */
    public static String clean(String text) {
        if (text == null) return "";
        StringBuilder kept = new StringBuilder(Math.min(text.length(), MAX_TEXT_CHARS));
        for (int i = 0; i < text.length() && kept.length() < MAX_TEXT_CHARS; ) {
            int point = text.codePointAt(i);
            i += Character.charCount(point);
            boolean hidden = Character.isISOControl(point) || point == 0x2028 || point == 0x2029
                    || Character.getType(point) == Character.SURROGATE
                    || Character.getType(point) == Character.UNASSIGNED;
            if (turnsDirection(point)) {
                // Dropped, and nothing in its place: it parted no words.
            } else if (hidden) {
                // A line break or a tab between two words still parts them.
                if (kept.length() > 0 && kept.charAt(kept.length() - 1) != ' ') kept.append(' ');
            } else if (kept.length() + Character.charCount(point) <= MAX_TEXT_CHARS) {
                kept.appendCodePoint(point);
            } else {
                break;
            }
        }
        return kept.toString().trim();
    }

    /**
     * True for the characters that embed, override or isolate the direction of what
     * follows them (U+202A to U+202E, U+2066 to U+2069). A title is drawn in the order of
     * its own letters: with an override before it, Latin letters were drawn backwards.
     * Letters that run from right to left keep their direction, and so do the marks and
     * joiners a script needs.
     */
    private static boolean turnsDirection(int point) {
        return (point >= 0x202A && point <= 0x202E) || (point >= 0x2066 && point <= 0x2069);
    }

    @Override public boolean equals(Object other) {
        if (!(other instanceof TrackInfo)) return false;
        TrackInfo that = (TrackInfo) other;
        return title.equals(that.title) && artist.equals(that.artist) && album.equals(that.album);
    }

    @Override public int hashCode() {
        return 31 * (31 * title.hashCode() + artist.hashCode()) + album.hashCode();
    }

    /** Lengths only: a log must not hold what its owner listens to. */
    @Override public String toString() {
        return "title of " + title.length() + ", artist of " + artist.length() + ", album of "
                + album.length();
    }
}
