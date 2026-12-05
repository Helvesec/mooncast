package tv.mooncast.receiver.harness;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a test sender holds under addresses only it can read, made from one real live-stream
 * playlist on the web: the stream as an application would hand it over that keeps its
 * playlists to itself. The address it gives the receiver is a master playlist, which names
 * its media playlists, all under a scheme that is not of the web; each media playlist is
 * the real one, read when it is asked for, with each segment, header and key under its
 * real web address, so that the receiver's player fetches those by itself.
 *
 * <p>The real playlist is a media playlist or a master. For a media playlist the master is
 * of this sender's own making and names it alone. A real master is given as it is, with
 * every playlist it names (a variant, a sound or subtitles of their own) under a name of
 * this sender.
 *
 * <p>The scheme and the host are those the application YouTube hands over from an iPhone
 * ({@code mlhls://localhost/master.m3u8}); the rest of the
 * address is made up. A resource is given as that sender gives one, without a type nor any
 * other header. Its master playlist names 23 or 24 playlists and no
 * piece, all under addresses only it reads; it gives each of those playlists it is asked
 * for, with the status 0; the pieces they name are under addresses only it reads as well,
 * and for each it is asked for it answers 302 with the address of the web where the piece
 * is. This origin does the
 * same with its one media playlist and {@link Pieces#ELSEWHERE}; its other ways of
 * keeping or naming its segments, and all that {@link Says} lists, are of its own making.
 */
public final class SenderOrigin implements PlaybackSender.Resources {
    /** Where the segments of the stream, their header and their key are for the receiver. */
    public enum Pieces {
        /** Named by their web addresses in the media playlist: the player fetches them. */
        ON_THE_WEB,
        /** Named by addresses only this sender reads, and given by it, each whole. */
        GIVEN,
        /**
         * Named by addresses only this sender reads; for each it answers 302 with its web
         * address, as the application YouTube was measured to do for a piece.
         */
        ELSEWHERE
    }

    /** What this sender does when it is asked for its media playlist. */
    public enum Says {
        /** Gives it as it is. */
        PLAYLIST,
        /**
         * Answers 302 with the web address of the real playlist, whose segments are named
         * beside it: a trial, the sender that was measured gives its playlists.
         */
        ELSEWHERE,
        /**
         * Gives it with the line of a key of protected content before its segments, in
         * the form the HLS specification gives for one: nothing is protected and no key
         * exists, the line only says so.
         */
        PROTECTED,
        /**
         * Answers that it will not give it: a status of HTTP and nothing with it. No real
         * sender was seen to refuse; this is a trial of what a receiver does of it.
         */
        NO,
        /** Gives nothing at all. */
        NOTHING,
        /**
         * Gives, for a playlist, {@value #HUGE_BYTES} bytes of lines of one letter: about
         * as much as one request carries, and far more than a receiver has to read.
         */
        HUGE,
        /**
         * Gives it with lines of comment before its segments, up to {@value #FULL_BYTES}
         * bytes exactly: the largest playlist the app of the receiver reads.
         */
        FULL
    }

    /** One megabyte under what a request may carry, the envelope of the answer included. */
    static final int HUGE_BYTES = 31 * 1024 * 1024;
    static final int FULL_BYTES = 4 * 1024 * 1024;

    private static final int MAX_BYTES = 16 * 1024 * 1024;
    /** The address a tag of a playlist names: a header, a key, a playlist of a master. */
    private static final Pattern NAMED_BY_TAG = Pattern.compile("URI=\"([^\"]*)\"");

    private final String realPlaylist;
    private final Pieces pieces;
    private final Says says;
    private final String base = "mlhls://localhost/" + UUID.randomUUID() + "/";
    /** The real addresses of the pieces given under names of this sender, by their number. */
    private final List<String> segments = new ArrayList<>();
    /** The real playlist turned out to be a master: its playlists have names of their own. */
    private volatile boolean realIsMaster;
    /** The real addresses of the playlists a real master names, by their number. */
    private final List<String> playlists = new ArrayList<>();

    /**
     * @param realPlaylist the HTTP address of a media playlist or of a master
     * @param segmentsThroughSender true to keep the segments, their header and their key
     *        to the sender as well: the receiver then asks for each of them
     */
    public SenderOrigin(String realPlaylist, boolean segmentsThroughSender, Says says) {
        this(realPlaylist, segmentsThroughSender ? Pieces.GIVEN : Pieces.ON_THE_WEB, says);
    }

    /**
     * @param realPlaylist the HTTP address of a media playlist or of a master
     * @param pieces where its segments, their header and their key are for the receiver
     */
    public SenderOrigin(String realPlaylist, Pieces pieces, Says says) {
        this.realPlaylist = realPlaylist;
        this.pieces = pieces;
        this.says = says;
    }

    /** The address to hand over: the master playlist, which only this sender can read. */
    public String address() { return base + "master.m3u8"; }

    @Override public PlaybackSender.Resource get(String address) throws IOException {
        if (address.equals(address())) {
            String real = new String(fetch(realPlaylist), StandardCharsets.UTF_8);
            realIsMaster = real.contains("#EXT-X-STREAM-INF");
            String master = realIsMaster ? master(real)
                    : "#EXTM3U\n#EXT-X-VERSION:3\n"
                            + "#EXT-X-STREAM-INF:BANDWIDTH=2000000\nmedia.m3u8\n";
            return PlaybackSender.Resource.given(master.getBytes(StandardCharsets.UTF_8));
        }
        if (address.equals(base + "media.m3u8") && !realIsMaster) {
            if (says == Says.NOTHING) return null;
            if (says == Says.NO) return new PlaybackSender.Resource(403, new byte[0]);
            if (says == Says.ELSEWHERE) return PlaybackSender.Resource.elsewhere(realPlaylist);
            if (says == Says.HUGE) {
                byte[] huge = new byte[HUGE_BYTES];
                byte[] start = "#EXTM3U\n".getBytes(StandardCharsets.UTF_8);
                System.arraycopy(start, 0, huge, 0, start.length);
                for (int i = start.length; i < huge.length; i++) {
                    huge[i] = (byte) (i % 2 == 0 ? 'a' : '\n');
                }
                return PlaybackSender.Resource.given(huge);
            }
            byte[] media = media(new String(fetch(realPlaylist), StandardCharsets.UTF_8),
                    realPlaylist).getBytes(StandardCharsets.UTF_8);
            return PlaybackSender.Resource.given(
                    says == Says.FULL ? padded(media, FULL_BYTES) : media);
        }
        if (address.startsWith(base + "playlist-")) {
            String real = numbered(playlists, address, "playlist-");
            if (real == null) return new PlaybackSender.Resource(404, new byte[0]);
            return PlaybackSender.Resource.given(
                    media(new String(fetch(real), StandardCharsets.UTF_8), real)
                            .getBytes(StandardCharsets.UTF_8));
        }
        if (address.startsWith(base + "segment-")) {
            String real = numbered(segments, address, "segment-");
            if (real == null) return new PlaybackSender.Resource(404, new byte[0]);
            return pieces == Pieces.ELSEWHERE ? PlaybackSender.Resource.elsewhere(real)
                    : PlaybackSender.Resource.given(fetch(real));
        }
        return new PlaybackSender.Resource(404, new byte[0]);
    }

    /** What {@code address}, a name of this sender made of a prefix and a number, stands for. */
    private synchronized String numbered(List<String> real, String address, String prefix) {
        int dot = address.lastIndexOf('.');
        try {
            int number = Integer.parseInt(address.substring((base + prefix).length(),
                    dot < 0 ? address.length() : dot));
            return number >= 0 && number < real.size() ? real.get(number) : null;
        } catch (NumberFormatException | StringIndexOutOfBoundsException notOne) {
            return null;
        }
    }

    /** The name of this sender for what is really at {@code absolute}: the same each time. */
    private String name(List<String> real, String absolute, String prefix, String ifNoSuffix) {
        int number = real.indexOf(absolute);
        if (number < 0) {
            real.add(absolute);
            number = real.size() - 1;
        }
        String path = absolute.replaceAll("[?#].*$", "");
        int dot = path.lastIndexOf('.');
        return prefix + number + (dot < path.lastIndexOf('/') || dot < 0 ? ifNoSuffix
                : path.substring(dot));
    }

    /** The real master as this sender gives it: every playlist it names under a name here. */
    private synchronized String master(String real) {
        StringBuilder given = new StringBuilder();
        for (String line : real.split("\r?\n")) {
            String name = line.trim();
            if (!name.isEmpty() && !name.startsWith("#")) {
                line = name(playlists, absolute(realPlaylist, name), "playlist-", ".m3u8");
            } else if (name.startsWith("#EXT-X-MEDIA:")
                    || name.startsWith("#EXT-X-I-FRAME-STREAM-INF:")) {
                Matcher named = NAMED_BY_TAG.matcher(line);
                if (named.find()) {
                    line = line.substring(0, named.start(1)) + name(playlists,
                            absolute(realPlaylist, named.group(1)), "playlist-", ".m3u8")
                            + line.substring(named.end(1));
                }
            }
            given.append(line).append('\n');
        }
        return given.toString();
    }

    private static String absolute(String playlist, String name) {
        return URI.create(playlist).resolve(name).toString();
    }

    /** The real media playlist read at {@code address} as this sender gives it. */
    private synchronized String media(String real, String address) {
        StringBuilder given = new StringBuilder();
        boolean keyWritten = false;
        for (String line : real.split("\r?\n")) {
            String name = line.trim();
            if (!name.isEmpty() && !name.startsWith("#")) {
                line = piece(absolute(address, name));
            } else if (name.startsWith("#EXT")) {
                // The header of the segments and their key, when the playlist names one.
                Matcher named = NAMED_BY_TAG.matcher(line);
                if (named.find() && !named.group(1).isEmpty()
                        && !named.group(1).startsWith("skd:")) {
                    line = line.substring(0, named.start(1))
                            + piece(absolute(address, named.group(1)))
                            + line.substring(named.end(1));
                }
            }
            if (says == Says.PROTECTED && !keyWritten && name.startsWith("#EXTINF")) {
                given.append("#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"skd://bench-key\","
                        + "KEYFORMAT=\"com.apple.streamingkeydelivery\","
                        + "KEYFORMATVERSIONS=\"1\"\n");
                keyWritten = true;
            }
            given.append(line).append('\n');
        }
        return given.toString();
    }

    /** How a media playlist of this sender names the piece that is really at {@code absolute}. */
    private String piece(String absolute) {
        return pieces == Pieces.ON_THE_WEB ? absolute
                : name(segments, absolute, "segment-", ".ts");
    }

    /**
     * {@code playlist} with lines of comment after its first line, as many as make it
     * {@code size} bytes; as it is when it is that large already.
     */
    static byte[] padded(byte[] playlist, int size) {
        int room = size - playlist.length;
        int firstLine = 0;
        while (firstLine < playlist.length && playlist[firstLine] != '\n') firstLine++;
        if (room < 2 || firstLine == playlist.length) return playlist;
        byte[] given = new byte[size];
        System.arraycopy(playlist, 0, given, 0, firstLine + 1);
        int at = firstLine + 1;
        // Lines of two bytes; one of three first when what is left is odd.
        if (room % 2 == 1) given[at++] = '#';
        for (int end = firstLine + 1 + room; at < end; at += 2) {
            given[at] = '#';
            given[at + 1] = '\n';
        }
        System.arraycopy(playlist, firstLine + 1, given, at, playlist.length - firstLine - 1);
        return given;
    }

    private static byte[] fetch(String address) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) URI.create(address).toURL()
                .openConnection();
        connection.setConnectTimeout(5_000);
        connection.setReadTimeout(10_000);
        try {
            if (connection.getResponseCode() != 200) {
                throw new IOException(address + " answered " + connection.getResponseCode());
            }
            try (InputStream in = connection.getInputStream()) {
                byte[] body = in.readNBytes(MAX_BYTES + 1);
                if (body.length > MAX_BYTES) throw new IOException(address + " is too large");
                return body;
            }
        } finally {
            connection.disconnect();
        }
    }
}
