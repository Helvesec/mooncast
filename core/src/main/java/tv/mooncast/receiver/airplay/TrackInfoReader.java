package tv.mooncast.receiver.airplay;

import java.nio.charset.StandardCharsets;

/**
 * Reads the track a sender describes in a {@code SET_PARAMETER} of type
 * {@code application/x-dmap-tagged}: a row of items, each a code of four letters, a length
 * on four bytes, most significant first, and that many bytes of value. The three items a
 * receiver shows are the name of the item, the artist of the song and its album; they come
 * inside a listing item, which holds a row of items in its turn.
 *
 * <p>Everything here comes from a sender. A length that runs past its container ends the
 * reading where it stands, with what was read before it; no value is copied before its
 * length was checked, and no text is read past what a screen shows of it.
 */
final class TrackInfoReader {
    /** A track description is a few kilobytes; a larger body is not read at all. */
    static final int MAX_BYTES = 64 * 1024;
    private static final int MAX_ITEMS = 512;
    /** Codes told to the log; the rest is counted. */
    private static final int MAX_CODES_TOLD = 24;
    private static final int LISTING_ITEM = code("mlit");
    private static final int ITEM_NAME = code("minm");
    private static final int SONG_ARTIST = code("asar");
    private static final int SONG_ALBUM = code("asal");
    private static final int PLAYER_STATE = code("caps");
    /** No UTF-8 character takes more bytes than this. */
    private static final int MAX_BYTES_PER_CHAR = 4;

    /** What one body gave. */
    static final class Reading {
        final TrackInfo track;
        final TrackPlaybackState playbackState;
        /** For the log: the codes found, and whether the body was read to its end. */
        final String description;
        /**
         * True when the body broke before it gave any of the three texts: it then says
         * nothing of a track, where one read to its end without a text says that the
         * track has none. A player-state-only update also leaves the texts alone.
         */
        final boolean saysNothing;
        /** Only explicitly supplied, complete fields change a video's description. */
        final boolean hasTitle;
        final boolean hasArtist;

        Reading(TrackInfo track, TrackPlaybackState playbackState, String description,
                boolean saysNothing, boolean hasTitle, boolean hasArtist) {
            this.playbackState = playbackState;
            this.track = track;
            this.description = description;
            this.saysNothing = saysNothing;
            this.hasTitle = hasTitle;
            this.hasArtist = hasArtist;
        }

        boolean hasHeadingFields() {
            return hasTitle || hasArtist;
        }

        TrackInfo videoHeadingAfter(TrackInfo previous) {
            String title = previous == null ? "" : previous.title;
            String channel = previous == null ? "" : previous.artist;
            return new TrackInfo(hasTitle ? track.title : title, hasArtist ? track.artist : channel,
                    "");
        }
    }

    private final byte[] body;
    private final StringBuilder codes = new StringBuilder();
    private String title = "";
    private String artist = "";
    private String album = "";
    private int items;
    private boolean broken;
    private boolean titleSeen;
    private boolean artistSeen;
    private boolean albumSeen;
    private boolean capsSeen;
    private int caps = -1;

    private TrackInfoReader(byte[] body) {
        this.body = body;
    }

    /** @return null when the body is too large to be a track description */
    static Reading read(byte[] body) {
        if (body.length > MAX_BYTES) return null;
        TrackInfoReader reader = new TrackInfoReader(body);
        reader.row(0, body.length, true);
        TrackInfo track = new TrackInfo(reader.title, reader.artist, reader.album);
        String description = "track information, " + track + "; items " + reader.codes
                + (reader.items > MAX_CODES_TOLD ? " and " + (reader.items - MAX_CODES_TOLD)
                        + " more" : "")
                + (reader.capsSeen ? "; caps " + (reader.caps < 0 ? "unreadable" : reader.caps) : "")
                + (reader.broken ? "; not read to its end" : "");
        return new Reading(track, reader.broken ? null : TrackPlaybackState.fromCaps(reader.caps),
                description, (reader.broken && track.isEmpty())
                        || (reader.capsSeen && !(reader.titleSeen || reader.artistSeen
                                || reader.albumSeen)),
                !reader.broken && reader.titleSeen, !reader.broken && reader.artistSeen);
    }

    private void row(int from, int end, boolean outermost) {
        int offset = from;
        while (offset < end) {
            if (end - offset < 8 || items >= MAX_ITEMS) {
                broken = true;
                return;
            }
            int code = ((body[offset] & 0xff) << 24) | ((body[offset + 1] & 0xff) << 16)
                    | ((body[offset + 2] & 0xff) << 8) | (body[offset + 3] & 0xff);
            long length = ((body[offset + 4] & 0xffL) << 24) | ((body[offset + 5] & 0xffL) << 16)
                    | ((body[offset + 6] & 0xffL) << 8) | (body[offset + 7] & 0xffL);
            int value = offset + 8;
            if (length > end - value) {
                broken = true;
                return;
            }
            items++;
            tell(code);
            int valueEnd = value + (int) length;
            if (code == LISTING_ITEM && outermost) {
                codes.append('{');
                row(value, valueEnd, false);
                codes.append('}');
                if (broken) return;
            } else if (code == ITEM_NAME) {
                titleSeen = true;
                if (title.isEmpty()) title = text(value, valueEnd);
            } else if (code == SONG_ARTIST) {
                artistSeen = true;
                if (artist.isEmpty()) artist = text(value, valueEnd);
            } else if (code == SONG_ALBUM) {
                albumSeen = true;
                if (album.isEmpty()) album = text(value, valueEnd);
            } else if (code == PLAYER_STATE && !capsSeen) {
                capsSeen = true;
                if (length == 1) caps = body[value] & 0xff;
            }
            offset = valueEnd;
        }
    }

    private String text(int from, int end) {
        int length = Math.min(end - from, TrackInfo.MAX_TEXT_CHARS * MAX_BYTES_PER_CHAR);
        return TrackInfo.clean(new String(body, from, length, StandardCharsets.UTF_8));
    }

    private void tell(int code) {
        if (items > MAX_CODES_TOLD) return;
        if (codes.length() > 0 && codes.charAt(codes.length() - 1) != '{') codes.append(' ');
        for (int shift = 24; shift >= 0; shift -= 8) {
            int letter = (code >>> shift) & 0xff;
            boolean plain = (letter >= 'a' && letter <= 'z') || (letter >= 'A' && letter <= 'Z')
                    || (letter >= '0' && letter <= '9');
            codes.append(plain ? (char) letter : '?');
        }
    }

    private static int code(String letters) {
        return (letters.charAt(0) << 24) | (letters.charAt(1) << 16) | (letters.charAt(2) << 8)
                | letters.charAt(3);
    }
}
